package com.notifyhub.template;

import java.util.Map;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ErrorCode;

/**
 * 已確認可發送的模板，可重複渲染而不必再次查詢，讓同一批次使用同一版內容。
 */
public final class ActiveTemplate {

	private final TemplateContent content;

	ActiveTemplate(TemplateContent content) {
		this.content = content;
	}

	/** @throws ApiException 缺少變數（{@link ErrorCode#INVALID_RECIPIENTS}）或內容過長 */
	public RenderedContent render(Map<String, String> variables) {
		return TemplateService.render(content, variables, ErrorCode.INVALID_RECIPIENTS);
	}

}
