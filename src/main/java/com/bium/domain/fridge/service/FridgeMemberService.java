package com.bium.domain.fridge.service;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bium.domain.activity.entity.ActivityAction;
import com.bium.domain.activity.service.ActivityLogService;
import com.bium.domain.fridge.dto.FridgeMemberResponse;
import com.bium.domain.fridge.entity.FridgeInvite;
import com.bium.domain.fridge.entity.FridgeMember;
import com.bium.domain.fridge.entity.MemberRole;
import com.bium.domain.fridge.repository.FridgeInviteRepository;
import com.bium.domain.fridge.repository.FridgeMemberRepository;
import com.bium.domain.fridge.repository.FridgeRepository;
import com.bium.global.exception.BusinessException;
import com.bium.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 냉장고를 함께 쓰는 멤버를 보여 주고, 내보내거나 스스로 나가게 한다.
 * 소유자가 빠지면 초대와 내보내기를 할 사람이 없어지므로 소유자는 나가거나 내보내질 수 없다.
 * 소유자는 다른 멤버에게 소유자를 넘길 수 있고, 넘긴 뒤에는 일반 멤버가 되어 나갈 수도 있다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class FridgeMemberService {

	private final FridgeMemberRepository fridgeMemberRepository;
	private final FridgeRepository fridgeRepository;
	private final FridgeInviteRepository fridgeInviteRepository;
	private final FridgeAccessValidator fridgeAccessValidator;
	private final ActivityLogService activityLogService;

	// 소유자를 맨 앞에 두고 나머지는 참여한 순서로 보여 준다
	@Transactional(readOnly = true)
	public List<FridgeMemberResponse> getMembers(Long userId, Long fridgeId) {
		fridgeAccessValidator.validateMember(fridgeId, userId);
		return fridgeMemberRepository.findAllWithUserByFridgeId(fridgeId).stream()
			.sorted(Comparator.comparing(member -> member.getRole() != MemberRole.OWNER))
			.map(member -> FridgeMemberResponse.of(member, userId))
			.toList();
	}

	public void remove(Long userId, Long fridgeId, Long targetUserId) {
		fridgeAccessValidator.validateOwner(fridgeId, userId);
		if (userId.equals(targetUserId)) {
			throw new BusinessException(ErrorCode.OWNER_CANNOT_LEAVE);
		}
		FridgeMember target = findTarget(fridgeId, targetUserId);
		fridgeMemberRepository.delete(target);
		// 기록에는 내보낸 주인이 행동한 사람으로, 내보내진 사람이 대상으로 남는다.
		// 초대 코드 만들기처럼 냉장고 행을 먼저 잡고 초대 코드를 잠가야 둘이 동시에 와도 서로 막히지 않아서 기록을 먼저 넣는다
		activityLogService.recordRemoval(userId, fridgeId, targetUserId);
		// 내보낸 사람이 아직 쓸 수 있는 코드로 바로 다시 들어오지 못하게 지금 코드도 막는다
		fridgeInviteRepository.findAllActiveByFridgeIdForUpdate(fridgeId).forEach(FridgeInvite::deactivate);
	}

	// 넘긴 뒤의 멤버 목록을 준다. 소유자가 둘이 되지 않게 냉장고 행을 잠근 뒤 소유자인지 확인한다
	public List<FridgeMemberResponse> transferOwner(Long userId, Long fridgeId, Long targetUserId) {
		fridgeRepository.findByIdForUpdate(fridgeId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_NOT_FOUND));
		fridgeAccessValidator.validateOwner(fridgeId, userId);
		if (userId.equals(targetUserId)) {
			throw new BusinessException(ErrorCode.ALREADY_FRIDGE_OWNER);
		}
		FridgeMember target = findTarget(fridgeId, targetUserId);
		FridgeMember me = findMe(fridgeId, userId);
		me.changeRole(MemberRole.MEMBER);
		target.changeRole(MemberRole.OWNER);
		activityLogService.recordOwnerTransfer(userId, fridgeId, targetUserId);
		return getMembers(userId, fridgeId);
	}

	public void leave(Long userId, Long fridgeId) {
		FridgeMember me = findMe(fridgeId, userId);
		if (me.getRole() == MemberRole.OWNER) {
			throw new BusinessException(ErrorCode.OWNER_CANNOT_LEAVE);
		}
		fridgeMemberRepository.delete(me);
		activityLogService.recordMember(userId, fridgeId, ActivityAction.LEAVE);
	}

	private FridgeMember findTarget(Long fridgeId, Long targetUserId) {
		return fridgeMemberRepository.findByFridgeIdAndUserId(fridgeId, targetUserId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_MEMBER_NOT_FOUND));
	}

	// 멤버가 아니면 냉장고가 있는지도 알 수 없게 없는 냉장고와 같은 오류를 준다
	private FridgeMember findMe(Long fridgeId, Long userId) {
		return fridgeMemberRepository.findByFridgeIdAndUserId(fridgeId, userId)
			.orElseThrow(() -> new BusinessException(ErrorCode.FRIDGE_NOT_FOUND));
	}

}
