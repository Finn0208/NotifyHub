package com.notifyhub.message;

import java.util.UUID;

/**
 * 背景程序領取的訊息。claimToken 用來確認回寫時仍持有這次領取。
 *
 * @param attemptNo 嘗試編號，手動重試後持續遞增
 * @param attemptInRound 本輪第幾次嘗試，從 1 開始
 * @param lastInRound 本輪最後一次，失敗後不再自動重試
 */
public record ClaimedMessage(long id, long organizationId, String phone, String content, int segments, int attemptNo,
		int attemptInRound, boolean lastInRound, UUID claimToken) {

	static ClaimedMessage from(Message message) {
		return new ClaimedMessage(message.getId(), message.getOrganizationId(), message.getPhone(),
				message.getContent(), message.getSegments(), message.getAttemptCount(), message.getAttemptInRound(),
				message.isLastAttemptInRound(), message.getClaimToken());
	}

	public String maskedPhone() {
		return PhoneNumber.mask(phone);
	}

	/** 避免號碼與內容經由日誌外洩。 */
	@Override
	public String toString() {
		return "ClaimedMessage[id=" + id + ", phone=" + maskedPhone() + "]";
	}

}
