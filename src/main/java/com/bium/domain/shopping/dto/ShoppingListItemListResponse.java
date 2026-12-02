package com.bium.domain.shopping.dto;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.shopping.entity.MarketPrice;
import com.bium.domain.shopping.entity.ShoppingListItem;

public record ShoppingListItemListResponse(List<ShoppingListItemResponse> items) {

	// prices는 재료 이름으로 찾은 시세, categoryOf는 요청한 사용자의 도감으로 항목의 카테고리를 찾는다
	public static ShoppingListItemListResponse of(List<ShoppingListItem> items, Map<String, MarketPrice> prices,
		Function<ShoppingListItem, IngredientCategory> categoryOf) {
		return new ShoppingListItemListResponse(items.stream()
			.map(item -> ShoppingListItemResponse.of(item, prices.get(item.getName()), categoryOf.apply(item)))
			.toList());
	}

}
