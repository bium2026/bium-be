package com.bium.domain.ingredient.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;

import jakarta.persistence.LockModeType;

public interface FridgeItemRepository extends JpaRepository<FridgeItem, Long> {

	// 응답에 도감 재료의 사진 주소를 담을 때 재료마다 쿼리가 나가지 않게 도감 재료를 함께 불러온다(아래 두 조회도 같다)
	@EntityGraph(attributePaths = "catalog")
	List<FridgeItem> findAllByFridgeIdAndDeletedAtIsNull(Long fridgeId);

	// 칸 안에서 보여 줄 순서대로 가져온다. 순서가 같으면 먼저 넣은 재료가 앞에 온다
	@EntityGraph(attributePaths = "catalog")
	List<FridgeItem> findAllByFridgeIdAndDeletedAtIsNullOrderBySortOrderAscIdAsc(Long fridgeId);

	// 유통기한 알림 메일에 넣을 재료. 내가 멤버인 모든 냉장고에서 유통기한이 dates 중 하루인 재료를 냉장고 이름과 함께 가져온다
	@Query("select i from FridgeItem i join fetch i.fridge f where i.deletedAt is null and i.expiresAt in :dates"
		+ " and f.id in (select m.fridge.id from FridgeMember m where m.user.id = :userId)"
		+ " order by i.expiresAt, f.id, i.sortOrder, i.id")
	List<FridgeItem> findExpiringForUser(Long userId, Collection<LocalDate> dates);

	// 피드 목록에서 냉장고마다 쿼리가 나가지 않게 여러 냉장고의 재료를 칸 안 순서대로 한 번에 가져온다
	@EntityGraph(attributePaths = "catalog")
	@Query("select i from FridgeItem i where i.fridge.id in :fridgeIds and i.deletedAt is null order by i.sortOrder, i.id")
	List<FridgeItem> findAllByFridgeIdInOrderBySortOrder(Collection<Long> fridgeIds);

	// 순번을 다시 매길 칸의 재료를 보여 주는 순서대로 잠그고 읽는다. 잠그는 조회는 MySQL에서 스냅샷 없이 최신 값을 읽어서
	// 앞선 요청이 커밋한 순번과 새 재료까지 본다
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i from FridgeItem i where i.fridge.id = :fridgeId and i.storage = :storage and i.section = :section"
		+ " and i.deletedAt is null order by i.sortOrder, i.id")
	List<FridgeItem> findAllInSectionForUpdate(Long fridgeId, StorageType storage, SectionType section);

	// 영양 정보는 도감 이름으로 찾고 냉장고 멤버인지 확인해서 둘을 함께 읽는다. 트랜잭션 없이 불려서 나중에 지연 로딩할 수 없다
	@Query("select i from FridgeItem i join fetch i.fridge left join fetch i.catalog"
		+ " where i.id = :id and i.deletedAt is null")
	Optional<FridgeItem> findWithCatalogById(Long id);

	// 영양 균형을 더할 재료를 도감과 함께 id 순서로 읽는다. storage가 null이면 냉장고 전체를 읽는다
	@Query("select i from FridgeItem i left join fetch i.catalog where i.fridge.id = :fridgeId and i.deletedAt is null"
		+ " and (:storage is null or i.storage = :storage) order by i.id")
	List<FridgeItem> findAllWithCatalogByFridgeId(Long fridgeId, StorageType storage);

	// 다음 구매 날짜 계산용. 지운·다 쓴 재료도 구매 기록이라 deleted_at으로 거르지 않고, 구매일이 있는 재료만 구매일, id 순서로 읽는다.
	// 다만 넣은 날 바로 휴지통으로 지운 재료는 잘못 넣은 것을 고친 것으로 보고 뺀다. 요리로 다 써서 지워진 재료는
	// 같은 날이어도 산 기록이라 남긴다. 요리를 되돌리면 차감 기록은 남고 요리 기록에 되돌린 시각만 적혀서 그 요리는 보지 않는다
	@Query("select i from FridgeItem i left join fetch i.catalog where i.fridge.id = :fridgeId"
		+ " and i.purchasedAt is not null"
		+ " and (i.deletedAt is null or cast(i.deletedAt as LocalDate) <> cast(i.createdAt as LocalDate)"
		+ " or exists (select c.id from CookingLogItem c where c.fridgeItem = i and c.deletedByDeduction = true"
		+ " and c.cookingLog.undoneAt is null))"
		+ " order by i.purchasedAt, i.id")
	List<FridgeItem> findAllPurchasedWithCatalogByFridgeId(Long fridgeId);

	// 여러 재료를 함께 고칠 때 MySQL이 행을 잠그는 순서를 요청끼리 같게 하려고 id 순서로 가져온다
	@Query("select i from FridgeItem i where i.id in :ids order by i.id")
	List<FridgeItem> findAllByIdInOrderById(Collection<Long> ids);

	// 냉장고를 먼저 잠그려고 재료를 잠그기 전에 냉장고 id만 읽는다. 재료 엔티티를 읽어 두면 뒤에서 잠그며 다시 읽어도
	// 처음 읽은 값을 그대로 쓰게 된다
	@Query("select i.fridge.id from FridgeItem i where i.id = :id and i.deletedAt is null")
	Optional<Long> findFridgeIdById(Long id);

	// 냉장고를 잠근 뒤에 부른다. 잠그는 조회라 그사이 바뀐 버전과 삭제 여부까지 최신 값으로 읽는다
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i from FridgeItem i where i.id = :id and i.deletedAt is null")
	Optional<FridgeItem> findByIdForUpdate(Long id);

}
