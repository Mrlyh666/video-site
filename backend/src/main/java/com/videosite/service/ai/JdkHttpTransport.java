package com.videosite.service.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 基于 JDK 自带 HttpClient 的实现：零额外依赖，带连接超时与读取超时。
 * <p>
 * 任何网络层失败都统一包成 {@link AiUnavailableException}，让上层只处理一种异常。
 */
public class JdkHttpTransport implements AiTransport {

    private final HttpClient client;
    private final Duration readTimeout;

    public JdkHttpTransport(Duration connectTimeout, Duration readTimeout) {
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        this.readTimeout = readTimeout;
    }

    @Override
    public Response postJson(String url, String bearerToken, String jsonBody) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(readTimeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Authorization", "Bearer " + bearerToken)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Response(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiUnavailableException("AI 请求被中断", e);
        } catch (Exception e) {
            throw new AiUnavailableException("AI 请求失败：" + e.getMessage(), e);
        }
    }
}