package com.bium.global.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

	INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
	UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
	LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 일치하지 않습니다."),
	INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "로그인이 만료됐습니다. 다시 로그인해 주세요."),
	// 로그인한 채로 비밀번호를 확인하는 API라 401로 알리면 화면이 로그인 만료로 보고 토큰을 지운다
	WRONG_PASSWORD(HttpStatus.BAD_REQUEST, "비밀번호가 일치하지 않습니다."),
	SAME_PASSWORD(HttpStatus.BAD_REQUEST, "지금 쓰는 비밀번호와 다른 비밀번호를 입력해 주세요."),
	DUPLICATE_EMAIL(HttpStatus.CONFLICT, "이미 가입한 이메일입니다."),
	FRIDGE_NOT_FOUND(HttpStatus.NOT_FOUND, "냉장고를 찾을 수 없습니다."),
	FRIDGE_OWNER_ONLY(HttpStatus.FORBIDDEN, "냉장고 소유자만 할 수 있습니다."),
	FRIDGE_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 속한 냉장고가 있어 새 냉장고를 만들 수 없습니다."),
	FRIDGE_MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "냉장고 멤버를 찾을 수 없습니다."),
	OWNER_CANNOT_LEAVE(HttpStatus.CONFLICT, "소유자는 냉장고를 나가거나 내보내질 수 없습니다."),
	INVITE_NOT_FOUND(HttpStatus.NOT_FOUND, "초대 코드를 찾을 수 없습니다."),
	INVITE_EXPIRED(HttpStatus.GONE, "만료된 초대 코드입니다. 새 코드를 받아 주세요."),
	ALREADY_FRIDGE_MEMBER(HttpStatus.CONFLICT, "이미 이 냉장고의 멤버입니다."),
	ALREADY_FRIDGE_OWNER(HttpStatus.CONFLICT, "이미 이 냉장고의 소유자입니다."),
	FRIDGE_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "재료를 찾을 수 없습니다."),
	FRIDGE_DOOR_FULL(HttpStatus.CONFLICT, "문칸에는 재료를 5개까지 넣을 수 있습니다."),
	CATALOG_NOT_FOUND(HttpStatus.NOT_FOUND, "도감에서 재료를 찾을 수 없습니다."),
	DUPLICATE_CATALOG_NAME(HttpStatus.CONFLICT, "이미 도감에 있는 재료입니다."),
	CATALOG_NOT_BASIC(HttpStatus.BAD_REQUEST, "내가 추가한 재료는 재료 수정으로 고쳐 주세요."),
	INVALID_INGREDIENT_IMAGE(HttpStatus.BAD_REQUEST, "JPG나 PNG 사진을 올려 주세요. 가로·세로는 4096px까지 올릴 수 있습니다."),
	INGREDIENT_IMAGE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "재료 사진은 5MB까지 올릴 수 있습니다."),
	INGREDIENT_IMAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "사진을 찾을 수 없습니다."),
	PURCHASED_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "장본 음식을 찾을 수 없습니다."),
	SHOPPING_LIST_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "장보기 목록에서 재료를 찾을 수 없습니다."),
	FEED_COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "코멘트를 찾을 수 없습니다."),
	FEED_COMMENT_DELETE_FORBIDDEN(HttpStatus.FORBIDDEN, "코멘트를 쓴 사람이나 냉장고 주인만 지울 수 있습니다."),
	FEED_COMMENT_EDIT_FORBIDDEN(HttpStatus.FORBIDDEN, "코멘트를 쓴 사람만 고칠 수 있습니다."),
	OWN_FRIDGE_REACTION_FORBIDDEN(HttpStatus.FORBIDDEN, "내가 속한 냉장고에는 좋아요나 저장을 할 수 없습니다."),
	CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "다른 멤버가 먼저 수정했습니다. 새로고침한 뒤 다시 시도해 주세요."),
	RECIPE_NOT_FOUND(HttpStatus.NOT_FOUND, "레시피를 찾을 수 없습니다."),
	COOKING_LOG_NOT_FOUND(HttpStatus.NOT_FOUND, "요리 기록을 찾을 수 없습니다."),
	ALREADY_UNDONE(HttpStatus.CONFLICT, "이미 되돌린 요리입니다."),
	NO_USABLE_INGREDIENT(HttpStatus.UNPROCESSABLE_CONTENT, "유통기한이 남아 있는 재료가 없어 추천할 수 없습니다."),
	DISH_NOT_RECOGNIZED(HttpStatus.UNPROCESSABLE_CONTENT, "어떤 음식인지 알 수 없습니다. 음식 이름을 다시 입력해 주세요."),
	TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
	AI_REQUEST_FAILED(HttpStatus.BAD_GATEWAY, "레시피 추천에 실패했습니다. 잠시 후 다시 시도해 주세요."),
	RECIPE_NO_RESULT(HttpStatus.BAD_GATEWAY, "추천할 수 있는 레시피를 받지 못했습니다. 다시 시도해 주세요."),
	AI_QUOTA_EXCEEDED(HttpStatus.SERVICE_UNAVAILABLE, "AI 사용 한도를 넘었습니다. 잠시 후 다시 시도해 주세요."),
	INVALID_RECEIPT_IMAGE(HttpStatus.BAD_REQUEST, "JPG, PNG, WEBP 사진을 올려 주세요."),
	// 큰 JPG·PNG는 서버가 줄여서 보내지만 WEBP는 줄일 수 없다
	RECEIPT_IMAGE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "사진이 너무 큽니다. 3MB 이하 사진이나 JPG·PNG 사진으로 올려 주세요."),
	IMAGE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "사진은 10MB까지 올릴 수 있습니다."),
	RECEIPT_SCAN_FAILED(HttpStatus.BAD_GATEWAY, "영수증을 읽지 못했습니다. 잠시 후 다시 시도해 주세요."),
	RECEIPT_NOT_RECOGNIZED(HttpStatus.BAD_REQUEST, "영수증 인식에 실패했습니다. 영수증이 잘 보이게 다시 찍어 주세요."),
	NUTRITION_FETCH_FAILED(HttpStatus.BAD_GATEWAY, "영양 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."),
	NOTIFICATION_EMAIL_REQUIRED(HttpStatus.BAD_REQUEST, "알림을 받을 이메일을 먼저 입력해 주세요."),
	NOTIFICATION_TIMING_REQUIRED(HttpStatus.BAD_REQUEST, "알림을 켜려면 D-3과 D-day 중 하나 이상 골라 주세요."),
	NOTIFICATION_MAIL_FAILED(HttpStatus.BAD_GATEWAY, "알림 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요."),
	INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");

	private final HttpStatus status;
	private final String message;

}
