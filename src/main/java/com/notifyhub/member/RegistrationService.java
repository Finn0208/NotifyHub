package com.notifyhub.member;

import java.time.Clock;
import java.time.Instant;

import com.notifyhub.common.Role;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class RegistrationService {

	private final OrganizationRepository organizations;

	private final MemberCreator memberCreator;

	private final PasswordEncoder passwordEncoder;

	private final Clock clock;

	private final TransactionTemplate transaction;

	RegistrationService(OrganizationRepository organizations, MemberCreator memberCreator,
			PasswordEncoder passwordEncoder, Clock clock, PlatformTransactionManager transactionManager) {
		this.organizations = organizations;
		this.memberCreator = memberCreator;
		this.passwordEncoder = passwordEncoder;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/**
	 * 建立企業與第一位 ADMIN。不可加上 {@code @Transactional}：密碼雜湊很慢，要在交易開始前算好，避免占用連線。
	 * email 重複時整個交易復原，不會留下沒有會員的企業。
	 */
	MemberResponse register(RegisterRequest request) {
		String passwordHash = passwordEncoder.encode(request.password());
		Instant now = clock.instant();
		return transaction.execute(status -> {
			Organization organization = organizations.save(new Organization(request.organizationName(), now));
			return MemberResponse.from(memberCreator.create(new Member(organization.getId(), request.email(),
					request.name(), passwordHash, Role.ADMIN, now)));
		});
	}

}
