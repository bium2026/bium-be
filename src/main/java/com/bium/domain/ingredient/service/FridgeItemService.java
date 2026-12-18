package com.bium.domain.ingredient.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.activity.entity.ActivityAction;
import com.bium.domain.activity.service.ActivityLogService;
import com.bium.domain.fridge.entity.Fridge;
import com.bium.domain.fridge.repository.FridgeRepository;
import com.bium.domain.fridge.service.FridgeAccessValidator;
import com.bium.domain.ingredient.dto.FridgeItemBulkCreateRequest;
import com.bium.domain.ingredient.dto.FridgeItemBulkCreateResponse;
import com.bium.domain.ingredient.dto.FridgeItemBulkDeleteRequest;
import com.bium.domain.ingredient.dto.FridgeItemBulkDeleteResponse;
import com.bium.domain.ingredient.dto.FridgeItemCreateRequest;
import com.bium.domain.ingredient.dto.FridgeItemPositionRequest;
import com.bium.domain.ingredient.dto.FridgeContentsResponse;
import com.bium.domain.ingredient.dto.FridgeItemResponse;
import com.bium.domain.ingredient.dto.FridgeItemUpdateRequest;
import com.bium.domain.ingredient.dto.IngredientImageLookup;
import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.ingredient.repository.FridgeItemRepository;
import com.bium.domain.ingredient.repository.IngredientCatalogRepository;
import com.bium.domain.nutrition.service.NutritionPrefetcher;
import com.bium.domain.user.entity.User;
import com.bium.domain.user.repository.UserRepository;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class FridgeItemService {

	private static final String DEFAULT_UNIT = "개";

	private final FridgeItemRepository fridgeItemRepository;
	private final IngredientCatalogRepository ingredientCatalogRepository;
	private final FridgeRepository fridgeRepository;
	private final UserRepository userRepository;
	private final FridgeAccessValidator fridgeAccessValidator;
	private final FridgeItemArranger fridgeItemArranger;
	private final ActivityLogService activityLogService;
	private final NutritionPrefetcher nutritionPrefetcher;
	private final IngredientImageLookupService ingredientImageLookupService;
	private final IngredientUserSettingFinder ingredientUserSettingFinder;
	private final Clock clock;
	private final EntityManager entityManager;

	// 도감 재료를 고른 보관 위치의 중앙 칸 맨 뒤에 넣는다. 수량을 비우면 수량을 세지 않는 재료로 넣는다
	public FridgeItemResponse create(Long userId, Long fridgeId, FridgeItemCreateRequest request) {
		// 멤버가 아니면 냉장고를 잠그기 전에 거절한다
		fridgeAccessValidator.validateMember(fridgeId, userId);
		Fridge fridge = lockFridge(fridgeId);
		// 내 재료와 기본 재료만 넣을 수 있다. 다른 사용자의 도감 재료는 있는지도 알 수 없게 없는 재료와 같은 오류를 준다
		IngredientCatalog catalog = ingredientCatalogRepository.findUsableById(request.catalogId(), userId)
			.orElseThrow(() -> new BusinessException(ErrorCode.CATALOG_NOT_FOUND));

		LocalDate today = LocalDate.now(clock);
		FridgeItem item = FridgeItem.builder()
			.fridge(fridge)
			.catalog(catalog)
			.name(request.name().strip())
			.emoji(blankToNull(request.emoji()))
			.quantity(request.quantity() == null ? BigDecimal.ONE : request.quantity())
			.unit(unitOf(request.quantity(), request.unit()))
			.storage(request.storage())
			.section(SectionType.CENTER)
			.sortOrder(nextCenterSortOrder(fridgeId, request.storage()))
			.purchasedAt(today)
			// 기본 재료에 내가 정한 기본 유통기한이 있으면 그 값으로 계산한다
			.expiresAt(catalog.calculateExpiresAt(today, ingredientUserSettingFinder.find(userId, catalog)))
			.purchaseCycleDays(catalog.purchaseCycleDaysOrDefault())
			.createdBy(userRepository.getReferenceById(userId))
			.build();
		fridgeItemRepository.save(item);
		activityLogService.recordItem(userId, item, ActivityAction.ADD);
		// 수정 모달이나 영양 균형을 열 때 기다리지 않도록 영양 정보를 미리 찾아 둔다
		nutritionPrefetcher.prefetchAfterCommit(List.of(item));
		return FridgeItemResponse.from(item, ingredientImageLookupService.forItem(userId, item));
	}

	// 영수증에서 읽은 재료처럼 도감에 없는 재료를 한 번에 넣는다. 보관 위치마다 중앙 칸 맨 뒤에 보낸 순서대로 놓는다
	public FridgeItemBulkCreateResponse createAll(Long userId, Long fridgeId, FridgeItemBulkCreateRequest request) {
		// 멤버가 아니면 냉장고를 잠그기 전에 거절한다
		fridgeAccessValidator.validateMember(fridgeId, userId);
		Fridge fridge = lockFridge(fridgeId);

		LocalDate today = LocalDate.now(clock);
		User createdBy = userRepository.getReferenceById(userId);
		Map<StorageType, Integer> nextSortOrders = new EnumMap<>(StorageType.class);
		List<FridgeItem> items = new ArrayList<>();
		for (FridgeItemBulkCreateRequest.Item entry : request.items()) {
			int sortOrder = nextSortOrders.computeIfAbsent(entry.storage(),
				storage -> nextCenterSortOrder(fridgeId, storage));
			nextSortOrders.put(entry.storage(), sortOrder + 1);
			items.add(uncatalogedItem(fridge, entry, sortOrder, today, createdBy));
		}
		fridgeItemRepository.saveAll(items);
		items.forEach(item -> activityLogService.recordItem(userId, item, ActivityAction.ADD));
		nutritionPrefetcher.prefetchAfterCommit(items);
		// 영수증 재료는 도감과 이어지지 않아 사진이 없다
		return new FridgeItemBulkCreateResponse(items.stream()
			.map(item -> FridgeItemResponse.from(item, IngredientImageLookup.NONE))
			.toList());
	}

	@Transactional(readOnly = true)
	public FridgeContentsResponse getContents(Long userId, Long fridgeId) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		List<FridgeItem> items = fridgeItemRepository.findAllByFridgeIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(
			fridgeId);
		return FridgeContentsResponse.from(items, ingredientImageLookupService.forItems(userId, items));
	}

	public FridgeItemResponse update(Long userId, Long itemId, FridgeItemUpdateRequest request) {
		FridgeItem item = lockAccessibleItem(userId, itemId);
		validateVersion(item, request.version());
		// 바뀐 값이 없어 UPDATE가 안 나가도 저장할 때 버전을 한 번 더 확인한다
		entityManager.lock(item, LockModeType.OPTIMISTIC);
		item.update(request.name().strip(), blankToNull(request.emoji()), request.expiresAt(), request.quantity(),
			unitOf(request.quantity(), request.unit()));
		// 올라간 버전을 응답에 담으려고 바로 저장한다
		fridgeItemRepository.flush();
		// 바꾼 값 없이 저장만 누르면 버전이 그대로이므로 활동 기록에 쌓지 않는다
		if (!item.getVersion().equals(request.version())) {
			activityLogService.recordItem(userId, item, ActivityAction.UPDATE);
		}
		return FridgeItemResponse.from(item, ingredientImageLookupService.forItem(userId, item));
	}

	// 끌어다 놓은 칸의 원하는 위치로 옮긴다. 칸이 바뀔 때만 버전이 오르고 활동 기록을 남긴다
	public FridgeItemResponse changePosition(Long userId, Long itemId, FridgeItemPositionRequest request) {
		// 재료를 먼저 잠그면 같은 냉장고의 다른 재료를 옮기는 요청과 서로의 재료를 기다리는 교착 상태가 생긴다.
		// 그래서 멤버인지 확인한 뒤 냉장고 → 재료 순서로 잠그고, 잠그며 다시 읽어 그사이 지워졌는지 확인한다
		FridgeItem item = lockAccessibleItem(userId, itemId);
		validateVersion(item, request.version());

		StorageType fromStorage = item.getStorage();
		SectionType fromSection = item.getSection();
		boolean sectionChanged = fromStorage != request.storage() || fromSection != request.section();
		fridgeItemArranger.place(item, request.storage(), request.section(), request.index());
		// 올라간 버전을 응답에 담으려고 바로 저장한다
		fridgeItemRepository.flush();
		if (sectionChanged) {
			activityLogService.recordMove(userId, item, fromStorage, fromSection);
		}
		return FridgeItemResponse.from(item, ingredientImageLookupService.forItem(userId, item));
	}

	// 기록을 남기기 위해 지우지 않고 삭제 시각만 적는다
	public void delete(Long userId, Long itemId, Integer version) {
		FridgeItem item = lockAccessibleItem(userId, itemId);
		validateVersion(item, version);
		item.delete(LocalDateTime.now(clock));
		// 활동 기록이 재료 행을 참조해서, 기록을 먼저 넣으면 MySQL에서 동시에 지우는 두 요청이 서로 기다리다 막힌다.
		// 삭제를 먼저 저장해 재료 행을 잡아 두면 늦은 요청은 버전 충돌(409)로 끝난다
		fridgeItemRepository.flush();
		activityLogService.recordItem(userId, item, ActivityAction.DELETE);
	}

	// 유통기한 지난 재료처럼 여러 재료를 한 번에 지운다. 하나라도 지울 수 없으면 아무것도 지우지 않는다
	public FridgeItemBulkDeleteResponse deleteAll(Long userId, Long fridgeId, FridgeItemBulkDeleteRequest request) {
		// 하나씩 지울 때처럼 멤버인지 확인한 뒤 냉장고부터 잠가 옮기기 요청과 잠그는 순서를 맞춘다(lockAccessibleItem 참고).
		// 잠그기 전에 읽은 스냅샷 때문에 그사이 다른 요청이 지운 재료를 못 봐도, 재료 버전으로 막혀 409가 된다
		fridgeAccessValidator.validateMember(fridgeId, userId);
		lockFridge(fridgeId);
		// 같은 재료를 두 번 보내도 한 번만 지운다
		Map<Long, Integer> versions = new LinkedHashMap<>();
		request.items().forEach(item -> versions.putIfAbsent(item.fridgeItemId(), item.version()));

		List<FridgeItem> items = findItemsToDelete(fridgeId, versions);

		LocalDateTime now = LocalDateTime.now(clock);
		items.forEach(item -> item.delete(now));
		// 하나씩 지울 때와 같이 삭제를 먼저 저장해 재료 행을 잡아 둔 뒤 활동 기록을 남긴다
		fridgeItemRepository.flush();
		items.forEach(item -> activityLogService.recordItem(userId, item, ActivityAction.DELETE));
		return new FridgeItemBulkDeleteResponse(List.copyOf(versions.keySet()));
	}

	// 다른 냉장고의 재료는 있는지도 알 수 없게 없는 재료와 같은 오류를 준다
	private List<FridgeItem> findItemsToDelete(Long fridgeId, Map<Long, Integer> versions) {
		List<FridgeItem> items = fridgeItemRepository.findAllByIdInOrderById(versions.keySet());
		if (items.size() != versions.size()
			|| items.stream().anyMatch(item -> item.isDeleted() || !item.getFridge().getId().equals(fridgeId))) {
			throw new BusinessException(ErrorCode.FRIDGE_ITEM_NOT_FOUND);
		}
		items.forEach(item -> validateVersion(item, versions.get(item.getId())));
		return items;
	}

	// 영수증에서 읽은 재료처럼 도감과 이어지지 않은 재료를 중앙 칸에 만든다
	private FridgeItem uncatalogedItem(Fridge fridge, FridgeItemBulkCreateRequest.Item entry, int sortOrder,
		LocalDate today, User createdBy) {
		return FridgeItem.builder()
			.fridge(fridge)
			.name(entry.name().strip())
			.emoji(blankToNull(entry.emoji()))
			.quantity(BigDecimal.ONE)
			.storage(entry.storage())
			.section(SectionType.CENTER)
			.sortOrder(sortOrder)
			.purchasedAt(today)
			.expiresAt(entry.expiresAt())
			.createdBy(createdBy)
			.build();
	}

	// 같은 냉장고에 동시에 재료를 넣으면 같은 순번(sortOrder)을 받으므로 냉장고 행을 잠가 하나씩 처리한다
	private Fridge lockFridge(Long fridgeId) {
		return fridgeRepository.findByIdForUpdate(fridgeId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_NOT_FOUND));
	}

	// MySQL REPEATABLE READ에서 일반 조회는 트랜잭션의 첫 조회 시점 스냅샷을 읽는다. 멤버인지 확인하는 조회가 냉장고를
	// 잠그기 전에 스냅샷을 잡아 두므로, 앞선 요청이 커밋한 재료까지 보려고 순번은 칸의 재료를 잠그며(최신 값으로) 읽어 매긴다.
	// 칸의 재료는 sortOrder 순서로 오므로 마지막 재료 다음 순번을 준다
	private int nextCenterSortOrder(Long fridgeId, StorageType storage) {
		List<FridgeItem> centerItems = fridgeItemRepository.findAllInSectionForUpdate(fridgeId, storage,
			SectionType.CENTER);
		return centerItems.isEmpty() ? 0 : centerItems.get(centerItems.size() - 1).getSortOrder() + 1;
	}

	// 재료를 고치거나 지우면 활동 기록을 넣으며 MySQL이 외래 키를 확인하려고 냉장고 행의 잠금을 기다린다.
	// 재료 행을 먼저 잡은 채 냉장고를 기다리면, 냉장고 → 칸의 재료 순서로 잠그는 옮기기 요청과 서로 기다리다
	// 교착 상태로 한쪽이 실패한다. 그래서 옮기기와 같은 순서(냉장고 → 재료)로 잠그고, 잠그며 다시 읽는다.
	// 다른 냉장고의 재료는 있는지도 알 수 없게 없는 재료와 같은 오류를 준다
	private FridgeItem lockAccessibleItem(Long userId, Long itemId) {
		Long fridgeId = fridgeItemRepository.findFridgeIdById(itemId)
			.filter(id -> fridgeAccessValidator.isMember(id, userId))
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_ITEM_NOT_FOUND));
		lockFridge(fridgeId);
		return fridgeItemRepository.findByIdForUpdate(itemId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_ITEM_NOT_FOUND));
	}

	// 화면이 불러온 뒤 다른 멤버가 고쳤으면 덮어쓰지 않게 막는다
	private void validateVersion(FridgeItem item, Integer version) {
		if (!item.getVersion().equals(version)) {
			throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
		}
	}

	private String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	// 수량이 없으면 단위도 쓰지 않는다. 수량만 적고 단위를 비우면 "개"로 본다
	private String unitOf(BigDecimal quantity, String unit) {
		if (quantity == null) {
			return null;
		}
		String stripped = blankToNull(unit);
		return stripped == null ? DEFAULT_UNIT : stripped;
	}

}
