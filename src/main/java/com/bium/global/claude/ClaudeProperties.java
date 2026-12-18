package com.bium.global.claude;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "claude")
public record ClaudeProperties(
	String apiKey,
	String model,
	String effort,
	long maxTokens,
	String baseUrl,
	Duration connectTimeout,
	Duration readTimeout,
	int maxRetries,
	// 거절 시 다른 모델로 다시 시도하는 베타 기능. 베타를 넘기지 못하는 게이트웨이를 쓰면 끈다
	boolean refusalFallback
) {
}
