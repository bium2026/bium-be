package com.bium.global.claude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 Claude API를 부르지 않고, 내 컴퓨터에 띄운 가짜 서버로 SDK가 보내는 요청과 응답 처리를 확인한다.
 */
class ClaudeClientTest {

	private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder().build();
	private static final String PREFIX = "/api/monorouter/v1/anthropic";

	private final List<Request> requests = new ArrayList<>();
	private HttpServer server;
	private int responseStatus;
	private String responseBody;

	// 헤더 이름은 소문자로 바꿔 담는다
	private record Request(String method, String uri, Map<String, String> headers, JsonNode body) {
	}

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			byte[] body = exchange.getRequestBody().readAllBytes();
			requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
				headers(exchange.getRequestHeaders()), OBJECT_MAPPER.readTree(body)));
			byte[] response = responseBody.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(responseStatus, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	@Test
	void 생각_블록은_빼고_답_텍스트만_돌려주고_temperature_없이_effort를_보낸다() {
		respond(200, message("end_turn", "{\\\"recipes\\\":", "[]}"));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", false))) {
			assertThat(client.generateJson("프롬프트")).isEqualTo("{\"recipes\":[]}");
		}

		Request request = requests.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.uri()).isEqualTo("/v1/messages");
		assertThat(request.headers().get("x-api-key")).isEqualTo("test-key");
		// 게이트웨이가 키를 헷갈리지 않게 키는 한 헤더로만 보낸다
		assertThat(request.headers()).doesNotContainKey("authorization");
		assertThat(request.headers().get("anthropic-version")).isNotBlank();
		assertThat(request.headers().containsKey("anthropic-beta")).isFalse();
		JsonNode body = request.body();
		assertThat(body.path("model").asString()).isEqualTo("claude-test");
		assertThat(body.path("max_tokens").asLong()).isEqualTo(1000);
		assertThat(body.path("output_config").path("effort").asString()).isEqualTo("low");
		assertThat(body.path("system").asString()).contains("JSON");
		assertThat(body.has("temperature")).isFalse();
		assertThat(body.has("thinking")).isFalse();
		assertThat(body.has("fallbacks")).isFalse();
		assertThat(body.path("messages").path(0).path("role").asString()).isEqualTo("user");
		assertThat(body.path("messages").path(0).path("content").path(0).path("text").asString()).isEqualTo("프롬프트");
	}

	@Test
	void 거절_시_다시_시도를_켜면_베타_엔드포인트에_fallbacks를_보낸다() {
		respond(200, message("end_turn", "{}"));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", true))) {
			assertThat(client.generateJson("프롬프트")).isEqualTo("{}");
		}

		Request request = requests.get(0);
		assertThat(request.uri()).startsWith("/v1/messages");
		assertThat(request.headers().get("anthropic-beta")).contains("server-side-fallback-2026-07-01");
		assertThat(request.body().path("fallbacks").asString()).isEqualTo("default");
		assertThat(request.body().path("output_config").path("effort").asString()).isEqualTo("low");
	}

	@Test
	void 설정한_base_url로_요청을_보낸다() {
		respond(200, message("end_turn", "{}"));

		for (boolean refusalFallback : new boolean[] {false, true}) {
			try (ClaudeClient client = new ClaudeClient(properties("monorouter-key", PREFIX, refusalFallback))) {
				client.generateJson("프롬프트");
			}
		}

		assertThat(requests).hasSize(2);
		assertThat(requests).allSatisfy(request -> {
			assertThat(request.uri()).startsWith(PREFIX + "/v1/messages");
			assertThat(request.headers().get("x-api-key")).isEqualTo("monorouter-key");
		});
	}

	@Test
	void 사진은_base64_이미지_블록으로_지시보다_앞에_보낸다() {
		respond(200, message("end_turn", "{\\\"isReceipt\\\": false}"));
		byte[] image = {1, 2, 3, 4};

		for (boolean refusalFallback : new boolean[] {false, true}) {
			try (ClaudeClient client = new ClaudeClient(properties("test-key", "", refusalFallback))) {
				client.generateJson("영수증 프롬프트", image, "image/png");
			}
		}

		assertThat(requests).allSatisfy(request -> {
			JsonNode content = request.body().path("messages").path(0).path("content");
			assertThat(content.size()).isEqualTo(2);
			assertThat(content.path(0).path("type").asString()).isEqualTo("image");
			assertThat(content.path(0).path("source").path("type").asString()).isEqualTo("base64");
			assertThat(content.path(0).path("source").path("media_type").asString()).isEqualTo("image/png");
			assertThat(content.path(0).path("source").path("data").asString())
				.isEqualTo(Base64.getEncoder().encodeToString(image));
			assertThat(content.path(1).path("type").asString()).isEqualTo("text");
			assertThat(content.path(1).path("text").asString()).isEqualTo("영수증 프롬프트");
		});
	}

	@Test
	void Claude_API가_받지_않는_사진_형식은_보내지_않고_실패한다() {
		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", false))) {
			assertErrorCode(() -> client.generateJson("프롬프트", new byte[] {1}, "image/heic"), ErrorCode.AI_REQUEST_FAILED);
		}
		assertThat(requests).isEmpty();
	}

	@Test
	void 한도_초과_응답은_AI_한도_초과로_처리한다() {
		respond(429, error("rate_limit_error"));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", false))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_QUOTA_EXCEEDED);
		}
	}

	@Test
	void 서버_오류_응답은_AI_요청_실패로_처리한다() {
		respond(500, error("api_error"));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", true))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_REQUEST_FAILED);
		}
	}

	@Test
	void 연결할_수_없으면_AI_요청_실패로_처리한다() {
		server.stop(0);

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", false))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_REQUEST_FAILED);
		}
	}

	@Test
	void 다른_모델로_다시_시도해도_거절되면_AI_요청_실패로_처리한다() {
		respond(200, message("refusal"));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", true))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_REQUEST_FAILED);
		}
	}

	@Test
	void 최대_토큰에서_끊긴_응답은_AI_요청_실패로_처리한다() {
		respond(200, message("max_tokens", "{\\\"recipes\\\": [{\\\"name\\\""));

		try (ClaudeClient client = new ClaudeClient(properties("test-key", "", false))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_REQUEST_FAILED);
		}
	}

	@Test
	void API_키가_없으면_호출하지_않고_실패한다() {
		try (ClaudeClient client = new ClaudeClient(properties("", "", false))) {
			assertErrorCode(() -> client.generateJson("프롬프트"), ErrorCode.AI_REQUEST_FAILED);
		}
		assertThat(requests).isEmpty();
	}

	private static Map<String, String> headers(Headers headers) {
		Map<String, String> copied = new HashMap<>();
		headers.forEach((name, values) -> copied.put(name.toLowerCase(Locale.ROOT), String.join(",", values)));
		return copied;
	}

	private void respond(int status, String body) {
		responseStatus = status;
		responseBody = body;
	}

	// 생각(thinking) 블록 하나와 주어진 텍스트 블록들로 된 응답
	private static String message(String stopReason, String... texts) {
		StringBuilder content = new StringBuilder("{\"type\": \"thinking\", \"thinking\": \"\", \"signature\": \"sig\"}");
		for (String text : texts) {
			content.append(", {\"type\": \"text\", \"text\": \"").append(text).append("\"}");
		}
		return """
			{"id": "msg_test", "type": "message", "role": "assistant", "model": "claude-test",
			 "content": [%s], "stop_reason": "%s", "stop_sequence": null,
			 "usage": {"input_tokens": 10, "output_tokens": 5}}
			""".formatted(content, stopReason);
	}

	private static String error(String type) {
		return "{\"type\": \"error\", \"error\": {\"type\": \"" + type + "\", \"message\": \"테스트 오류\"}}";
	}

	private static void assertErrorCode(Runnable call, ErrorCode errorCode) {
		assertThatThrownBy(call::run)
			.isInstanceOf(BusinessException.class)
			.extracting("errorCode")
			.isEqualTo(errorCode);
	}

	private ClaudeProperties properties(String apiKey, String pathPrefix, boolean refusalFallback) {
		String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + pathPrefix;
		// 다시 시도하지 않게 해서 실패 응답을 한 번만 받는다
		return new ClaudeProperties(apiKey, "claude-test", "low", 1000, baseUrl,
			Duration.ofSeconds(2), Duration.ofSeconds(5), 0, refusalFallback);
	}

}
