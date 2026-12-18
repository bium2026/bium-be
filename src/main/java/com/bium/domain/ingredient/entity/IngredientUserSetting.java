package com.bium.domain.ingredient.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.UpdateTimestamp;

import com.bium.domain.user.entity.User;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 모든 사용자가 같이 쓰는 기본 재료에 한 사용자가 정한 이모지와 기본 유통기한.
 * 기본 재료 값은 그대로 두고, 정한 사용자의 도감 화면과 그 사용자가 넣거나 담는 재료에만 쓴다.
 * 비어 있는 값은 기본 재료 값을 쓴다. 둘 다 비면 행을 지운다.
 */
@Entity
@Table(name = "ingredient_user_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IngredientUserSetting {

	@EmbeddedId
	private IngredientUserSettingId id;

	@MapsId("userId")
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id")
	private User user;

	@MapsId("catalogId")
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "catalog_id")
	private IngredientCatalog catalog;

	@Column(length = 16)
	private String emoji;

	private Integer shelfLifeDays;

	@UpdateTimestamp
	private LocalDateTime updatedAt;

	public IngredientUserSetting(User user, IngredientCatalog catalog, String emoji, Integer shelfLifeDays) {
		this.id = new IngredientUserSettingId(user.getId(), catalog.getId());
		this.user = user;
		this.catalog = catalog;
		this.emoji = emoji;
		this.shelfLifeDays = shelfLifeDays;
	}

	public void change(String emoji, Integer shelfLifeDays) {
		this.emoji = emoji;
		this.shelfLifeDays = shelfLifeDays;
	}

}
