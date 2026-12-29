package com.notifyhub.template;

import java.util.function.IntUnaryOperator;

/**
 * 簡訊的編碼、字數與計費則數。計算規則集中在這裡，見 docs/requirements.md 3.4。
 *
 * @param length 計費字數：GSM-7 延伸字元占 2，UCS-2 以 UTF-16 code unit 計算
 */
record SmsSize(SmsEncoding encoding, int length, int segments) {

	static final int MAX_SEGMENTS = 5;

	// GSM 03.38 基本字元表，不含 ESC
	private static final String GSM_BASIC = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ"
			+ " !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§"
			+ "¿abcdefghijklmnopqrstuvwxyzäöñüà";

	private static final String GSM_EXTENDED = "\f^{}\\[~]|€";

	static SmsSize of(String text) {
		boolean gsm = text.codePoints().allMatch(c -> GSM_BASIC.indexOf(c) >= 0 || GSM_EXTENDED.indexOf(c) >= 0);
		return gsm ? measure(text, SmsEncoding.GSM7, c -> GSM_EXTENDED.indexOf(c) >= 0 ? 2 : 1)
				: measure(text, SmsEncoding.UCS2, Character::charCount);
	}

	private static SmsSize measure(String text, SmsEncoding encoding, IntUnaryOperator width) {
		int length = 0;
		int segments = 1;
		int used = 0;
		for (int c : text.codePoints().toArray()) {
			int units = width.applyAsInt(c);
			length += units;
			// 占 2 的字元不可切開，放不下就整個移到下一段
			if (used + units > encoding.segmentLimit()) {
				segments++;
				used = 0;
			}
			used += units;
		}
		return new SmsSize(encoding, length, length <= encoding.singleLimit() ? 1 : segments);
	}

}
