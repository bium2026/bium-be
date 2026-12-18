package com.bium.domain.ingredient.dto;

import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.ingredient.entity.IngredientUserSetting;
import com.bium.domain.ingredient.entity.StorageType;

// imageUrl은 이모지 대신 올린 사진 주소다. 있으면 화면은 이모지 대신 사진을 보여 준다.
// 기본 재료는 응답을 받는 사용자가 직접 올린 사진만 담긴다(IngredientImageLookup)
// defaultStorage는 냉장고에 넣을 때 처음 골라 둘 보관 위치다. 기본 재료에 정해져 있고, 정해 두지 않은 재료는 null이다
// purchaseCycleDays는 재료에 정해 둔 구매 주기(일)다. 기본 재료에는 정해져 있고, 정하지 않은 재료는 null이며 카테고리 기본값을 쓴다
// 기본 재료의 emoji·shelfLifeDays는 응답을 받는 사용자가 정한 값이 있으면 그 값이고, customized는 그런 값이 있는지다.
// 내 재료는 늘 false다
public record IngredientCatalogResponse(Long id, String name, String emoji, String imageUrl,
	IngredientCategory category, StorageType defaultStorage, Integer shelfLifeDays, Integer purchaseCycleDays,
	boolean favorite, boolean basic, boolean customized) {

	public static IngredientCatalogResponse from(IngredientCatalog catalog, boolean favorite,
		IngredientImageLookup images, IngredientUserSetting mine) {
		return new IngredientCatalogResponse(catalog.getId(), catalog.getName(), catalog.emojiFor(mine),
			images.urlOf(catalog), catalog.getCategory(), catalog.getDefaultStorage(), catalog.shelfLifeDaysFor(mine),
			catalog.getPurchaseCycleDays(), favorite, catalog.isShared(), mine != null);
	}

}
