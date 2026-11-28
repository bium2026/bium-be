package com.bium.domain.ingredient.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.auth.service.JwtProvider;
import com.bium.domain.fridge.entity.Fridge;
import com.bium.domain.fridge.entity.FridgeMember;
import com.bium.domain.fridge.entity.MemberRole;
import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.user.entity.User;
import com.jayway.jsonpath.JsonPath;

import jakarta.persistence.EntityManager;

/**
 * 도감 재료의 구매 주기를 정하거나 비워 두고, 비워 두면 카테고리 기본값이 냉장고 재료와 장보기 달력에 쓰이는지 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IngredientCatalogPurchaseCycleTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private EntityManager em;

	@Autowired
	private JwtProvider jwtProvider;

	private User user;
	private String token;
	private Fridge fridge;

	@BeforeEach
	void setUp() {
		user = em.merge(new User("cycle-user", "password", "사용자"));
		token = jwtProvider.createAccessToken(user.getId());
		fridge = em.merge(new Fridge("우리 냉장고"));
		em.persist(new FridgeMember(fridge, user, MemberRole.OWNER));
	}

	@Test
	void 도감에_추가할_때_구매_주기를_정하거나_비워_둘_수_있다() throws Exception {
		createCatalog("""
			{"name": "콩국수 면", "emoji": "🍜", "category": "ETC", "shelfLifeDays": 30, "purchaseCycleDays": 21}
			""")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.purchaseCycleDays").value(21));
		createCatalog("""
			{"name": "곤약", "emoji": "🍢", "category": "ETC", "shelfLifeDays": 30}
			""")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.purchaseCycleDays").value(nullValue()));
	}

	@Test
	void 고칠_때_구매_주기를_바꾸고_비우면_지운다() throws Exception {
		IngredientCatalog kimchi = catalog(user, "엄마표 김치", IngredientCategory.ETC, null);

		updateCatalog(kimchi.getId(), """
			{"name": "엄마표 김치", "emoji": "🥬", "category": "ETC", "shelfLifeDays": 60, "purchaseCycleDays": 10}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.purchaseCycleDays").value(10));
		updateCatalog(kimchi.getId(), """
			{"name": "엄마표 김치", "emoji": "🥬", "category": "ETC", "shelfLifeDays": 60}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.purchaseCycleDays").value(nullValue()));
	}

	@Test
	void 구매_주기는_1일에서_365일까지다() throws Exception {
		createCatalog("""
			{"name": "곤약", "emoji": "🍢", "category": "ETC", "shelfLifeDays": 30, "purchaseCycleDays": 0}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.error.message").value("구매 주기는 1~365일 사이로 입력해 주세요."));
		IngredientCatalog kimchi = catalog(user, "엄마표 김치", IngredientCategory.ETC, null);
		updateCatalog(kimchi.getId(), """
			{"name": "엄마표 김치", "emoji": "🥬", "category": "ETC", "shelfLifeDays": 60, "purchaseCycleDays": 366}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.message").value("구매 주기는 1~365일 사이로 입력해 주세요."));
	}

	@Test
	void 목록에_재료의_구매_주기를_준다() throws Exception {
		catalog(null, "우유", IngredientCategory.DAIRY, 4);
		catalog(user, "엄마표 김치", IngredientCategory.ETC, null);

		mockMvc.perform(get("/api/ingredient-catalogs").header(HttpHeaders.AUTHORIZATION, bearer()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.ingredients[?(@.name=='우유')].purchaseCycleDays").value(4))
			// 조건으로 고르면 배열로 온다
			.andExpect(jsonPath("$.data.ingredients[?(@.name=='엄마표 김치')].purchaseCycleDays").value(contains(nullValue())));
	}

	@Test
	void 냉장고에_넣으면_도감의_구매_주기를_복사하고_비어_있으면_카테고리_기본값을_복사한다() throws Exception {
		IngredientCatalog milk = catalog(null, "우유", IngredientCategory.DAIRY, 4);
		IngredientCatalog carrot = catalog(user, "흙당근", IngredientCategory.VEGETABLE, null);
		IngredientCatalog kimchi = catalog(user, "엄마표 김치", IngredientCategory.ETC, null);

		assertThat(addToFridge(milk).getPurchaseCycleDays()).isEqualTo(4);
		assertThat(addToFridge(carrot).getPurchaseCycleDays()).isEqualTo(7);
		assertThat(addToFridge(kimchi).getPurchaseCycleDays()).isEqualTo(14);
	}

	@Test
	void 장본_음식을_냉장고로_옮겨도_비어_있는_구매_주기는_카테고리_기본값을_복사한다() throws Exception {
		IngredientCatalog carrot = catalog(user, "흙당근", IngredientCategory.VEGETABLE, null);
		String created = mockMvc.perform(post("/api/fridges/{fridgeId}/purchased-items", fridge.getId())
				.header(HttpHeaders.AUTHORIZATION, bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"catalogId": %d}
					""".formatted(carrot.getId())))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		Number purchasedItemId = JsonPath.read(created, "$.data.id");

		String moved = mockMvc.perform(post("/api/purchased-items/{purchasedItemId}/move", purchasedItemId.longValue())
				.header(HttpHeaders.AUTHORIZATION, bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"storage": "FRIDGE", "section": "CENTER", "index": 0}
					"""))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		Number itemId = JsonPath.read(moved, "$.data.id");

		em.flush();
		em.clear();
		assertThat(em.find(FridgeItem.class, itemId.longValue()).getPurchaseCycleDays()).isEqualTo(7);
	}

	@Test
	void 구매_주기가_생기기_전에_한_번_넣은_재료는_도감의_구매_주기로_장보기_달력에_나온다() throws Exception {
		IngredientCatalog milk = catalog(null, "우유", IngredientCategory.DAIRY, 4);
		IngredientCatalog kimchi = catalog(user, "엄마표 김치", IngredientCategory.ETC, null);
		// 구매 주기를 복사하지 않던 때 넣은 재료
		saveItem("우유", milk, null, "2026-11-20");
		saveItem("엄마표 김치", kimchi, null, "2026-11-20");
		// 도감과 이어지지 않은 재료는 구매 주기를 알 수 없어 그대로 뺀다
		saveItem("떡볶이", null, null, "2026-11-20");
		// 재료에 0이 들어 있으면 지금처럼 뺀다
		saveItem("소금", catalog(user, "소금", IngredientCategory.ETC, 30), 0, "2026-11-20");

		mockMvc.perform(get("/api/fridges/{fridgeId}/purchase-schedule", fridge.getId())
				.header(HttpHeaders.AUTHORIZATION, bearer()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items.length()").value(2))
			.andExpect(jsonPath("$.data.items[0].name").value("우유"))
			.andExpect(jsonPath("$.data.items[0].cycleDays").value(4))
			.andExpect(jsonPath("$.data.items[0].nextPurchaseDate").value("2026-11-24"))
			.andExpect(jsonPath("$.data.items[1].name").value("엄마표 김치"))
			.andExpect(jsonPath("$.data.items[1].cycleDays").value(14))
			.andExpect(jsonPath("$.data.items[1].nextPurchaseDate").value("2026-12-04"));
	}

	private IngredientCatalog catalog(User owner, String name, IngredientCategory category, Integer purchaseCycleDays) {
		IngredientCatalog catalog = IngredientCatalog.builder()
			.owner(owner)
			.name(name)
			.emoji("🥬")
			.category(category)
			.defaultStorage(StorageType.FRIDGE)
			.shelfLifeDays(7)
			.purchaseCycleDays(purchaseCycleDays)
			.build();
		em.persist(catalog);
		return catalog;
	}

	private FridgeItem addToFridge(IngredientCatalog catalog) throws Exception {
		String body = mockMvc.perform(post("/api/fridges/{fridgeId}/items", fridge.getId())
				.header(HttpHeaders.AUTHORIZATION, bearer())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"catalogId": %d, "name": "%s", "emoji": "🥬", "storage": "FRIDGE"}
					""".formatted(catalog.getId(), catalog.getName())))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		Number itemId = JsonPath.read(body, "$.data.id");
		em.flush();
		em.clear();
		return em.find(FridgeItem.class, itemId.longValue());
	}

	private void saveItem(String name, IngredientCatalog catalog, Integer purchaseCycleDays, String purchasedAt) {
		em.persist(FridgeItem.builder()
			.fridge(fridge)
			.catalog(catalog)
			.name(name)
			.quantity(BigDecimal.ONE)
			.storage(StorageType.FRIDGE)
			.section(SectionType.CENTER)
			.sortOrder(0)
			.purchasedAt(LocalDate.parse(purchasedAt))
			.purchaseCycleDays(purchaseCycleDays)
			.build());
	}

	private ResultActions createCatalog(String body) throws Exception {
		return mockMvc.perform(post("/api/ingredient-catalogs")
			.header(HttpHeaders.AUTHORIZATION, bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private ResultActions updateCatalog(Long catalogId, String body) throws Exception {
		return mockMvc.perform(put("/api/ingredient-catalogs/{catalogId}", catalogId)
			.header(HttpHeaders.AUTHORIZATION, bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private String bearer() {
		return "Bearer " + token;
	}

}
