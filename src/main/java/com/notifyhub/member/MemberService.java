package com.notifyhub.member;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.BiConsumer;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.PageResponse;
import com.notifyhub.common.Role;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * ADMIN 管理同一企業的會員。交易中只更新 members，不可同時更新訊息或額度，理由見 docs/database.md 的「會員」。
 */
@Service
class MemberService {

	private final MemberRepository members;

	private final OrganizationRepository organizations;

	private final MemberCreator memberCreator;

	private final PasswordHasher passwordHasher;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	private final TransactionTemplate transaction;

	MemberService(MemberRepository members, OrganizationRepository organizations, MemberCreator memberCreator,
			PasswordHasher passwordHasher, CurrentUserProvider currentUserProvider, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.members = members;
		this.organizations = organizations;
		this.memberCreator = memberCreator;
		this.passwordHasher = passwordHasher;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	@Transactional(readOnly = true)
	PageResponse<MemberResponse> list(MemberStatus status, int page, int size) {
		Set<MemberStatus> statuses = status == null ? EnumSet.allOf(MemberStatus.class) : EnumSet.of(status);
		return PageResponse.of(members.findByOrganizationIdAndStatusIn(currentUserProvider.currentUser().organizationId(),
				statuses, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"))), MemberResponse::from);
	}

	@Transactional(readOnly = true)
	MemberResponse get(long id) {
		return MemberResponse.from(find(id, currentUserProvider.currentUser().organizationId()));
	}

	/** 不可加上 {@code @Transactional}，理由與 {@link RegistrationService#register} 相同。 */
	MemberResponse create(CreateMemberRequest request) {
		long organizationId = currentUserProvider.currentUser().organizationId();
		String passwordHash = passwordHasher.hash(request.password());
		Member member = new Member(organizationId, request.email(), request.name(), passwordHash, request.role(),
				clock.instant());
		return transaction.execute(status -> MemberResponse.from(memberCreator.create(member)));
	}

	MemberResponse update(long id, UpdateMemberRequest request) {
		return manage(id, (operator, target) -> {
			if (operator.memberId() == id && request.role() != target.getRole()) {
				throw new ApiException(ErrorCode.INVALID_STATE);
			}
			members.update(id, operator.organizationId(), request.name(), request.role(), clock.instant());
		});
	}

	MemberResponse disable(long id) {
		return manage(id, (operator, target) -> {
			requireOther(operator, id);
			requireUpdated(members.disable(id, operator.organizationId(), clock.instant()));
		});
	}

	MemberResponse enable(long id) {
		return manage(id, (operator, target) -> requireUpdated(
				members.enable(id, operator.organizationId(), clock.instant())));
	}

	void resetPassword(long id, ResetPasswordRequest request) {
		String passwordHash = passwordHasher.hash(request.newPassword());
		Instant now = clock.instant();
		manage(id, (operator, target) -> {
			requireOther(operator, id);
			members.resetPassword(id, operator.organizationId(), passwordHash, now);
		});
	}

	/**
	 * 先鎖定企業再重新讀取操作者，避免兩位 ADMIN 同時停用或降級對方。操作者不能停用或降級自己，
	 * 因此企業永遠至少有一位可用的 ADMIN。
	 * @return 更新後的會員
	 */
	private MemberResponse manage(long id, BiConsumer<CurrentUser, Member> change) {
		CurrentUser operator = currentUserProvider.currentUser();
		return transaction.execute(status -> {
			organizations.lock(operator.organizationId());
			// 不可使用取得鎖之前讀到的角色與狀態
			boolean stillAdmin = members.findByIdAndOrganizationId(operator.memberId(), operator.organizationId())
				.filter(member -> member.getStatus() == MemberStatus.ACTIVE && member.getRole() == Role.ADMIN)
				.isPresent();
			if (!stillAdmin) {
				throw new ApiException(ErrorCode.FORBIDDEN);
			}
			change.accept(operator, find(id, operator.organizationId()));
			return MemberResponse.from(find(id, operator.organizationId()));
		});
	}

	private Member find(long id, long organizationId) {
		return members.findByIdAndOrganizationId(id, organizationId)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static void requireOther(CurrentUser operator, long id) {
		if (operator.memberId() == id) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
	}

	private static void requireUpdated(int updated) {
		if (updated == 0) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
	}

}
