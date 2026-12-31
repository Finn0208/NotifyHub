package com.notifyhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvWriterTests {

	@Test
	void startsWithUtf8ByteOrderMark() {
		assertThat(new CsvWriter().text("日期").toBytes()).startsWith(0xEF, 0xBB, 0xBF);
	}

	@ParameterizedTest
	@ValueSource(strings = { "=1+1", "+1", "-1", "@SUM(A1)", "\t=1", "＝1", "＋1", "－1", "＠1" })
	void textThatLooksLikeFormulaIsPrefixed(String text) {
		assertThat(content(new CsvWriter().text(text))).isEqualTo("'" + text);
	}

	@Test
	void prefixedTextIsStillQuoted() {
		assertThat(content(new CsvWriter().text("=HYPERLINK(\"http://x\",\"y\")")))
			.isEqualTo("\"'=HYPERLINK(\"\"http://x\"\",\"\"y\"\")\"");
		assertThat(content(new CsvWriter().text("\r=1"))).isEqualTo("\"'\r=1\"");
		assertThat(content(new CsvWriter().text("\n=1"))).isEqualTo("\"'\n=1\"");
	}

	@Test
	void quotesCommasQuotesAndLineBreaks() {
		assertThat(content(new CsvWriter().text("a,b").text("說\"好\"").text("一\n二").text("一\r\n二").text("a=b")))
			.isEqualTo("\"a,b\",\"說\"\"好\"\"\",\"一\n二\",\"一\r\n二\",a=b");
	}

	@Test
	void datesAndNumbersAreUnchanged() {
		assertThat(content(new CsvWriter().value(LocalDate.of(2026, 12, 1))
			.value(-5L)
			.value(new BigDecimal("0.0000"))
			.value(new BigDecimal("-0.5")))).isEqualTo("2026-12-01,-5,0.0000,-0.5");
	}

	@Test
	void textCannotBypassProtectionAsValue() {
		assertThatIllegalArgumentException().isThrownBy(() -> new CsvWriter().value("=1+1"));
	}

	@Test
	void emptyCellsKeepTheirPosition() {
		assertThat(content(new CsvWriter().value(null).text(null).text("").value(1).endRow().text("x").endRow()))
			.isEqualTo(",,,1\r\nx\r\n");
	}

	private static String content(CsvWriter csv) {
		return new String(csv.toBytes(), StandardCharsets.UTF_8).substring(1);
	}

}
