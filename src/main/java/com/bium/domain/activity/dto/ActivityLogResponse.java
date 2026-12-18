package com.bium.domain.activity.dto;

import java.time.LocalDateTime;

import com.bium.domain.activity.entity.ActivityAction;
import com.bium.domain.activity.entity.ActivityLog;
import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.recipe.entity.CookingLog;

/**
 * 참여·나가기·내보내기처럼 재료와 상관없는 기록은 itemName이 null이다.
 * 요리로 재료를 줄이거나 되돌린 기록은 cookingLogId로 같은 요리를 묶을 수 있고, undone이면 이미 되돌린 요리다.
 * 요리와 상관없는 기록은 cookingLogId가 null이고 undone은 false다.
 * 멤버를 내보낸 기록(REMOVE)은 targetNickname에 내보내진 멤버의 닉네임이, 주인을 넘긴 기록(TRANSFER_OWNER)은 새 주인의 닉네임이
 * 들어가고, 나머지는 null이다.
 * 재료를 옮긴 기록(MOVE)은 from·to에 옮기기 전과 후의 보관 위치(storage)와 칸(section)이 들어간다.
 * 보관 위치는 같고 칸만 바뀐 기록도 있다. 다른 기록과 위치를 남기기 전에 쌓인 MOVE 기록은 네 값이 모두 null이다.
 */
public record ActivityLogResponse(Long id, String nickname, ActivityAction action, String itemName,
	Long cookingLogId, boolean undone, String targetNickname,
	StorageType fromStorage, SectionType fromSection, StorageType toStorage, SectionType toSection,
	LocalDateTime createdAt) {

	public static ActivityLogResponse from(ActivityLog log) {
		CookingLog cookingLog = log.getCookingLog();
		return new ActivityLogResponse(log.getId(), log.getUser().getNickname(), log.getAction(), log.getItemName(),
			cookingLog == null ? null : cookingLog.getId(), cookingLog != null && cookingLog.isUndone(),
			log.getTargetUser() == null ? null : log.getTargetUser().getNickname(),
			log.getFromStorage(), log.getFromSection(), log.getToStorage(), log.getToSection(), log.getCreatedAt());
	}

}
