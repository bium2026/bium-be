package com.bium.domain.recipe.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.activity.entity.ActivityAction;
import com.bium.domain.activity.service.ActivityLogService;
import com.bium.domain.fridge.repository.FridgeRepository;
import com.bium.domain.fridge.service.FridgeAccessValidator;
import com.bium.domain.ingredient.dto.FridgeItemResponse;
import com.bium.domain.ingredient.dto.IngredientImageLookup;
import com.bium.domain.ingredient.service.IngredientImageLookupService;
import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.repository.FridgeItemRepository;
import com.bium.domain.recipe.dto.CookingCandidatesResponse;
import com.bium.domain.recipe.dto.CookingCandidatesResponse.Candidate;
import com.bium.domain.recipe.dto.CookingCandidatesResponse.IngredientCandidates;
import com.bium.domain.recipe.dto.CookingLogResponse;
import com.bium.domain.recipe.dto.CookingRequest;
import com.bium.domain.recipe.dto.CookingRequest.UsedItem;
import com.bium.domain.recipe.dto.CookingUndoResponse;
import com.bium.domain.recipe.entity.CookingLog;
import com.bium.domain.recipe.entity.CookingLogItem;
import com.bium.domain.recipe.entity.IngredientSource;
import com.bium.domain.recipe.entity.Recipe;
import com.bium.domain.recipe.recommendation.IngredientMatcher;
import com.bium.domain.recipe.repository.CookingLogItemRepository;
import com.bium.domain.recipe.repository.CookingLogRepository;
import com.bium.domain.recipe.repository.RecipeIngredientRepository;
import com.bium.domain.user.repository.UserRepository;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 요리 완료 후 냉장고 재료 차감과 되돌리기를 맡는다.
 * 수량을 세는 재료는 쓴 양만큼 줄이고 다 쓰면 지운다. 수량을 세지 않는 재료는 모두 뺀다.
 * 무엇을 뺄지는 서버가 추천하고 사용자가 화면에서 확인한다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CookingService {

	private final RecipeFinder recipeFinder;
	private final RecipeIngredientRepository recipeIngredientRepository;
	private final FridgeItemRepository fridgeItemRepository;
	private final FridgeRepository fridgeRepository;
	private final CookingLogRepository cookingLogRepository;
	private final CookingLogItemRepository cookingLogItemRepository;
	private final UserRepository userRepository;
	private final FridgeAccessValidator fridgeAccessValidator;
	private final ActivityLogService activityLogService;
	private final IngredientImageLookupService ingredientImageLookupService;
	private final Clock clock;

	@Transactional(readOnly = true)
	public CookingCandidatesResponse getCandidates(Long userId, Long recipeId) {
		Recipe recipe = recipeFinder.findAccessible(userId, recipeId);
		List<FridgeItem> fridgeItems = fridgeItemRepository.findAllByFridgeIdAndDeletedAtIsNull(
			recipe.getFridge().getId());
		IngredientImageLookup images = ingredientImageLookupService.forItems(userId, fridgeItems);
		LocalDate today = LocalDate.now(clock);
		Comparator<FridgeItem> candidateOrder = candidateOrder(today);

		// 소금·간장 같은 기본 양념은 냉장고에서 관리하지 않으므로 뺄 후보를 찾지 않는다
		List<IngredientCandidates> ingredients = recipeIngredientRepository.findAllByRecipeIdInOrderByIdAsc(
				List.of(recipeId)).stream()
			.filter(ingredient -> ingredient.getSource() != IngredientSource.BASIC)
			.map(ingredient -> new IngredientCandidates(ingredient.getName(), ingredient.getAmount(),
				fridgeItems.stream()
					.filter(item -> IngredientMatcher.matches(ingredient.getName(), item.getName()))
					.sorted(candidateOrder)
					.map(item -> Candidate.of(FridgeItemResponse.from(item, images), isExpired(item, today)))
					.toList()))
			.toList();
		return new CookingCandidatesResponse(recipeId, ingredients);
	}

	// 재료를 하나라도 뺄 수 없으면 아무것도 빼지 않는다
	public CookingLogResponse cook(Long userId, Long recipeId, CookingRequest request) {
		Recipe recipe = recipeFinder.findAccessible(userId, recipeId);
		Long fridgeId = recipe.getFridge().getId();

		// 레시피 재료 두 개가 같은 냉장고 재료로 추천될 수 있어 같은 재료는 한 번만 뺀다
		Map<Long, UsedItem> usedItems = new LinkedHashMap<>();
		request.items().forEach(item -> usedItems.putIfAbsent(item.fridgeItemId(), item));

		Map<Long, FridgeItem> items = findUsableItems(fridgeId, usedItems);

		CookingLog cookingLog = cookingLogRepository.save(
			new CookingLog(recipe.getFridge(), recipe, userRepository.getReferenceById(userId)));
		LocalDateTime now = LocalDateTime.now(clock);
		List<CookingLogItem> logItems = new ArrayList<>();
		for (UsedItem used : usedItems.values()) {
			logItems.add(deduct(cookingLog, items.get(used.fridgeItemId()), used.quantity(), now));
		}
		// 그 사이 다른 멤버가 같은 재료를 고쳤으면 여기서 버전 충돌로 막는다.
		// 차감 기록과 활동 기록은 재료 행을 참조해서, 먼저 넣으면 MySQL에서 같은 재료를 동시에 빼는 두 요청이 서로 기다리다 막힌다.
		// 차감을 먼저 저장해 재료 행을 잡아 두면 늦은 요청은 버전 충돌(409)로 끝난다
		fridgeItemRepository.flush();
		cookingLogItemRepository.saveAll(logItems);
		usedItems.keySet().forEach(itemId ->
			activityLogService.recordCooking(userId, items.get(itemId), cookingLog, ActivityAction.DEDUCT));

		return new CookingLogResponse(cookingLog.getId(), recipeId, List.copyOf(usedItems.keySet()),
			cookingLog.getCookedAt());
	}

	public CookingUndoResponse undo(Long userId, Long cookingLogId) {
		CookingLog cookingLog = cookingLogRepository.findByIdForUpdate(cookingLogId)
			.orElseThrow(() -> new BusinessException(ErrorCode.COOKING_LOG_NOT_FOUND));
		// 재료를 되돌린 뒤 활동 기록을 넣으며 MySQL이 외래 키를 확인하려고 냉장고 행의 잠금을 기다린다.
		// 재료 행을 잡은 채 기다리면 냉장고 → 칸의 재료 순서로 잠그는 옮기기 요청과 교착 상태가 생겨서,
		// 재료를 읽기 전에 냉장고부터 잠근다
		Long fridgeId = cookingLog.getFridge().getId();
		fridgeRepository.findByIdForUpdate(fridgeId)
			.orElseThrow(() -> new BusinessException(ErrorCode.COOKING_LOG_NOT_FOUND));
		if (!fridgeAccessValidator.isMember(fridgeId, userId)) {
			throw new BusinessException(ErrorCode.COOKING_LOG_NOT_FOUND);
		}
		if (cookingLog.isUndone()) {
			throw new BusinessException(ErrorCode.ALREADY_UNDONE);
		}

		List<FridgeItem> restoredItems = new ArrayList<>();
		for (CookingLogItem logItem : cookingLogItemRepository.findAllWithFridgeItemByCookingLogId(cookingLogId)) {
			FridgeItem item = logItem.getFridgeItem();
			if (isDeletedByMember(item, logItem)) {
				continue;
			}
			item.restore(logItem.getDeductedQuantity(), logItem.isDeletedByDeduction());
			restoredItems.add(item);
		}
		LocalDateTime now = LocalDateTime.now(clock);
		cookingLog.undo(now);
		fridgeItemRepository.flush();
		restoredItems.forEach(item -> activityLogService.recordCooking(userId, item, cookingLog, ActivityAction.RESTORE));

		return new CookingUndoResponse(cookingLogId, restoredItems.stream().map(FridgeItem::getId).toList(), now);
	}

	// 요리 뒤 다른 멤버가 지운 재료는 지운 것을 덮어쓰지 않도록 되살리지 않는다.
	// 수량만 더하면 냉장고에 없는 재료를 되살렸다고 기록하게 되므로 되돌린 재료에서도 뺀다.
	// 나중 요리가 남은 양을 다 써서 지운 재료는 그 요리를 되돌리면 살아나므로, 이 요리에서 뺀 양도 지금처럼 더해 둔다
	private boolean isDeletedByMember(FridgeItem item, CookingLogItem logItem) {
		return item.isDeleted() && !logItem.isDeletedByDeduction()
			&& !cookingLogItemRepository.existsByFridgeItemIdAndDeletedByDeductionTrueAndCookingLogUndoneAtIsNull(
			item.getId());
	}

	// 다른 냉장고의 재료는 있는지도 알 수 없게 없는 재료와 같은 오류를 준다
	private Map<Long, FridgeItem> findUsableItems(Long fridgeId, Map<Long, UsedItem> usedItems) {
		Map<Long, FridgeItem> items = fridgeItemRepository.findAllById(usedItems.keySet()).stream()
			.collect(Collectors.toMap(FridgeItem::getId, Function.identity()));
		for (UsedItem used : usedItems.values()) {
			FridgeItem item = items.get(used.fridgeItemId());
			if (item == null || item.isDeleted() || !item.getFridge().getId().equals(fridgeId)) {
				throw new BusinessException(ErrorCode.FRIDGE_ITEM_NOT_FOUND);
			}
			if (!item.getVersion().equals(used.version())) {
				throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
			}
		}
		return items;
	}

	// 재료에서 쓴 양을 빼고, 되돌릴 때 쓸 차감 기록을 만든다
	private CookingLogItem deduct(CookingLog cookingLog, FridgeItem item, BigDecimal quantity, LocalDateTime now) {
		BigDecimal quantityBefore = item.getQuantity();
		BigDecimal deducted = item.use(quantity, now);
		return CookingLogItem.builder()
			.cookingLog(cookingLog)
			.fridgeItem(item)
			.quantityBefore(quantityBefore)
			.deductedQuantity(deducted)
			// 일부만 쓴 재료는 냉장고에 남아 있어, 되돌릴 때 줄인 수량만 더한다
			.deletedByDeduction(item.isDeleted())
			.build();
	}

	// 유통기한이 빠른 재료부터 먼저 쓰도록 추천한다. 유통기한이 없으면 뒤로 보낸다.
	// 레시피 추천은 유통기한이 지난 재료를 없는 재료로 보므로, 지난 재료는 지나지 않은 재료 뒤로 보내 처음에 골라지지 않게 한다
	private static Comparator<FridgeItem> candidateOrder(LocalDate today) {
		return Comparator
			.comparing((FridgeItem item) -> isExpired(item, today))
			.thenComparing(FridgeItem::getExpiresAt, Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()))
			.thenComparing(FridgeItem::getId);
	}

	// 레시피 추천(RecommendationIngredient.isUsable)과 같이 유통기한 당일까지는 쓸 수 있는 재료로 본다
	private static boolean isExpired(FridgeItem item, LocalDate today) {
		return item.getExpiresAt() != null && item.getExpiresAt().isBefore(today);
	}

}
