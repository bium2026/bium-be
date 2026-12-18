package com.bium.domain.ingredient.service;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientUserSetting;
import com.bium.domain.ingredient.entity.IngredientUserSettingId;
import com.bium.domain.ingredient.repository.IngredientUserSettingRepository;

import lombok.RequiredArgsConstructor;

/**
 * 도감 재료로 냉장고 재료·장본 음식을 만들 때, 기본 재료에 그 사용자가 정한 이모지·기본 유통기한을 찾는다.
 */
@Component
@RequiredArgsConstructor
public class IngredientUserSettingFinder {

	private final IngredientUserSettingRepository ingredientUserSettingRepository;

	// 내 재료이거나 정한 값이 없으면 null이다
	public IngredientUserSetting find(Long userId, IngredientCatalog catalog) {
		if (catalog == null || !catalog.isShared()) {
			return null;
		}
		return ingredientUserSettingRepository.findById(new IngredientUserSettingId(userId, catalog.getId()))
			.orElse(null);
	}

	// 도감 재료 id → 내 설정
	public Map<Long, IngredientUserSetting> findAll(Long userId) {
		return ingredientUserSettingRepository.findAllByUserId(userId).stream()
			.collect(Collectors.toMap(setting -> setting.getId().getCatalogId(), Function.identity()));
	}

}
