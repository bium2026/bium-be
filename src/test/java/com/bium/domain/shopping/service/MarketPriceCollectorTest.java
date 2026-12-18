package com.bium.domain.shopping.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.shopping.entity.MarketPrice;
import com.bium.global.kamis.KamisClient;
import com.bium.global.kamis.KamisPrice;

@SpringBootTest
@Transactional
class MarketPriceCollectorTest {

	@MockitoBean
	private KamisClient kamisClient;

	@Autowired
	private MarketPriceCollector marketPriceCollector;

	@Autowired
	private MarketPriceService marketPriceService;

	@Autowired
	private Clock clock;

	private LocalDate today;

	@BeforeEach
	void setUp() {
		today = LocalDate.now(clock);
		given(kamisClient.fetchRetailPrices(anyString(), any())).willReturn(List.of());
	}

	@Test
	void 시세가_비어_있으면_가격이_있는_날까지_거슬러_가서_저장한다() {
		// 오늘은 아직 가격이 안 올라와 줄만 오고, 어제 가격이 있다
		given(kamisClient.fetchRetailPrices("200", today))
			.willReturn(List.of(new KamisPrice("양파", "양파(1kg)", "상품", "1kg", null, null)));
		given(kamisClient.fetchRetailPrices("200", today.minusDays(1)))
			.willReturn(List.of(new KamisPrice("양파", "양파(1kg)", "상품", "1kg", 1946, 1893)));

		marketPriceCollector.collectLatestIfStale();

		MarketPrice onion = marketPriceService.findByItemNames(List.of("양파")).get("양파");
		assertThat(onion.getPrice()).isEqualTo(1946);
		assertThat(onion.getSurveyDate()).isEqualTo(today.minusDays(1));
		verify(kamisClient, never()).fetchRetailPrices(anyString(), eq(today.minusDays(2)));
	}

	@Test
	void KAMIS_호출이_실패하면_다른_날을_부르지_않는다() {
		marketPriceCollector.collectLatestIfStale();

		assertThat(marketPriceService.findLatestSurveyDate()).isNull();
		// 부류마다 한 번 더 불러 본다
		verify(kamisClient, times(12)).fetchRetailPrices(anyString(), eq(today));
		verify(kamisClient, never()).fetchRetailPrices(anyString(), eq(today.minusDays(1)));
	}

	@Test
	void 어제나_오늘_조사한_시세가_있으면_부르지_않는다() {
		marketPriceService.save(today.minusDays(1), List.of(new KamisPrice("양파", "양파", "상품", "1kg", 2000, null)));

		marketPriceCollector.collectLatestIfStale();

		verifyNoInteractions(kamisClient);
	}

	@Test
	void 시세가_그제_이전_것뿐이면_다시_받아_빠진_품목까지_채운다() {
		// 축산물만 받고 채소는 받지 못한 날의 시세가 남아 있다
		marketPriceService.save(today.minusDays(5), List.of(new KamisPrice("소", "설도", "1등급", "100g", 5197, null)));
		given(kamisClient.fetchRetailPrices("200", today))
			.willReturn(List.of(new KamisPrice("파", "대파(1kg)", "상품", "1kg", 3020, 3100)));
		given(kamisClient.fetchRetailPrices("500", today))
			.willReturn(List.of(new KamisPrice("소", "설도", "1등급", "100g", 5300, 5197)));

		marketPriceCollector.collectLatestIfStale();

		assertThat(marketPriceService.findByItemNames(List.of("대파")).get("대파").getPrice()).isEqualTo(3020);
		assertThat(marketPriceService.findByItemNames(List.of("소고기")).get("소고기").getPrice()).isEqualTo(5300);
		assertThat(marketPriceService.findLatestSurveyDate()).isEqualTo(today);
	}

	@Test
	void 한_부류를_받지_못하면_한_번_더_부른다() {
		given(kamisClient.fetchRetailPrices("200", today))
			.willReturn(List.of())
			.willReturn(List.of(new KamisPrice("파", "대파(1kg)", "상품", "1kg", 3020, 3100)));

		marketPriceCollector.collect();

		assertThat(marketPriceService.findByItemNames(List.of("대파")).get("대파").getPrice()).isEqualTo(3020);
		verify(kamisClient, times(2)).fetchRetailPrices("200", today);
	}

}
