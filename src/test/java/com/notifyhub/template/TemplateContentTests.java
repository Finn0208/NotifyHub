package com.notifyhub.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TemplateContentTests {

	@ParameterizedTest
	@ValueSource(strings = { "沒有變數", "{{name}}", "{{a1_B}}{{b}}", "單一 { 或 } 是一般文字", "{{{name}}}" })
	void acceptsValidContent(String text) {
		assertThat(new TemplateContent(text).isValid()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{{ name }}", "{{1a}}", "{{_a}}", "{{a-b}}", "{{姓名}}", "{{}}", "{{name", "name}}",
			"{{name}", "{{a{{b}}" })
	void rejectsInvalidVariables(String text) {
		assertThat(new TemplateContent(text).isValid()).isFalse();
	}

	@Test
	void listsDistinctVariablesInOrder() {
		assertThat(new TemplateContent("{{b}} {{a}} {{b}} {{B}}").variables()).containsExactly("b", "a", "B");
	}

	@Test
	void missingOrBlankValuesAreReported() {
		Map<String, String> values = new HashMap<>(Map.of("a", "1", "b", " ", "unused", "x"));
		values.put("c", null);
		assertThat(new TemplateContent("{{a}}{{b}}{{c}}{{d}}").missingVariables(values)).containsExactly("b", "c", "d");
	}

	@Test
	void valuesAreInsertedLiterallyAndOnlyOnce() {
		assertThat(new TemplateContent("{{a}}-{{b}}-{{a}}").render(Map.of("a", "{{b}}", "b", "$1\\")))
			.isEqualTo("{{b}}-$1\\-{{b}}");
	}

}
