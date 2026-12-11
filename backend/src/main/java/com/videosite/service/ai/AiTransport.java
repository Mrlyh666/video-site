package com.videosite.service.ai;

/**
 * 极薄的 HTTP 抽象：只做"POST 一段 JSON、带 Bearer、拿回 status + body"。
 * <p>
 * 抽出这一层是为了单测可以注入假实现，不必起真实网络；生产实现见 {@link JdkHttpTransport}。
 */
public interface AiTransport {

    Response postJson(String url, String bearerToken, String jsonBody);

    record Response(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }
}