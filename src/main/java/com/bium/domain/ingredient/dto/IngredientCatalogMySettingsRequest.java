package com.bium.domain.ingredient.dto;

import com.bium.global.util.TextPatterns;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 기본 재료에 내 이모지와 기본 유통기한을 정한다. 두 값을 통째로 바꾸며, 비우거나(null) 빈 이모지를 보내면
 * 그 값은 내 설정을 지우고 기본 재료 값을 쓴다. 규칙은 내 재료를 추가할 때(IngredientCatalogCreateRequest)와 같다.
 */
public record IngredientCatalogMySettingsRequest(
	@Size(max = 16, message = "아이콘이 너무 깁니다.")
	@Pattern(regexp = TextPatterns.SINGLE_EMOJI, message = "아이콘은 이모지 한 개로 넣어 주세요.")
	String emoji,
	@Min(value = 1, message = "기본 유통기한은 1~365일 사이로 입력해 주세요.")
	@Max(value = 365, message = "기본 유통기한은 1~365일 사이로 입력해 주세요.")
	Integer shelfLifeDays
) {
}
