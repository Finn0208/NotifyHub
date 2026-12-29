package com.notifyhub.template;

import static com.notifyhub.template.SmsEncoding.GSM7;
import static com.notifyhub.template.SmsEncoding.UCS2;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SmsSizeTests {

	private static final String EMOJI = "😀";

	@ParameterizedTest
	@CsvSource({ "1,1", "160,1", "161,2", "306,2", "307,3", "459,3", "460,4", "612,4", "613,5", "765,5", "766,6" })
	void gsm7Boundaries(int length, int segments) {
		assertThat(SmsSize.of("a".repeat(length))).isEqualTo(new SmsSize(GSM7, length, segments));
	}

	@ParameterizedTest
	@CsvSource({ "1,1", "70,1", "71,2", "134,2", "135,3", "201,3", "202,4", "268,4", "269,5", "335,5", "336,6" })
	void ucs2Boundaries(int length, int segments) {
		assertThat(SmsSize.of("中".repeat(length))).isEqualTo(new SmsSize(UCS2, length, segments));
	}

	@ParameterizedTest
	@ValueSource(strings = { "\f", "^", "{", "}", "\\", "[", "~", "]", "|", "€" })
	void gsm7ExtendedCharactersCountAsTwo(String character) {
		assertThat(SmsSize.of(character)).isEqualTo(new SmsSize(GSM7, 2, 1));
		assertThat(SmsSize.of(character.repeat(80))).isEqualTo(new SmsSize(GSM7, 160, 1));
		assertThat(SmsSize.of(character.repeat(80) + "a")).isEqualTo(new SmsSize(GSM7, 161, 2));
	}

	@Test
	void gsm7BasicCharactersCountAsOne() {
		String text = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./09:;<=>?¡AZÄÖÑÜ§¿azäöñüà";
		assertThat(SmsSize.of(text)).isEqualTo(new SmsSize(GSM7, text.length(), 1));
	}

	@ParameterizedTest
	@ValueSource(strings = { "`", "ç", "\t", "’", "，", "中" })
	void anyOtherCharacterSwitchesToUcs2(String character) {
		assertThat(SmsSize.of("a".repeat(69) + character)).isEqualTo(new SmsSize(UCS2, 70, 1));
		assertThat(SmsSize.of("a".repeat(70) + character)).isEqualTo(new SmsSize(UCS2, 71, 2));
	}

	@Test
	void extendedCharacterCountsAsOneInUcs2() {
		assertThat(SmsSize.of("中€")).isEqualTo(new SmsSize(UCS2, 2, 1));
	}

	@Test
	void emojiCountsAsTwo() {
		assertThat(SmsSize.of(EMOJI)).isEqualTo(new SmsSize(UCS2, 2, 1));
		assertThat(SmsSize.of(EMOJI.repeat(35))).isEqualTo(new SmsSize(UCS2, 70, 1));
		assertThat(SmsSize.of(EMOJI.repeat(35) + "a")).isEqualTo(new SmsSize(UCS2, 71, 2));
	}

	@Test
	void extendedCharacterIsNotSplitAcrossSegments() {
		// 總長 306 可剛好分成兩段，但 € 跨在第 153、154 位，整個移到下一段後需要三段
		assertThat(SmsSize.of("a".repeat(152) + "€" + "a".repeat(152))).isEqualTo(new SmsSize(GSM7, 306, 3));
		assertThat(SmsSize.of("a".repeat(151) + "€" + "a".repeat(153))).isEqualTo(new SmsSize(GSM7, 306, 2));
	}

	@Test
	void emojiIsNotSplitAcrossSegments() {
		assertThat(SmsSize.of("中".repeat(66) + EMOJI + "中".repeat(66))).isEqualTo(new SmsSize(UCS2, 134, 3));
		assertThat(SmsSize.of("中".repeat(65) + EMOJI + "中".repeat(67))).isEqualTo(new SmsSize(UCS2, 134, 2));
	}

}
