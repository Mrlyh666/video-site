package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatClientTest {

    private static final String BASE_URL = "https://example.test/v1";
    private static final String API_KEY = "test-key";

    private ChatClient client(AiTransport transport) {
        return new ChatClient(transport, new ObjectMapper(), BASE_URL, API_KEY, "Qwen/Qwen2.5-7B-Instruct", 256);
    }

    @Test
    @DisplayName("未配置 base-url/api-key 时判定不可用，调用即抛 AiUnavailableException")
    void test_disabledWhenNotConfigured() {
        ChatClient c = new ChatClient((url, token, json) -> {
            throw new AssertionError("不应发起请求");
        }, new ObjectMapper(), "", "", "m", 256);

        assertTrue(!c.isEnabled());
        assertThrows(AiUnavailableException.class, () -> c.complete("system", "user"));
    }

    @Test
    @DisplayName("成功返回 assistant 内容（trim 过）")
    void test_returnsAssistantContent() {
        String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"  {\\\"tags\\\":[]}  \"}}]}";
        ChatClient c = client((url, token, json) -> new AiTransport.Response(200, body));

        assertEquals("{\"tags\":[]}", c.complete("你是助手", "标题：测试"));
    }

    @Test
    @DisplayName("请求体包含 model / messages / stream=false")
    void test_requestBodyContainsPrompt() {
        AtomicReference<String> captured = new AtomicReference<>();
        ChatClient c = client((url, token, json) -> {
            captured.set(json);
            return new AiTransport.Response(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
        });

        c.complete("系统提示", "用户输入");

        String body = captured.get();
        assertTrue(body.contains("\"model\":\"Qwen/Qwen2.5-7B-Instruct\""));
        assertTrue(body.contains("\"role\":\"system\""));
        assertTrue(body.contains("系统提示"));
        assertTrue(body.contains("\"role\":\"user\""));
        assertTrue(body.contains("用户输入"));
        assertTrue(body.contains("\"stream\":false"));
    }

    @Test
    @DisplayName("HTTP 非 2xx 抛 AiUnavailableException 并带状态码")
    void test_httpErrorThrows() {
        ChatClient c = client((url, token, json) -> new AiTransport.Response(429, "{\"message\":\"限流\"}"));

        AiUnavailableException e = assertThrows(AiUnavailableException.class, () -> c.complete("s", "u"));
        assertTrue(e.getMessage().contains("429"));
    }

    @Test
    @DisplayName("响应缺少 choices[0].message.content 抛 AiUnavailableException")
    void test_missingContentThrows() {
        ChatClient c = client((url, token, json) -> new AiTransport.Response(200, "{\"choices\":[]}"));

        assertThrows(AiUnavailableException.class, () -> c.complete("s", "u"));
    }

    @Test
    @DisplayName("推理模型 content=null 且 finish_reason=length 时，异常信息点明 max_tokens 过小")
    void test_reasoningOnlyContentPointsAtMaxTokens() {
        String body = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":null,"
                + "\"reasoning_content\":\"1.  **分析输入：**\"},\"finish_reason\":\"length\"}]}";
        ChatClient c = client((url, token, json) -> new AiTransport.Response(200, body));

        AiUnavailableException e = assertThrows(AiUnavailableException.class, () -> c.complete("s", "u"));
        assertTrue(e.getMessage().contains("max_tokens 过小"), "应提示 max_tokens 过小，实际：" + e.getMessage());
        assertTrue(e.getMessage().contains("finish_reason=length"));
    }

    @Test
    @DisplayName("响应内容为空串抛 AiUnavailableException")
    void test_emptyContentThrows() {
        ChatClient c = client((url, token, json) ->
                new AiTransport.Response(200, "{\"choices\":[{\"message\":{\"content\":\"   \"}}]}"));

        assertThrows(AiUnavailableException.class, () -> c.complete("s", "u"));
    }
}
