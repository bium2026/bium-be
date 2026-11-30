package com.bium.global.claude;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ClaudeProperties.class)
public class ClaudeConfig {

	// SDK 클라이언트는 연결 풀을 가지고 여러 스레드에서 같이 써도 되므로 하나만 만든다.
	// 서버가 꺼질 때 Spring이 close()를 불러 연결 풀을 닫는다
	@Bean
	public ClaudeClient claudeClient(ClaudeProperties properties) {
		return new ClaudeClient(properties);
	}

}
