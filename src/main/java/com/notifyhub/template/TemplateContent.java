package com.notifyhub.template;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 含 {@code {{name}}} 變數的模板內容。
 */
record TemplateContent(String text) {

	private static final Pattern VARIABLE = Pattern.compile("\\{\\{([A-Za-z][A-Za-z0-9_]*)}}");

	/** 去除合法變數後若還有成對的大括號，代表變數格式有誤。 */
	boolean isValid() {
		String rest = VARIABLE.matcher(text).replaceAll("\0");
		return !rest.contains("{{") && !rest.contains("}}");
	}

	/** 依出現順序排列，不重複。 */
	List<String> variables() {
		LinkedHashSet<String> names = new LinkedHashSet<>();
		VARIABLE.matcher(text).results().forEach(match -> names.add(match.group(1)));
		return List.copyOf(names);
	}

	/** 空白值視為缺少，避免送出缺字或空白的簡訊。 */
	List<String> missingVariables(Map<String, String> values) {
		return variables().stream().filter(name -> {
			String value = values.get(name);
			return value == null || value.isBlank();
		}).toList();
	}

	/** 只替換一次，變數值中的 {@code {{x}}} 會原樣保留。呼叫前須確認沒有缺少變數。 */
	String render(Map<String, String> values) {
		return VARIABLE.matcher(text).replaceAll(match -> Matcher.quoteReplacement(values.get(match.group(1))));
	}

}
