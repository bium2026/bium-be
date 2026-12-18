package com.bium.domain.shopping.dto;

import java.time.LocalDate;

import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// 장본 음식을 끌어다 놓은 냉장고 위치를 받는다. index는 놓을 칸 안에서 0부터 센 위치다.
// expiresAt을 보내면 그 날을 유통기한으로 넣고, 없거나 null이면 장본 음식에 저장된 유통기한을 그대로 쓴다.
// 오늘은 서버 기본 시간대(Asia/Seoul, BiumApplication)로 본다
public record PurchasedItemMoveRequest(
	@NotNull(message = "보관 위치를 선택해 주세요.")
	StorageType storage,
	@NotNull(message = "칸을 선택해 주세요.")
	SectionType section,
	@NotNull(message = "놓을 위치를 보내 주세요.")
	@Min(value = 0, message = "놓을 위치는 0 이상이어야 합니다.")
	Integer index,
	@FutureOrPresent(message = "유통기한은 오늘부터 정할 수 있습니다.")
	LocalDate expiresAt
) {
}
