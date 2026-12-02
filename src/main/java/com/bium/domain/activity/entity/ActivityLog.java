package com.bium.domain.activity.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.bium.domain.fridge.entity.Fridge;
import com.bium.domain.ingredient.entity.FridgeItem;
import com.bium.domain.ingredient.entity.SectionType;
import com.bium.domain.ingredient.entity.StorageType;
import com.bium.domain.recipe.entity.CookingLog;
import com.bium.domain.user.entity.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "activity_logs", indexes = @Index(columnList = "fridge_id, created_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ActivityLog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "fridge_id", nullable = false)
	private Fridge fridge;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "fridge_item_id")
	private FridgeItem fridgeItem;

	// 요리로 재료를 줄이거나 되돌린 기록이면 어느 요리인지 남긴다. 활동 기록에서 그 요리를 되돌릴 때 쓴다
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "cooking_log_id")
	private CookingLog cookingLog;

	// 멤버를 내보낸 기록이면 내보내진 사람을, 주인을 넘긴 기록이면 새 주인을 남긴다. 기록의 user는 그 일을 한 주인이다
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "target_user_id")
	private User targetUser;

	// 재료가 삭제된 뒤에도 기록에 이름이 보이도록 저장해 둔다
	@Column(length = 50)
	private String itemName;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 20)
	private ActivityAction action;

	@Column(columnDefinition = "json")
	private String detail;

	// 재료를 옮긴 기록(MOVE)이면 옮기기 전과 후의 보관 위치·칸을 남긴다. 다른 기록과 이 칸을 만들기 전에 남은 기록은 null이다
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 20)
	private StorageType fromStorage;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 20)
	private SectionType fromSection;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 20)
	private StorageType toStorage;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 20)
	private SectionType toSection;

	@CreationTimestamp
	private LocalDateTime createdAt;

	@Builder
	public ActivityLog(Fridge fridge, User user, FridgeItem fridgeItem, CookingLog cookingLog, String itemName,
		ActivityAction action, String detail, User targetUser, StorageType fromStorage, SectionType fromSection,
		StorageType toStorage, SectionType toSection) {
		this.fridge = fridge;
		this.user = user;
		this.fridgeItem = fridgeItem;
		this.cookingLog = cookingLog;
		this.itemName = itemName;
		this.action = action;
		this.detail = detail;
		this.targetUser = targetUser;
		this.fromStorage = fromStorage;
		this.fromSection = fromSection;
		this.toStorage = toStorage;
		this.toSection = toSection;
	}

}
