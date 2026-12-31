package com.notifyhub.member;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * 註冊與 ADMIN 建立會員共用的寫入。email 重複由資料庫的唯一限制判斷，同時建立時也只有一方成功。
 */
@Component
class MemberCreator {

	private final MemberRepository members;

	MemberCreator(MemberRepository members) {
		this.members = members;
	}

	/**
	 * 立即寫入，須在交易中呼叫。
	 * @throws ApiException email 已被使用（{@link ErrorCode#DUPLICATE_EMAIL}），整個交易會復原
	 */
	Member create(Member member) {
		try {
			return members.saveAndFlush(member);
		}
		catch (DataIntegrityViolationException ex) {
			String message = ex.getMostSpecificCause().getMessage();
			if (message != null && message.contains("uq_members_email")) {
				throw new ApiException(ErrorCode.DUPLICATE_EMAIL);
			}
			throw ex;
		}
	}

}
