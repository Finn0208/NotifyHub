package com.notifyhub.member;

import java.time.Clock;
import java.util.List;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 會員自己的資料與密碼。
 */
@Service
class MeService {

	private final MemberRepository members;

	private final OrganizationRepository organizations;

	private final PasswordHasher passwordHasher;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	MeService(MemberRepository members, OrganizationRepository organizations, PasswordHasher passwordHasher,
			CurrentUserProvider currentUserProvider, Clock clock) {
		this.members = members;
		this.organizations = organizations;
		this.passwordHasher = passwordHasher;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	MeResponse get() {
		Member member = findSelf();
		return MeResponse.from(member, organizations.findById(member.getOrganizationId()).orElseThrow());
	}

	/** 不可加上 {@code @Transactional}：比對與計算雜湊都很慢，不可占用資料庫連線。 */
	void changePassword(ChangePasswordRequest request) {
		Member member = findSelf();
		if (!passwordHasher.matches(request.currentPassword(), member.getPasswordHash())) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					List.of(new ApiFieldError("currentPassword", "目前密碼錯誤")));
		}
		String passwordHash = passwordHasher.hash(request.newPassword());
		if (members.changePassword(member.getId(), member.getTokenVersion(), passwordHash, clock.instant()) == 0) {
			// 期間密碼已被重設或會員已停用，這次請求的 token 也已失效
			throw new ApiException(ErrorCode.UNAUTHENTICATED);
		}
	}

	private Member findSelf() {
		return members.findById(currentUserProvider.currentUser().memberId()).orElseThrow();
	}

}
