package com.bium.domain.ingredient.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.bium.domain.ingredient.dto.IngredientCatalogCreateRequest;
import com.bium.domain.ingredient.dto.IngredientCatalogListResponse;
import com.bium.domain.ingredient.dto.IngredientCatalogMySettingsRequest;
import com.bium.domain.ingredient.dto.IngredientCatalogResponse;
import com.bium.domain.ingredient.service.IngredientCatalogService;
import com.bium.global.response.ApiResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/ingredient-catalogs")
@RequiredArgsConstructor
public class IngredientCatalogController {

	private final IngredientCatalogService ingredientCatalogService;

	@GetMapping
	public ResponseEntity<ApiResponse<IngredientCatalogListResponse>> getMyCatalog(@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.getMyCatalog(Long.valueOf(jwt.getSubject()))));
	}

	@PostMapping
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> create(@AuthenticationPrincipal Jwt jwt,
		@Valid @RequestBody IngredientCatalogCreateRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
			ingredientCatalogService.create(Long.valueOf(jwt.getSubject()), request)));
	}

	// 내가 추가한 재료만 고칠 수 있다. 입력 규칙은 추가할 때와 같다
	@PutMapping("/{catalogId}")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> update(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId, @Valid @RequestBody IngredientCatalogCreateRequest request) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.update(Long.valueOf(jwt.getSubject()), catalogId, request)));
	}

	// 기본 재료에 내 이모지·기본 유통기한을 정한다. 이름·카테고리는 바꿀 수 없다
	@PutMapping("/{catalogId}/my-settings")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> changeMySettings(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId, @Valid @RequestBody IngredientCatalogMySettingsRequest request) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.changeMySettings(Long.valueOf(jwt.getSubject()), catalogId, request)));
	}

	// 프론트의 공통 요청 함수는 응답 본문을 읽어 성공 여부를 판단하므로 204 대신 공통 응답 형식으로 돌려준다
	@DeleteMapping("/{catalogId}")
	public ResponseEntity<ApiResponse<Void>> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long catalogId) {
		ingredientCatalogService.delete(Long.valueOf(jwt.getSubject()), catalogId);
		return ResponseEntity.ok(ApiResponse.success(null));
	}

	// 사진은 multipart의 image 칸으로 받는다
	@PutMapping("/{catalogId}/image")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> changeImage(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId, @RequestPart(required = false) MultipartFile image) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.changeImage(Long.valueOf(jwt.getSubject()), catalogId, image)));
	}

	@DeleteMapping("/{catalogId}/image")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> removeImage(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.removeImage(Long.valueOf(jwt.getSubject()), catalogId)));
	}

	@PostMapping("/{catalogId}/favorite")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> addFavorite(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.addFavorite(Long.valueOf(jwt.getSubject()), catalogId)));
	}

	@DeleteMapping("/{catalogId}/favorite")
	public ResponseEntity<ApiResponse<IngredientCatalogResponse>> removeFavorite(@AuthenticationPrincipal Jwt jwt,
		@PathVariable Long catalogId) {
		return ResponseEntity.ok(ApiResponse.success(
			ingredientCatalogService.removeFavorite(Long.valueOf(jwt.getSubject()), catalogId)));
	}

}
