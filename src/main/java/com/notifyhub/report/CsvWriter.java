package com.notifyhub.report;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/**
 * 產生 Excel 可直接開啟的 CSV：UTF-8 with BOM，以 CRLF 換行。
 */
class CsvWriter {

	private static final char BOM = '\uFEFF';

	// 試算表會把這些字元開頭的內容當成公式，全形符號在部分語系也會
	private static final String FORMULA_PREFIXES = "=+-@\t\r\n＝＋－＠";

	private final StringBuilder csv = new StringBuilder().append(BOM);

	private boolean rowStarted;

	/** 文字欄位，防止公式注入。null 為空白。 */
	CsvWriter text(String value) {
		if (value == null || value.isEmpty()) {
			return append("");
		}
		return append(FORMULA_PREFIXES.indexOf(value.charAt(0)) >= 0 ? "'" + value : value);
	}

	/** 日期或數字，維持原樣讓試算表能計算。不可傳入文字，文字一律使用 {@link #text}。null 為空白。 */
	CsvWriter value(Object value) {
		return switch (value) {
			case null -> append("");
			case CharSequence text -> throw new IllegalArgumentException("Use text() for text cells");
			case BigDecimal number -> append(number.toPlainString());
			default -> append(value.toString());
		};
	}

	CsvWriter endRow() {
		csv.append("\r\n");
		rowStarted = false;
		return this;
	}

	byte[] toBytes() {
		return csv.toString().getBytes(StandardCharsets.UTF_8);
	}

	private CsvWriter append(String cell) {
		if (rowStarted) {
			csv.append(',');
		}
		rowStarted = true;
		if (cell.chars().anyMatch(c -> c == ',' || c == '"' || c == '\r' || c == '\n')) {
			csv.append('"').append(cell.replace("\"", "\"\"")).append('"');
		}
		else {
			csv.append(cell);
		}
		return this;
	}

}
