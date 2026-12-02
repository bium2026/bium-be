package com.bium.domain.ingredient.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.dao.DataIntegrityViolationException;

import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.ingredient.repository.IngredientCatalogRepository;
import com.bium.domain.ingredient.service.BasicIngredientCatalogSeeder.BasicIngredient;
import com.bium.domain.ingredient.service.BasicIngredientCatalogSeeder.SeedResult;
import com.bium.global.util.TextPatterns;

class BasicIngredientCatalogSeederTest {

	private final IngredientCatalogRepository ingredientCatalogRepository = mock(IngredientCatalogRepository.class);
	private final BasicIngredientCatalogSeeder seeder = new BasicIngredientCatalogSeeder(ingredientCatalogRepository);

	@Test
	void 파일의_기본_재료는_이름이_겹치지_않고_도감_추가_규칙을_지킨다() {
		List<BasicIngredient> ingredients = seeder.readBasicIngredients();

		assertThat(ingredients).hasSize(76);
		assertThat(ingredients).extracting(BasicIngredient::name).doesNotHaveDuplicates();
		// 사용자가 도감에 추가할 때의 검증(IngredientCatalogCreateRequest)과 같은 범위를 지킨다
		assertThat(ingredients).allSatisfy(ingredient -> {
			assertThat(ingredient.name()).isNotBlank().hasSizeLessThanOrEqualTo(30).isEqualTo(ingredient.name().strip());
			assertThat(ingredient.emoji()).isNotBlank().hasSizeLessThanOrEqualTo(16).matches(TextPatterns.SINGLE_EMOJI);
			assertThat(ingredient.shelfLifeDays()).isBetween(1, 365);
			assertThat(ingredient.purchaseCycleDays()).isBetween(1, 365);
		});
		assertThat(ingredients).extracting(BasicIngredient::category)
			.contains(IngredientCategory.VEGETABLE, IngredientCategory.MEAT, IngredientCategory.DAIRY,
				IngredientCategory.FRUIT, IngredientCategory.ETC);
	}

	@Test
	void 공용_도감에_없는_이름만_넣는다() {
		IngredientCatalog existingOnion = IngredientCatalog.builder().name("양파").emoji("🧅").purchaseCycleDays(14).build();
		given(ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc()).willReturn(List.of(existingOnion));

		SeedResult result = seeder.seed(List.of(
			new BasicIngredient("양파", "🧅", IngredientCategory.VEGETABLE, StorageType.ROOM, 30, 14),
			new BasicIngredient("두부", "🧈", IngredientCategory.ETC, StorageType.FRIDGE, 5, 4)));

		assertThat(result).isEqualTo(new SeedResult(1, 0));
		List<IngredientCatalog> saved = savedCatalogs();
		assertThat(saved).hasSize(1);
		IngredientCatalog tofu = saved.get(0);
		assertThat(tofu.getName()).isEqualTo("두부");
		assertThat(tofu.isShared()).isTrue();
		assertThat(tofu.getCategory()).isEqualTo(IngredientCategory.ETC);
		assertThat(tofu.getDefaultStorage()).isEqualTo(StorageType.FRIDGE);
		assertThat(tofu.getShelfLifeDays()).isEqualTo(5);
		assertThat(tofu.getPurchaseCycleDays()).isEqualTo(4);
	}

	@Test
	void 이미_있는_기본_재료는_구매_주기만_파일_값으로_맞춘다() {
		// 구매 주기 칸이 생기기 전에 넣은 기본 재료
		IngredientCatalog existingOnion = IngredientCatalog.builder()
			.name("양파").emoji("🧅").category(IngredientCategory.VEGETABLE).defaultStorage(StorageType.ROOM)
			.shelfLifeDays(30).build();
		IngredientCatalog existingMilk = IngredientCatalog.builder()
			.name("우유").emoji("🥛").category(IngredientCategory.DAIRY).shelfLifeDays(10).purchaseCycleDays(7).build();
		given(ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc())
			.willReturn(List.of(existingOnion, existingMilk));

		SeedResult result = seeder.seed(List.of(
			new BasicIngredient("양파", "🧅", IngredientCategory.VEGETABLE, StorageType.FRIDGE, 99, 14),
			new BasicIngredient("우유", "🥛", IngredientCategory.DAIRY, StorageType.FRIDGE, 10, 4)));

		assertThat(result).isEqualTo(new SeedResult(0, 2));
		assertThat(savedCatalogs()).containsExactly(existingOnion, existingMilk);
		assertThat(existingOnion.getPurchaseCycleDays()).isEqualTo(14);
		assertThat(existingMilk.getPurchaseCycleDays()).isEqualTo(4);
		// 구매 주기 말고는 그대로 둔다
		assertThat(existingOnion.getDefaultStorage()).isEqualTo(StorageType.ROOM);
		assertThat(existingOnion.getShelfLifeDays()).isEqualTo(30);
	}

	@Test
	void 이미_있는_기본_재료의_이모지를_파일_값으로_맞춘다() {
		IngredientCatalog existingRadish = IngredientCatalog.builder()
			.name("무").emoji("🥬").category(IngredientCategory.VEGETABLE).defaultStorage(StorageType.FRIDGE)
			.shelfLifeDays(14).purchaseCycleDays(14).build();
		given(ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc()).willReturn(List.of(existingRadish));

		SeedResult result = seeder.seed(List.of(
			new BasicIngredient("무", "⚪", IngredientCategory.VEGETABLE, StorageType.FRIDGE, 14, 14)));

		assertThat(result).isEqualTo(new SeedResult(0, 1));
		assertThat(savedCatalogs()).containsExactly(existingRadish);
		assertThat(existingRadish.getEmoji()).isEqualTo("⚪");
		assertThat(existingRadish.getPurchaseCycleDays()).isEqualTo(14);
	}

	@Test
	void 무_배추_양배추_상추는_이모지가_서로_다르다() {
		Map<String, String> emojiByName = seeder.readBasicIngredients().stream()
			.collect(Collectors.toMap(BasicIngredient::name, BasicIngredient::emoji));

		assertThat(List.of("무", "배추", "양배추", "상추")).extracting(emojiByName::get).doesNotHaveDuplicates();
	}

	@Test
	void 넣거나_맞출_재료가_없으면_저장하지_않는다() {
		IngredientCatalog existingOnion = IngredientCatalog.builder().name("양파").emoji("🧅").purchaseCycleDays(14).build();
		given(ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc()).willReturn(List.of(existingOnion));

		SeedResult result = seeder.seed(List.of(
			new BasicIngredient("양파", "🧅", IngredientCategory.VEGETABLE, StorageType.ROOM, 30, 14)));

		assertThat(result).isEqualTo(new SeedResult(0, 0));
		verify(ingredientCatalogRepository, never()).saveAll(any());
	}

	@Test
	void 저장하다_실패해도_서버는_켜진다() {
		given(ingredientCatalogRepository.findAllByOwnerIsNullOrderByIdAsc()).willReturn(List.of());
		willThrow(new DataIntegrityViolationException("duplicate")).given(ingredientCatalogRepository).saveAll(any());

		seeder.run(new DefaultApplicationArguments());

		verify(ingredientCatalogRepository).saveAll(any());
	}

	@SuppressWarnings("unchecked")
	private List<IngredientCatalog> savedCatalogs() {
		ArgumentCaptor<List<IngredientCatalog>> captor = ArgumentCaptor.forClass(List.class);
		verify(ingredientCatalogRepository).saveAll(captor.capture());
		return captor.getValue();
	}

}
