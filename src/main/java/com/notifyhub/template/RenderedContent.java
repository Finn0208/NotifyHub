package com.notifyhub.template;

/**
 * 渲染後可直接發送的內容。
 */
public record RenderedContent(String content, SmsEncoding encoding, int length, int segments) {
}
