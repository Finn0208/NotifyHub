package com.notifyhub.report;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * @param templateName 模板目前的名稱
 */
record TemplateStats(long templateId, String templateName, @JsonUnwrapped MessageStats stats) {
}
