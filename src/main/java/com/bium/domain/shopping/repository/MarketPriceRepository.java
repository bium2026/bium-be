package com.bium.domain.shopping.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.bium.domain.shopping.entity.MarketPrice;

public interface MarketPriceRepository extends JpaRepository<MarketPrice, Long> {

	List<MarketPrice> findAllByItemNameIn(Collection<String> itemNames);

	// 저장된 시세가 없으면 null이다
	@Query("select max(m.surveyDate) from MarketPrice m")
	LocalDate findLatestSurveyDate();

}
