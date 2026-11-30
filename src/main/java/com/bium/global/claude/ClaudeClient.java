package com.bium.global.claude;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.Timeout;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaBase64ImageSource;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaImageBlockParam;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * Claude API(Anthropic 공식 Java SDK)에 프롬프트를 보내고 JSON 텍스트를 받는다.
 * base-url을 바꾸면 Anthropic에 바로 보내지 않고 같은 형식을 받는 게이트웨이(MonoRouter 등)를 거쳐 보낼 수 있다.
 */
@Slf4j
public class ClaudeClient implements AutoCloseable {

	// 부르는 쪽 파서가 JSON만 읽으므로 설명 문장이나 코드블록 없이 JSON 하나만 달라고 한다
	private static final String SYSTEM_PROMPT = "응답은 JSON 값 하나만 보내. 마크다운 코드블록, 설명 문장, 인사말을 붙이지 마.";

	// Claude API가 받는 사진 형식
	private static final Set<String> IMAGE_MEDIA_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
	private static final String END_TURN = "end_turn";
	private static final String REFUSAL = "refusal";

	private final ClaudeProperties properties;
	// 키가 없으면 null로 두고 서버는 그대로 켠다. AI 기능을 부를 때 실패로 알린다
	private final AnthropicClient client;

	public ClaudeClient(ClaudeProperties properties) {
		this.properties = properties;
		this.client = hasApiKey(properties) ? createClient(properties) : null;
	}

	/**
	 * 프롬프트를 보내고 받은 JSON 텍스트를 돌려준다.
	 */
	public String generateJson(String prompt) {
		return generateJson(prompt, null, null);
	}

	/**
	 * 사진과 프롬프트를 함께 보낸다. 사진을 먼저 두고 지시를 뒤에 둔다.
	 * mimeType은 JPG·PNG·WEBP·GIF 중 하나여야 한다.
	 */
	public String generateJson(String prompt, byte[] image, String mimeType) {
		if (image != null && !IMAGE_MEDIA_TYPES.contains(mimeType)) {
			log.error("Claude API가 받지 않는 사진 형식입니다. mimeType={}", mimeType);
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED);
		}
		if (client == null) {
			log.error("ANTHROPIC_API_KEY 환경변수가 설정되지 않았습니다.");
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED);
		}
		String imageData = image == null ? null : Base64.getEncoder().encodeToString(image);

		Reply reply;
		try {
			reply = properties.refusalFallback()
				? sendWithFallback(prompt, imageData, mimeType)
				: send(prompt, imageData, mimeType);
		} catch (RateLimitException exception) {
			log.warn("Claude API 사용 한도를 넘었습니다. status={}, requestId={}",
				exception.statusCode(), exception.requestId().orElse(null));
			throw new BusinessException(ErrorCode.AI_QUOTA_EXCEEDED, exception);
		} catch (AnthropicServiceException exception) {
			log.warn("Claude API 요청이 실패했습니다. status={}, type={}, requestId={}",
				exception.statusCode(), exception.errorType().orElse(null), exception.requestId().orElse(null),
				exception);
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED, exception);
		} catch (AnthropicException exception) {
			// 연결 실패, 시간 초과, 응답을 읽지 못한 경우
			log.warn("Claude API 호출 중 오류가 발생했습니다.", exception);
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED, exception);
		}
		return checkedText(reply);
	}

	// Opus 5.5는 생각(thinking)을 끌 수 없고 temperature를 받지 않아서 effort로만 생각하는 양을 정한다
	private Reply send(String prompt, String imageData, String mimeType) {
		List<ContentBlockParam> content = new ArrayList<>();
		if (imageData != null) {
			content.add(ContentBlockParam.ofImage(ImageBlockParam.builder()
				.source(Base64ImageSource.builder()
					.mediaType(Base64ImageSource.MediaType.of(mimeType))
					.data(imageData)
					.build())
				.build()));
		}
		content.add(ContentBlockParam.ofText(prompt));

		Message message = client.messages().create(MessageCreateParams.builder()
			.model(properties.model())
			.maxTokens(properties.maxTokens())
			.system(SYSTEM_PROMPT)
			.outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(properties.effort())).build())
			.addUserMessageOfContentBlockParams(content)
			.build());
		String text = message.content().stream()
			.flatMap(block -> block.text().stream())
			.map(TextBlock::text)
			.collect(Collectors.joining());
		return new Reply(message.stopReason().map(StopReason::asString).orElse(null),
			message.stopDetails().orElse(null), text);
	}

	// 안전 분류기가 거절하면 서버가 Anthropic이 권하는 다른 모델로 한 번 더 시도한다(베타 기능이라 베타 엔드포인트로 보낸다)
	private Reply sendWithFallback(String prompt, String imageData, String mimeType) {
		List<BetaContentBlockParam> content = new ArrayList<>();
		if (imageData != null) {
			content.add(BetaContentBlockParam.ofImage(BetaImageBlockParam.builder()
				.source(BetaBase64ImageSource.builder()
					.mediaType(BetaBase64ImageSource.MediaType.of(mimeType))
					.data(imageData)
					.build())
				.build()));
		}
		content.add(BetaContentBlockParam.ofText(prompt));

		BetaMessage message = client.beta().messages().create(
			com.anthropic.models.beta.messages.MessageCreateParams.builder()
				.model(properties.model())
				.maxTokens(properties.maxTokens())
				.system(SYSTEM_PROMPT)
				.outputConfig(BetaOutputConfig.builder()
					.effort(BetaOutputConfig.Effort.of(properties.effort()))
					.build())
				.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
				.fallbacksDefault()
				.addUserMessageOfContentBlockParams(content)
				.build());
		String text = message.content().stream()
			.flatMap(block -> block.text().stream())
			.map(BetaTextBlock::text)
			.collect(Collectors.joining());
		return new Reply(message.stopReason().map(BetaStopReason::asString).orElse(null),
			message.stopDetails().orElse(null), text);
	}

	private String checkedText(Reply reply) {
		if (REFUSAL.equals(reply.stopReason())) {
			// fallbacks를 켰다면 다른 모델로 다시 시도해도 거절된 경우다
			log.warn("Claude가 요청을 거절했습니다. stopDetails={}", reply.stopDetails());
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED);
		}
		if (!END_TURN.equals(reply.stopReason())) {
			// max_tokens로 끊긴 JSON은 파싱할 수 없으므로 실패로 본다
			log.warn("Claude 응답이 끝까지 오지 않았습니다. stopReason={}", reply.stopReason());
			throw new BusinessException(ErrorCode.AI_REQUEST_FAILED);
		}
		// 생각(thinking) 블록은 빼고 답 텍스트만 이었다
		return reply.text().trim();
	}

	// 일반 엔드포인트와 베타 엔드포인트의 응답 타입이 달라서 확인에 필요한 값만 모은다
	private record Reply(String stopReason, Object stopDetails, String text) {
	}

	@Override
	public void close() {
		if (client != null) {
			client.close();
		}
	}

	private static boolean hasApiKey(ClaudeProperties properties) {
		return properties.apiKey() != null && !properties.apiKey().isBlank();
	}

	private static AnthropicClient createClient(ClaudeProperties properties) {
		// SDK 3.x는 apiKey()로 준 키를 Authorization: Bearer로 보낸다. Claude API는 두 헤더를 다 받지만
		// MonoRouter 같은 게이트웨이는 X-Api-Key를 읽으므로 키를 X-Api-Key에 직접 담는다(SDK 마이그레이션 문서의 게이트웨이용 방법)
		return AnthropicOkHttpClient.builder()
			.putHeader("X-Api-Key", properties.apiKey())
			.baseUrl(properties.baseUrl())
			.timeout(Timeout.builder()
				.connect(properties.connectTimeout())
				.read(properties.readTimeout())
				.request(properties.readTimeout())
				.build())
			.maxRetries(properties.maxRetries())
			.build();
	}

}
