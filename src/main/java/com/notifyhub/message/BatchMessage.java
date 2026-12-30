package com.notifyhub.message;

import com.notifyhub.template.RenderedContent;

/**
 * 通過驗證、準備寫入的批次訊息。
 *
 * @param phone 已正規化的號碼
 */
record BatchMessage(String phone, RenderedContent rendered) {

	/** 避免號碼與內容經由日誌外洩。 */
	@Override
	public String toString() {
		return "BatchMessage[phone=" + PhoneNumber.mask(phone) + "]";
	}

}
