package com.notifyhub.template;

import java.util.Map;

record PreviewRequest(Map<String, String> variables) {

	PreviewRequest {
		variables = variables == null ? Map.of() : variables;
	}

}
