package com.bium.domain.ingredient.entity;

import java.time.LocalDate;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.bium.domain.user.entity.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "ingredient_catalog", uniqueConstraints = @UniqueConstraint(columnNames = {"owner_key", "name"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IngredientCatalog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	// NULL이면 공용 도감, 값이 있으면 사용자 커스텀
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "owner_id")
	private User owner;

	// MySQL unique는 NULL끼리 중복으로 보지 않아서, 공용 도감(owner_id NULL)의 이름 중복을 막으려고 0으로 바꾼 생성 컬럼에 unique를 건다
	@Column(nullable = false, insertable = false, updatable = false,
		columnDefinition = "bigint generated always as (ifnull(owner_id, 0))")
	private Long ownerKey;

	@Column(nullable = false, length = 50)
	private String name;

	// 도감 화면에 보여 줄 아이콘 이모지
	@Column(length = 16)
	private String emoji;

	// ERD대로 varchar(30)에 저장한다. @Enumerated만 두면 MySQL enum 컬럼으로 만들어진다
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 30)
	private IngredientCategory category;

	@Enumerated(EnumType.STRING)
	private StorageType defaultStorage;

	// 기본 유통기한(일)
	private Integer shelfLifeDays;

	// 기본 구매 주기(일). 비어 있으면 카테고리의 기본 구매 주기를 쓴다(purchaseCycleDaysOrDefault)
	private Integer purchaseCycleDays;

	@Column(length = 10)
	private String defaultUnit;

	// 사용자가 이모지 대신 올린 사진(ingredient_images)의 키. 없으면 이모지를 보여 준다
	@Column(length = 36)
	private String imageKey;

	@Builder
	public IngredientCatalog(User owner, String name, String emoji, IngredientCategory category,
		StorageType defaultStorage, Integer shelfLifeDays, Integer purchaseCycleDays, String defaultUnit) {
		this.owner = owner;
		this.name = name;
		this.emoji = emoji;
		this.category = category;
		this.defaultStorage = defaultStorage;
		this.shelfLifeDays = shelfLifeDays;
		this.purchaseCycleDays = purchaseCycleDays;
		this.defaultUnit = defaultUnit;
	}

	// 공용 도감(기본 재료)은 모든 사용자가 쓰고, 사용자가 지울 수 없다
	public boolean isShared() {
		return owner == null;
	}

	// 내가 추가한 재료를 고친다. 사진은 changeImageKey로 따로 바꾼다
	public void update(String name, String emoji, IngredientCategory category, Integer shelfLifeDays,
		Integer purchaseCycleDays) {
		this.name = name;
		this.emoji = emoji;
		this.category = category;
		this.shelfLifeDays = shelfLifeDays;
		this.purchaseCycleDays = purchaseCycleDays;
	}

	// 기본 재료 파일의 구매 주기가 바뀌면 이미 넣어 둔 기본 재료에도 맞춘다(BasicIngredientCatalogSeeder)
	public void changePurchaseCycleDays(Integer purchaseCycleDays) {
		this.purchaseCycleDays = purchaseCycleDays;
	}

	public void changeEmoji(String emoji) {
		this.emoji = emoji;
	}

	// 냉장고 재료로 복사하거나 장보기 달력을 계산할 때 쓰는 구매 주기(일). 정하지 않았으면 카테고리 기본값이고,
	// 카테고리도 없으면 null이다
	public Integer purchaseCycleDaysOrDefault() {
		if (purchaseCycleDays != null) {
			return purchaseCycleDays;
		}
		return category == null ? null : category.getDefaultPurchaseCycleDays();
	}

	public void changeImageKey(String imageKey) {
		this.imageKey = imageKey;
	}

	// 기본 재료에 사용자가 정한 이모지가 있으면 그 값을, 없으면 이 재료의 이모지를 쓴다. mine은 없으면 null이다
	public String emojiFor(IngredientUserSetting mine) {
		return mine != null && mine.getEmoji() != null ? mine.getEmoji() : emoji;
	}

	// 기본 재료에 사용자가 정한 기본 유통기한이 있으면 그 값을, 없으면 이 재료의 기본 유통기한을 쓴다
	public Integer shelfLifeDaysFor(IngredientUserSetting mine) {
		return mine != null && mine.getShelfLifeDays() != null ? mine.getShelfLifeDays() : shelfLifeDays;
	}

	// 장 본 날부터 기본 유통기한만큼 더한 날을 유통기한으로 삼는다. 기본 재료는 사용자가 정한 기본 유통기한을 먼저 쓴다
	public LocalDate calculateExpiresAt(LocalDate purchasedAt, IngredientUserSetting mine) {
		Integer days = shelfLifeDaysFor(mine);
		return days == null ? null : purchasedAt.plusDays(days);
	}

}
