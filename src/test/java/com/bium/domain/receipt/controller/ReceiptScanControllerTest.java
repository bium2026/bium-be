package com.bium.domain.receipt.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.receipt.service.ReceiptScanService;
import com.bium.domain.recipe.recommendation.RecommendationRateLimiter;
import com.bium.domain.user.entity.User;
import com.bium.global.claude.ClaudeClient;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import jakarta.persistence.EntityManager;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReceiptScanControllerTest {

	private static final byte[] JPEG_BYTES = {(byte)0xFF, (byte)0xD8, (byte)0xFF, (byte)0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
	private static final MockMultipartFile IMAGE = new MockMultipartFile("image", "photo.jpg", "image/jpeg", JPEG_BYTES);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private EntityManager em;

	@Autowired
	private JwtProvider jwtProvider;

	@MockitoBean
	private ClaudeClient claudeClient;

	@MockitoBean
	private RecommendationRateLimiter rateLimiter;

	private User me;
	private Fridge fridge;
	private String token;

	@BeforeEach
	void setUp() {
		me = em.merge(new User("me", "password", "강희"));
		fridge = em.merge(new Fridge("우리 냉장고"));
		em.persist(new FridgeMember(fridge, me, MemberRole.OWNER));
		token = jwtProvider.createAccessToken(me.getId());
	}

	@Test
	void 영수증_사진이면_읽은_재료_후보를_돌려준다() throws Exception {
		givenClaudeAnswers("""
			{"isReceipt": true, "items": [{"receiptText": "서울우유 1L", "name": "우유", "emoji": "🥛", "storage": "FRIDGE", "shelfLifeDays": 10}]}
			""");

		scan()
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items.length()").value(1))
			.andExpect(jsonPath("$.data.items[0].name").value("우유"));
	}

	@Test
	void 기본_재료와_이름이_같으면_도감_아이콘을_쓰고_다른_재료는_모델_아이콘을_쓴다() throws Exception {
		em.persist(IngredientCatalog.builder().name("두부").emoji("🧈").category(IngredientCategory.ETC)
			.defaultStorage(StorageType.FRIDGE).shelfLifeDays(5).build());
		em.persist(IngredientCatalog.builder().name("우유").emoji("🥛").category(IngredientCategory.ETC)
			.defaultStorage(StorageType.FRIDGE).shelfLifeDays(10).build());
		givenClaudeAnswers("""
			{"isReceipt": true, "items": [
			  {"receiptText": "풀무원 두부", "name": "두부", "emoji": "⬜", "storage": "FRIDGE", "shelfLifeDays": 5},
			  {"receiptText": "서울우유 1L", "name": "우유", "emoji": "🍼", "storage": "FRIDGE", "shelfLifeDays": 10},
			  {"receiptText": "곤약 300g", "name": "곤약", "emoji": "⬜", "storage": "FRIDGE", "shelfLifeDays": 30},
			  {"receiptText": "비비고 왕교자", "name": "왕교자 만두", "emoji": "🥟", "storage": "FREEZER", "shelfLifeDays": 90}
			]}
			""");

		scan()
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].emoji").value("🧈"))
			.andExpect(jsonPath("$.data.items[1].emoji").value("🥛"))
			.andExpect(jsonPath("$.data.items[2].emoji").value(nullValue()))
			.andExpect(jsonPath("$.data.items[3].emoji").value("🥟"));
	}

	@Test
	void 기본_재료에_내가_정한_이모지가_있으면_도감_아이콘_대신_내_이모지를_쓴다() throws Exception {
		IngredientCatalog tofu = IngredientCatalog.builder().name("두부").emoji("🧈").category(IngredientCategory.ETC)
			.defaultStorage(StorageType.FRIDGE).shelfLifeDays(5).build();
		em.persist(tofu);
		em.persist(new IngredientUserSetting(me, tofu, "🍥", null));
		givenClaudeAnswers("""
			{"isReceipt": true, "items": [
			  {"receiptText": "풀무원 두부", "name": "두부", "emoji": "⬜", "storage": "FRIDGE", "shelfLifeDays": 5}
			]}
			""");

		scan()
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.items[0].emoji").value("🍥"));
	}

	@Test
	void 영수증이_아닌_사진이면_재료를_돌려주지_않고_인식_실패로_알린다() throws Exception {
		givenClaudeAnswers("""
			{"isReceipt": false, "items": [{"receiptText": "사과", "name": "사과", "emoji": "🍎", "storage": "FRIDGE", "shelfLifeDays": 14}]}
			""");

		scan()
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.error.code").value("RECEIPT_NOT_RECOGNIZED"))
			.andExpect(jsonPath("$.error.message").value("영수증 인식에 실패했습니다. 영수증이 잘 보이게 다시 찍어 주세요."));
	}

	@Test
	void AI_사용_한도를_넘으면_영수증에도_맞는_문구로_503을_반환한다() throws Exception {
		given(claudeClient.generateJson(anyString(), any(byte[].class), anyString()))
			.willThrow(new BusinessException(ErrorCode.AI_QUOTA_EXCEEDED));

		scan()
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.error.code").value("AI_QUOTA_EXCEEDED"))
			.andExpect(jsonPath("$.error.message").value("AI 사용 한도를 넘었습니다. 잠시 후 다시 시도해 주세요."));
	}

	@Test
	void 형식을_사진으로_적어도_파일_내용이_사진이_아니면_Claude를_부르지_않고_400을_반환한다() throws Exception {
		MockMultipartFile notImage = new MockMultipartFile("image", "photo.jpg", "image/jpeg",
			"<html>not an image</html>".getBytes(StandardCharsets.UTF_8));
		// 형식과 내용이 모두 HEIC여도 Claude API가 받지 않아서 거절한다
		MockMultipartFile heic = new MockMultipartFile("image", "photo.heic", "image/heic", ftyp("heic", "mif1heic"));
		MockMultipartFile heicAsJpeg = new MockMultipartFile("image", "photo.jpg", "image/jpeg", ftyp("heic", "mif1heic"));

		for (MockMultipartFile file : new MockMultipartFile[] {notImage, heic, heicAsJpeg}) {
			scan(file)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("INVALID_RECEIPT_IMAGE"))
				.andExpect(jsonPath("$.error.message").value("JPG, PNG, WEBP 사진을 올려 주세요."));
		}
		verify(claudeClient, never()).generateJson(anyString(), any(byte[].class), anyString());
		verify(rateLimiter, never()).check(anyString());
	}

	@Test
	void 받는_세_형식의_사진은_파일_내용으로_알아낸_형식으로_보낸다() throws Exception {
		givenClaudeAnswers("""
			{"isReceipt": true, "items": [{"receiptText": "서울우유 1L", "name": "우유", "emoji": "🥛", "storage": "FRIDGE", "shelfLifeDays": 10}]}
			""");
		byte[] png = {(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 0x0D};
		byte[] webp = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);
		Map<String, MockMultipartFile> files = Map.of(
			"image/jpeg", IMAGE,
			"image/png", new MockMultipartFile("image", "photo.png", "image/png", png),
			"image/webp", new MockMultipartFile("image", "photo.webp", "image/webp", webp),
			// 형식을 잘못 적어도 Claude API에는 실제 형식으로 알려야 거절당하지 않는다
			"image/jpeg ", new MockMultipartFile("image", "photo.png", "image/png", JPEG_BYTES));

		for (Map.Entry<String, MockMultipartFile> file : files.entrySet()) {
			scan(file.getValue())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].name").value("우유"));
			verify(claudeClient).generateJson(anyString(), eq(file.getValue().getBytes()), eq(file.getKey().strip()));
			clearInvocations(claudeClient);
		}
	}

	@Test
	void Claude_API_한도보다_큰_PNG는_긴_변을_줄인_JPG로_보낸다() throws Exception {
		givenClaudeAnswers("{\"isReceipt\": true, \"items\": []}");
		// 잡음 사진은 거의 압축되지 않아 PNG가 한도(3.75MB)보다 크다
		byte[] largePng = noisePng(3000, 1000);
		assertThat(largePng.length).isGreaterThan(ReceiptScanService.MAX_CLAUDE_IMAGE_BYTES);

		scan(new MockMultipartFile("image", "photo.png", "image/png", largePng));

		ArgumentCaptor<byte[]> sent = ArgumentCaptor.forClass(byte[].class);
		verify(claudeClient).generateJson(anyString(), sent.capture(), eq("image/jpeg"));
		assertThat(sent.getValue().length).isLessThanOrEqualTo(ReceiptScanService.MAX_CLAUDE_IMAGE_BYTES);
		BufferedImage shrunk = ImageIO.read(new ByteArrayInputStream(sent.getValue()));
		assertThat(Math.max(shrunk.getWidth(), shrunk.getHeight())).isLessThanOrEqualTo(ReceiptScanService.MAX_CLAUDE_IMAGE_SIDE);
	}

	@Test
	void Claude_API_한도보다_큰_WEBP는_줄일_수_없어_413을_반환한다() throws Exception {
		byte[] largeWebp = new byte[ReceiptScanService.MAX_CLAUDE_IMAGE_BYTES + 1];
		byte[] header = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(header, 0, largeWebp, 0, header.length);

		scan(new MockMultipartFile("image", "photo.webp", "image/webp", largeWebp))
			.andExpect(status().isContentTooLarge())
			.andExpect(jsonPath("$.error.code").value("RECEIPT_IMAGE_TOO_LARGE"));
		verify(claudeClient, never()).generateJson(anyString(), any(byte[].class), anyString());
	}

	private static byte[] noisePng(int width, int height) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Random random = new Random(1);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				image.setRGB(x, y, random.nextInt(0x1000000));
			}
		}
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}

	// ISO 미디어 파일의 첫 상자(ftyp): 크기, "ftyp", 대표 브랜드, 버전, 호환 브랜드 순이다
	private static byte[] ftyp(String majorBrand, String compatibleBrands) {
		byte[] body = (majorBrand + "\0\0\0\0" + compatibleBrands).getBytes(StandardCharsets.US_ASCII);
		byte[] box = new byte[8 + body.length];
		box[3] = (byte)box.length;
		System.arraycopy("ftyp".getBytes(StandardCharsets.US_ASCII), 0, box, 4, 4);
		System.arraycopy(body, 0, box, 8, body.length);
		return box;
	}

	private void givenClaudeAnswers(String json) {
		given(claudeClient.generateJson(anyString(), any(byte[].class), anyString())).willReturn(json);
	}

	private ResultActions scan() throws Exception {
		return scan(IMAGE);
	}

	private ResultActions scan(MockMultipartFile image) throws Exception {
		return mockMvc.perform(multipart("/api/fridges/{fridgeId}/receipt-scans", fridge.getId())
			.file(image)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
	}

}
