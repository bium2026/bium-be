package com.bium.domain.shopping.service;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.ingredient.repository.IngredientCatalogRepository;
import com.bium.domain.shopping.entity.ShoppingListItem;

import lombok.RequiredArgsConstructor;

/**
 * 장보기 목록을 종류별로 묶을 수 있게 항목마다 도감 카테고리를 찾는다.
 * 항목에 이어진 도감 재료가 있으면 그 카테고리, 없으면 요청한 사용자가 볼 수 있는 도감에서 이름(공백을 뺀 값)이 같은
 * 재료의 카테고리를 쓴다. 내 재료가 기본 재료보다 먼저다. 맞는 재료가 없으면 null이고 화면은 '기타'로 묶는다.
 */
@Component
@RequiredArgsConstructor
public class ShoppingItemCategoryResolver {

	private final IngredientCatalogRepository ingredientCatalogRepository;

	public Categories forUser(Long userId) {
		Map<String, IngredientCategory> byName = new HashMap<>();
		for (IngredientCatalog catalog : ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc()) {
			put(byName, catalog);
		}
		// 같은 이름이면 내 재료의 카테고리로 덮어쓴다
		for (IngredientCatalog catalog : ingredientCatalogRepository.findAllByOwnerIdOrderByIdDesc(userId)) {
			byName.put(compact(catalog.getName()), catalog.getCategory());
		}
		return new Categories(byName);
	}

	private static void put(Map<String, IngredientCategory> byName, IngredientCatalog catalog) {
		if (catalog.getCategory() != null) {
			byName.putIfAbsent(compact(catalog.getName()), catalog.getCategory());
		}
	}

	private static String compact(String name) {
		return name.replaceAll("\\s", "");
	}

	public record Categories(Map<String, IngredientCategory> byName) {

		public IngredientCategory of(ShoppingListItem item) {
			if (item.getCatalog() != null && item.getCatalog().getCategory() != null) {
				return item.getCatalog().getCategory();
			}
			return byName.get(compact(item.getName()));
		}

	}

}
