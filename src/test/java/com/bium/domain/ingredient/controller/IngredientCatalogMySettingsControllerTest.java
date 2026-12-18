package com.bium.domain.ingredient.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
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
import com.bium.domain.ingredient.entity.IngredientCatalog;
import com.bium.domain.ingredient.entity.IngredientCategory;
import com.bium.domain.ingredient.entity.IngredientUserSetting;
import com.bium.domain.ingredient.entity.IngredientUserSettingId;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.user.entity.User;

import jakarta.persistence.EntityManager;

/**
 * 기본 재료의 이모지·기본 유통기한을 사용자마다 따로 정하고, 정한 사용자에게만 도감·냉장고 넣기·장본 음식 담기에 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IngredientCatalogMySettingsControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private EntityManager em;

	@Autowired
	private JwtProvider jwtProvider;

	@Autowired
	private Clock clock;

	private User user;
	private User other;
	private String token;
	private String otherToken;
	private Fridge fridge;
	private IngredientCatalog onion;

	@BeforeEach
	void setUp() {
		user = em.merge(new User("settings-user", "password", "사용자"));
		other = em.merge(new User("settings-other", "password", "남"));
		token = jwtProvider.createAccessToken(user.getId());
		otherToken = jwtProvider.createAccessToken(other.getId());
		fridge = em.merge(new Fridge("우리 냉장고"));
		em.persist(new FridgeMember(fridge, user, MemberRole.OWNER));
		onion = catalog(null, "양파");
	}

	@Test
	void 이모지와_기본_유통기한을_정하면_내_값이_적용되고_customized가_true다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.id").value(onion.getId()))
			.andExpect(jsonPath("$.data.name").value("양파"))
			.andExpect(jsonPath("$.data.emoji").value("🧄"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(30))
			.andExpect(jsonPath("$.data.basic").value(true))
			.andExpect(jsonPath("$.data.customized").value(true));
	}

	@Test
	void 목록은_정한_사용자에게만_내_값을_보여_주고_다른_사용자에게는_기본_값을_보여_준다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());

		mockMvc.perform(get("/api/ingredient-catalogs").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(jsonPath("$.data.ingredients[0].emoji").value("🧄"))
			.andExpect(jsonPath("$.data.ingredients[0].shelfLifeDays").value(30))
			.andExpect(jsonPath("$.data.ingredients[0].customized").value(true));
		mockMvc.perform(get("/api/ingredient-catalogs").header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
			.andExpect(jsonPath("$.data.ingredients[0].emoji").value("🥬"))
			.andExpect(jsonPath("$.data.ingredients[0].shelfLifeDays").value(7))
			.andExpect(jsonPath("$.data.ingredients[0].customized").value(false));
	}

	@Test
	void 즐겨찾기_응답에도_내_값이_적용된다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());

		mockMvc.perform(post("/api/ingredient-catalogs/{catalogId}/favorite", onion.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(jsonPath("$.data.emoji").value("🧄"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(30))
			.andExpect(jsonPath("$.data.customized").value(true));
	}

	@Test
	void 이모지만_정하면_기본_유통기한은_기본_재료_값을_쓴다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": null}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.emoji").value("🧄"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(7))
			.andExpect(jsonPath("$.data.customized").value(true));
	}

	@Test
	void 기본_유통기한만_정하면_이모지는_기본_재료_값을_쓴다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": " ", "shelfLifeDays": 20}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.emoji").value("🥬"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(20))
			.andExpect(jsonPath("$.data.customized").value(true));
	}

	@Test
	void 두_값을_모두_비우면_내_설정을_지우고_기본_값으로_돌아간다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());
		em.flush();
		assertThat(em.find(IngredientUserSetting.class, new IngredientUserSettingId(user.getId(), onion.getId())))
			.isNotNull();

		changeMySettings(onion.getId(), token, """
			{"emoji": null, "shelfLifeDays": null}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.emoji").value("🥬"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(7))
			.andExpect(jsonPath("$.data.customized").value(false));

		em.flush();
		em.clear();
		assertThat(em.find(IngredientUserSetting.class, new IngredientUserSettingId(user.getId(), onion.getId())))
			.isNull();
	}

	@Test
	void 다시_정하면_값을_통째로_바꾼다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());

		changeMySettings(onion.getId(), token, """
			{"emoji": null, "shelfLifeDays": 45}
			""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.emoji").value("🥬"))
			.andExpect(jsonPath("$.data.shelfLifeDays").value(45));
	}

	@Test
	void 내가_추가한_재료는_400을_주고_customized는_false다() throws Exception {
		IngredientCatalog kimchi = catalog(user, "엄마표 김치");

		changeMySettings(kimchi.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("CATALOG_NOT_BASIC"))
			.andExpect(jsonPath("$.error.message").value("내가 추가한 재료는 재료 수정으로 고쳐 주세요."));

		mockMvc.perform(get("/api/ingredient-catalogs").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(jsonPath("$.data.ingredients[0].name").value("엄마표 김치"))
			.andExpect(jsonPath("$.data.ingredients[0].customized").value(false));
	}

	@Test
	void 남의_재료와_없는_재료는_404를_준다() throws Exception {
		IngredientCatalog othersCatalog = catalog(other, "남의 재료");
		String body = """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""";

		changeMySettings(othersCatalog.getId(), token, body)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error.code").value("CATALOG_NOT_FOUND"));
		changeMySettings(Long.MAX_VALUE, token, body)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error.code").value("CATALOG_NOT_FOUND"));
	}

	@Test
	void 이모지가_한_개가_아니거나_기본_유통기한이_범위를_벗어나면_400을_준다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "양파", "shelfLifeDays": 30}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.error.message").value("아이콘은 이모지 한 개로 넣어 주세요."));
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄🧄", "shelfLifeDays": 30}
			""")
			.andExpect(status().isBadRequest());
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 0}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.message").value("기본 유통기한은 1~365일 사이로 입력해 주세요."));
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 366}
			""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.message").value("기본 유통기한은 1~365일 사이로 입력해 주세요."));
	}

	@Test
	void 로그인하지_않으면_401을_반환한다() throws Exception {
		mockMvc.perform(put("/api/ingredient-catalogs/{catalogId}/my-settings", onion.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"emoji\": \"🧄\", \"shelfLifeDays\": 30}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void 냉장고에_넣으면_유통기한은_내_기본_유통기한으로_계산하고_다른_사용자는_기본_값으로_계산한다() throws Exception {
		em.persist(new FridgeMember(fridge, other, MemberRole.MEMBER));
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());
		LocalDate today = LocalDate.now(clock);

		addToFridge(token)
			.andExpect(status().isCreated())
			// 아이콘은 요청에서 보낸 값 그대로다
			.andExpect(jsonPath("$.data.emoji").value("🧅"))
			.andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(30).toString()));
		addToFridge(otherToken)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(7).toString()));
	}

	@Test
	void 장본_음식에_담으면_내_이모지와_내_기본_유통기한을_쓴다() throws Exception {
		changeMySettings(onion.getId(), token, """
			{"emoji": "🧄", "shelfLifeDays": 30}
			""").andExpect(status().isOk());

		mockMvc.perform(post("/api/fridges/{fridgeId}/purchased-items", fridge.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"catalogId\": " + onion.getId() + "}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.emoji").value("🧄"))
			.andExpect(jsonPath("$.data.expiresAt").value(LocalDate.now(clock).plusDays(30).toString()));
	}

	@Test
	void 정한_값이_없으면_장본_음식은_기본_재료_값을_쓴다() throws Exception {
		mockMvc.perform(post("/api/fridges/{fridgeId}/purchased-items", fridge.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"catalogId\": " + onion.getId() + "}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.emoji").value("🥬"))
			.andExpect(jsonPath("$.data.expiresAt").value(LocalDate.now(clock).plusDays(7).toString()));
	}

	@Test
	void 내_재료의_응답에는_정한_값이_없어_customized가_false다() throws Exception {
		mockMvc.perform(post("/api/ingredient-catalogs").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
					{"name": "엄마표 김치", "emoji": "🥬", "category": "ETC", "shelfLifeDays": 30}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.customized").value(false))
			.andExpect(jsonPath("$.data.imageUrl").value(nullValue()));
	}

	private ResultActions addToFridge(String accessToken) throws Exception {
		return mockMvc.perform(post("/api/fridges/{fridgeId}/items", fridge.getId())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
				{"catalogId": %d, "name": "양파", "emoji": "🧅", "storage": "ROOM"}
				""".formatted(onion.getId())));
	}

	private ResultActions changeMySettings(Long catalogId, String accessToken, String body) throws Exception {
		return mockMvc.perform(put("/api/ingredient-catalogs/{catalogId}/my-settings", catalogId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private IngredientCatalog catalog(User owner, String name) {
		IngredientCatalog catalog = IngredientCatalog.builder()
			.owner(owner)
			.name(name)
			.emoji("🥬")
			.category(IngredientCategory.ETC)
			.defaultStorage(StorageType.FRIDGE)
			.shelfLifeDays(7)
			.build();
		em.persist(catalog);
		return catalog;
	}

}
