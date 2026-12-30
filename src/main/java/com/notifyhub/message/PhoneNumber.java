package com.notifyhub.message;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 台灣手機號碼，一律存成 +8869xxxxxxxx。
 */
final class PhoneNumber {

	static final String FORMAT_MESSAGE = "號碼格式須為 09xxxxxxxx 或 +8869xxxxxxxx";

	private static final Pattern MOBILE = Pattern.compile("(?:0|\\+886)(9[0-9]{8})");

	private PhoneNumber() {
	}

	/** 格式不符時為空。 */
	static Optional<String> normalize(String input) {
		Matcher matcher = MOBILE.matcher(input);
		return matcher.matches() ? Optional.of("+886" + matcher.group(1)) : Optional.empty();
	}

	/** 日誌用，傳入值須已正規化。 */
	static String mask(String phone) {
		return phone.substring(0, 5) + "****" + phone.substring(phone.length() - 4);
	}

}
