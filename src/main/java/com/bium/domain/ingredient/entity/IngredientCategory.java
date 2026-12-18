package com.bium.domain.ingredient.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// defaultPurchaseCycleDays는 구매 주기를 정하지 않은 도감 재료에 쓰는 기본 구매 주기(일)다.
// 채소·육류·유제품·과일은 일주일에 한 번 장 보는 것에 맞춰 7일, 기타는 양념·건조·가공식품처럼 오래 두는 재료가 많아 14일로 둔다
@Getter
@RequiredArgsConstructor
public enum IngredientCategory {
	VEGETABLE(7),  // 채소
	MEAT(7),       // 육류
	DAIRY(7),      // 유제품
	FRUIT(7),      // 과일
	ETC(14);       // 기타

	private final int defaultPurchaseCycleDays;
}
