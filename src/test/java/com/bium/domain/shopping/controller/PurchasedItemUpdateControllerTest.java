package com.bium.domain.shopping.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.shopping.entity.PurchaseSource;
import com.bium.domain.shopping.entity.PurchasedItem;
import com.bium.domain.user.entity.User;

import jakarta.persistence.EntityManager;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PurchasedItemUpdateControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private EntityManager em;

	@Autowired
	private JwtProvider jwtProvider;

	@Autowired
	private Clock clock;

	private LocalDate today;
	private String ownerToken;
	private String memberToken;
	private PurchasedItem tofu;

	@BeforeEach
	void setUp() {
		today = LocalDate.now(clock);
		User owner = em.merge(new User("owner", "password", "주인"));
		User member = em.merge(new User("member", "password", "멤버"));
		Fridge fridge = em.merge(new Fridge("우리 냉장고"));
		em.persist(new FridgeMember(fridge, owner, MemberRole.OWNER));
		em.persist(new FridgeMember(fridge, member, MemberRole.MEMBER));
		ownerToken = jwtProvider.createAccessToken(owner.getId());
		memberToken = jwtProvider.createAccessToken(member.getId());
		tofu = PurchasedItem.builder()
			.fridge(fridge)
			.user(owner)
			.name("두부")
			.emoji("🧊")
			.storage(StorageType.FRIDGE)
			.purchasedAt(today)
			.expiresAt(today.plusDays(5))
			.source(PurchaseSource.MANUAL)
			.build();
		em.persist(tofu);
	}

	@Test
	void 담은_사람이_아니어도_냉장고_멤버면_유통기한을_고친다() throws Exception {
		LocalDate expiresAt = today.plusDays(12);

		update(tofu.getId(), memberToken, "\"" + expiresAt + "\"")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.success").value(true))
			.andExpect(jsonPath("$.data.id").value(tofu.getId()))
			.andExpect(jsonPath("$.data.name").value("두부"))
			.andExpect(jsonPath("$.data.emoji").value("🧊"))
			.andExpect(jsonPath("$.data.expiresAt").value(expiresAt.toString()));

		assertThat(reload().getExpiresAt()).isEqualTo(expiresAt);
	}

	@Test
	void 고친_유통기한으로_냉장고에_넣는다() throws Exception {
		LocalDate expiresAt = today.plusDays(20);
		update(tofu.getId(), ownerToken, "\"" + expiresAt + "\"")
			.andExpect(status().isOk());

		mockMvc.perform(post("/api/purchased-items/{purchasedItemId}/move", tofu.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"storage\": \"FRIDGE\", \"section\": \"CENTER\", \"index\": 0}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.data.expiresAt").value(expiresAt.toString()));
	}

	@Test
	void 오늘은_유통기한으로_받는다() throws Exception {
		update(tofu.getId(), ownerToken, "\"" + today + "\"")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.expiresAt").value(today.toString()));
	}

	@Test
	void 오늘_이전이거나_비어_있으면_400을_반환하고_고치지_않는다() throws Exception {
		update(tofu.getId(), ownerToken, "\"" + today.minusDays(1) + "\"")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.error.message").value("유통기한은 오늘부터 정할 수 있습니다."));
		update(tofu.getId(), ownerToken, "null")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("INVALID_INPUT"))
			.andExpect(jsonPath("$.error.message").value("유통기한을 입력해 주세요."));

		assertThat(reload().getExpiresAt()).isEqualTo(today.plusDays(5));
	}

	@Test
	void 남의_냉장고나_없는_장본_음식이나_냉장고로_옮긴_장본_음식은_404를_반환한다() throws Exception {
		User stranger = em.merge(new User("stranger", "password", "남"));
		String strangerToken = jwtProvider.createAccessToken(stranger.getId());
		String expiresAt = "\"" + today.plusDays(3) + "\"";

		update(tofu.getId(), strangerToken, expiresAt)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error.code").value("PURCHASED_ITEM_NOT_FOUND"));
		update(tofu.getId() + 1000, ownerToken, expiresAt)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error.code").value("PURCHASED_ITEM_NOT_FOUND"));

		mockMvc.perform(post("/api/purchased-items/{purchasedItemId}/move", tofu.getId())
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"storage\": \"FRIDGE\", \"section\": \"CENTER\", \"index\": 0}"))
			.andExpect(status().isCreated());
		update(tofu.getId(), ownerToken, expiresAt)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error.code").value("PURCHASED_ITEM_NOT_FOUND"));
	}

	@Test
	void 로그인하지_않으면_401을_반환한다() throws Exception {
		mockMvc.perform(patch("/api/purchased-items/{purchasedItemId}", tofu.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"expiresAt\": \"" + today + "\"}"))
			.andExpect(status().isUnauthorized());
	}

	private ResultActions update(Long purchasedItemId, String token, String expiresAt) throws Exception {
		return mockMvc.perform(patch("/api/purchased-items/{purchasedItemId}", purchasedItemId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"expiresAt\": " + expiresAt + "}"));
	}

	private PurchasedItem reload() {
		em.flush();
		em.clear();
		return em.find(PurchasedItem.class, tofu.getId());
	}

}
