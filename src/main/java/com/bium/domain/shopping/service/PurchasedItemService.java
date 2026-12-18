package com.bium.domain.shopping.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.activity.entity.ActivityAction;
import com.bium.domain.activity.service.ActivityLogService;
import com.bium.domain.fridge.entity.Fridge;
import com.bium.domain.fridge.repository.FridgeRepository;
import com.bium.domain.fridge.service.FridgeAccessValidator;
import com.bium.domain.ingredient.dto.FridgeItemResponse;
import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientUserSetting;
import com.bium.domain.ingredient.repository.FridgeItemRepository;
import com.bium.domain.ingredient.repository.IngredientCatalogRepository;
import com.bium.domain.ingredient.service.FridgeItemArranger;
import com.bium.domain.ingredient.service.IngredientUserSettingFinder;
import com.bium.domain.nutrition.service.NutritionPrefetcher;
import com.bium.domain.shopping.dto.PurchasedItemCreateRequest;
import com.bium.domain.shopping.dto.PurchasedItemListResponse;
import com.bium.domain.shopping.dto.PurchasedItemMoveRequest;
import com.bium.domain.shopping.dto.PurchasedItemUpdateRequest;
import com.bium.domain.shopping.dto.PurchasedItemResponse;
import com.bium.domain.ingredient.dto.IngredientImageLookup;
import com.bium.domain.ingredient.service.IngredientImageLookupService;
import com.bium.domain.shopping.entity.PurchaseSource;
import com.bium.domain.shopping.entity.PurchasedItem;
import com.bium.domain.shopping.repository.PurchasedItemRepository;
import com.bium.domain.user.repository.UserRepository;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class PurchasedItemService {

	private final PurchasedItemRepository purchasedItemRepository;
	private final IngredientCatalogRepository ingredientCatalogRepository;
	private final FridgeRepository fridgeRepository;
	private final UserRepository userRepository;
	private final FridgeAccessValidator fridgeAccessValidator;
	private final FridgeItemRepository fridgeItemRepository;
	private final FridgeItemArranger fridgeItemArranger;
	private final IngredientImageLookupService ingredientImageLookupService;
	private final IngredientUserSettingFinder ingredientUserSettingFinder;
	private final ActivityLogService activityLogService;
	private final NutritionPrefetcher nutritionPrefetcher;
	private final Clock clock;

	// 도감 재료를 오늘 산 것으로 담는다. 같은 재료를 두 번 사는 경우도 있어 이미 담긴 재료여도 막지 않는다
	public PurchasedItemResponse create(Long userId, Long fridgeId, PurchasedItemCreateRequest request) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		// 내 재료와 기본 재료만 담을 수 있다. 다른 사용자의 도감 재료는 있는지도 알 수 없게 없는 재료와 같은 오류를 준다
		IngredientCatalog catalog = ingredientCatalogRepository.findUsableById(request.catalogId(), userId)
			.orElseThrow(() -> new BusinessException(ErrorCode.CATALOG_NOT_FOUND));

		LocalDate today = LocalDate.now(clock);
		// 기본 재료에 내가 정한 이모지·기본 유통기한이 있으면 그 값으로 담는다
		IngredientUserSetting mine = ingredientUserSettingFinder.find(userId, catalog);
		PurchasedItem item = PurchasedItem.builder()
			.fridge(fridgeRepository.getReferenceById(fridgeId))
			.user(userRepository.getReferenceById(userId))
			.catalog(catalog)
			.name(catalog.getName())
			.emoji(catalog.emojiFor(mine))
			.storage(catalog.getDefaultStorage())
			.purchasedAt(today)
			.expiresAt(catalog.calculateExpiresAt(today, mine))
			.source(PurchaseSource.MANUAL)
			.build();
		purchasedItemRepository.save(item);
		return PurchasedItemResponse.from(item, ingredientImageLookupService.forCatalog(userId, item.getCatalog()));
	}

	// 냉장고 멤버가 함께 쓰는 목록이라 누가 담았는지와 상관없이 최근에 담은 순서로 준다
	@Transactional(readOnly = true)
	public PurchasedItemListResponse getItems(Long userId, Long fridgeId) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		List<PurchasedItem> found = purchasedItemRepository.findAllByFridgeIdAndMovedAtIsNullOrderByIdDesc(fridgeId);
		IngredientImageLookup images = ingredientImageLookupService.forCatalogs(userId,
			found.stream().map(PurchasedItem::getCatalog).toList());
		List<PurchasedItemResponse> items = found.stream()
			.map(item -> PurchasedItemResponse.from(item, images))
			.toList();
		return new PurchasedItemListResponse(items);
	}

	// 끌어다 놓은 냉장고 칸의 원하는 위치에 같은 이름·아이콘·유통기한으로 재료를 만든다. 유통기한은 옮기며 다시 정할 수 있다
	public FridgeItemResponse moveToFridge(Long userId, Long purchasedItemId, PurchasedItemMoveRequest request) {
		// 냉장고 재료를 옮기는 요청과 같은 순서(냉장고 → 장본 음식 → 칸의 재료)로 잠가야 교착 상태가 생기지 않는다.
		// 잠그며 다시 읽어 그사이 다른 멤버가 먼저 옮겼는지 확인한다
		Long fridgeId = purchasedItemRepository.findFridgeIdById(purchasedItemId)
			.orElseThrow(() -> new BusinessException(ErrorCode.PURCHASED_ITEM_NOT_FOUND));
		Fridge fridge = fridgeRepository.findByIdForUpdate(fridgeId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_NOT_FOUND));
		PurchasedItem purchasedItem = purchasedItemRepository.findByIdForUpdate(purchasedItemId)
			.orElseThrow(() -> new BusinessException(ErrorCode.PURCHASED_ITEM_NOT_FOUND));
		// 다른 냉장고의 장본 음식은 있는지도 알 수 없게 없는 장본 음식과 같은 오류를 준다
		if (!fridgeAccessValidator.isMember(fridge.getId(), userId)) {
			throw new BusinessException(ErrorCode.PURCHASED_ITEM_NOT_FOUND);
		}

		IngredientCatalog catalog = purchasedItem.getCatalog();
		FridgeItem item = FridgeItem.builder()
			.fridge(fridge)
			.catalog(catalog)
			.name(purchasedItem.getName())
			.emoji(purchasedItem.getEmoji())
			// 장본 음식도 수량을 받는 화면이 없어 비어 있으면 1로 둔다
			.quantity(purchasedItem.getQuantity() == null ? BigDecimal.ONE : purchasedItem.getQuantity())
			.unit(purchasedItem.getUnit())
			.storage(request.storage())
			.section(request.section())
			.sortOrder(0)
			.purchasedAt(purchasedItem.getPurchasedAt())
			.expiresAt(request.expiresAt() == null ? purchasedItem.getExpiresAt() : request.expiresAt())
			.purchaseCycleDays(catalog == null ? null : catalog.purchaseCycleDaysOrDefault())
			.createdBy(userRepository.getReferenceById(userId))
			.build();
		fridgeItemArranger.place(item, request.storage(), request.section(), request.index());
		fridgeItemRepository.save(item);
		purchasedItem.moveTo(item, LocalDateTime.now(clock));
		activityLogService.recordItem(userId, item, ActivityAction.ADD);
		// 수정 모달이나 영양 균형을 열 때 기다리지 않도록 영양 정보를 미리 찾아 둔다
		nutritionPrefetcher.prefetchAfterCommit(List.of(item));
		return FridgeItemResponse.from(item, ingredientImageLookupService.forItem(userId, item));
	}

	// 냉장고에 넣기 전에 유통기한을 고친다. 냉장고 멤버면 누가 담았든 고칠 수 있고, 냉장고로 옮긴 장본 음식은 기록이라 고칠 수 없다
	public PurchasedItemResponse update(Long userId, Long purchasedItemId, PurchasedItemUpdateRequest request) {
		PurchasedItem item = lockAccessibleItem(userId, purchasedItemId);
		item.changeExpiresAt(request.expiresAt());
		return PurchasedItemResponse.from(item, ingredientImageLookupService.forCatalog(userId, item.getCatalog()));
	}

	// 잘못 담은 재료를 뺀다. 냉장고로 옮긴 장본 음식은 기록이라 뺄 수 없다
	public void delete(Long userId, Long purchasedItemId) {
		purchasedItemRepository.delete(lockAccessibleItem(userId, purchasedItemId));
	}

	// 다른 냉장고의 장본 음식은 있는지도 알 수 없게 없는 장본 음식과 같은 오류를 준다.
	// 냉장고로 옮기는 요청과 같은 순서(냉장고 → 장본 음식)로 잠그고 다시 읽는다. 잠그지 않으면 그사이 다른 멤버가
	// 냉장고로 옮긴 장본 음식까지 지우거나 고쳐서, 옮긴 기록이 사라지거나 옮긴 뒤의 값이 바뀐다
	private PurchasedItem lockAccessibleItem(Long userId, Long purchasedItemId) {
		Long fridgeId = purchasedItemRepository.findFridgeIdById(purchasedItemId)
			.filter(id -> fridgeAccessValidator.isMember(id, userId))
			.orElseThrow(() -> new BusinessException(ErrorCode.PURCHASED_ITEM_NOT_FOUND));
		fridgeRepository.findByIdForUpdate(fridgeId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_NOT_FOUND));
		return purchasedItemRepository.findByIdForUpdate(purchasedItemId)
			.orElseThrow(() -> new BusinessException(ErrorCode.PURCHASED_ITEM_NOT_FOUND));
	}

}
