package com.bium.domain.shopping.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotNull;

// 냉장고에 넣기 전에 장본 음식의 유통기한을 고친다. 오늘은 서버 기본 시간대(Asia/Seoul, BiumApplication)로 본다
public record PurchasedItemUpdateRequest(
	@NotNull(message = "유통기한을 입력해 주세요.")
	@FutureOrPresent(message = "유통기한은 오늘부터 정할 수 있습니다.")
	LocalDate expiresAt
) {
}
