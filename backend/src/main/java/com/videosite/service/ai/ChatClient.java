package com.videosite.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话补全客户端（POST {baseUrl}/chat/completions，OpenAI 兼容协议，硅基流 / DeepSeek 都适用）。
 * <p>
 * 契约：返回 assistant 的纯文本内容；未配置（缺 base-url / api-key）或调用失败抛
 * {@link AiUnavailableException}，调用方必须降级（不给建议/不显示提示），不能阻塞主流程。
 */
public class ChatClient {

    private final AiTransport transport;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int maxTokens;

    public ChatClient(AiTransport transport, ObjectMapper objectMapper,
                      String baseUrl, String apiKey, String model, int maxTokens) {
        this.transport = transport;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.maxTokens = maxTokens;
    }

    public boolean isEnabled() {
        return baseUrl != null && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank();
    }

    /**
     * @param systemPrompt 系统提示词（限定角色与输出格式）
     * @param userPrompt   用户输入
     * @return assistant 的文本内容（已 trim，非空）
     */
    public String complete(String systemPrompt, String userPrompt) {
        if (!isEnabled()) {
            throw new AiUnavailableException("AI 对话服务未配置（缺少 ai.chat.base-url / ai.chat.api-key）");
        }

        String body;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt)
            ));
            payload.put("temperature", 0.2);
            payload.put("max_tokens", maxTokens <= 0 ? 512 : maxTokens);
            payload.put("stream", false);
            body = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new AiUnavailableException("对话请求序列化失败：" + e.getMessage(), e);
        }

        AiTransport.Response response = transport.postJson(baseUrl + "/chat/completions", apiKey, body);
        if (!response.ok()) {
            throw new AiUnavailableException("对话服务返回 HTTP " + response.status()
                    + "：" + abbreviate(response.body()));
        }

        try {
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode choice = root.path("choices").path(0);
            JsonNode content = choice.path("message").path("content");
            if (content.isMissingNode() || content.isNull()) {
                // 推理模型（reasoning_content）在 max_tokens 过小时会 finish_reason=length 且 content=null，
                // 这时把 finish_reason 与响应片段带上，否则调用方只看到"缺少 content"无从排查。
                String finish = choice.path("finish_reason").asText("");
                String hint = "length".equals(finish)
                        ? "（finish_reason=length：max_tokens 过小，推理模型可能只输出了 reasoning_content）"
                        : "";
                throw new AiUnavailableException("对话响应缺少 choices[0].message.content" + hint
                        + "：" + abbreviate(response.body()));
            }
            String text = content.asText("").trim();
            if (text.isEmpty()) {
                throw new AiUnavailableException("对话响应内容为空");
            }
            return text;
        } catch (AiUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new AiUnavailableException("对话响应解析失败：" + e.getMessage(), e);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}
