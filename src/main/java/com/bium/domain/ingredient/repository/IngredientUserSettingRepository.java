package com.bium.domain.ingredient.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.bium.domain.ingredient.entity.IngredientUserSetting;
import com.bium.domain.ingredient.entity.IngredientUserSettingId;

public interface IngredientUserSettingRepository
	extends JpaRepository<IngredientUserSetting, IngredientUserSettingId> {

	// 도감 목록·영수증 인식처럼 기본 재료를 모두 다룰 때 재료마다 쿼리가 나가지 않게 내 설정을 한 번에 읽는다
	@Query("select s from IngredientUserSetting s where s.id.userId = :userId")
	List<IngredientUserSetting> findAllByUserId(Long userId);

}
