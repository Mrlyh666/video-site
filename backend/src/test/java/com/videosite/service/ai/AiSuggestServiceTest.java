package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSuggestServiceTest {

    private static final String TAGS = "游戏,攻略,动画,音乐";

    private ChatClient chatReturning(String content) {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return new ChatClient((url, token, json) -> new AiTransport.Response(200,
                "{\"choices\":[{\"message\":{\"content\":\"" + escaped + "\"}}]}"),
                new ObjectMapper(), "https://example.test/v1", "k", "m", 256);
    }

    private AiSuggestService service(ChatClient chatClient) {
        return new AiSuggestService(chatClient, new ObjectMapper(), TAGS, 30);
    }

    @Test
    @DisplayName("parse：标签按白名单过滤、去重、最多 3 个")
    void test_parseFiltersTags() {
        AiSuggestService service = service(chatReturning("{}"));

        AiSuggestService.Suggestion s = service.parse(
                "{\"tags\":[\"游戏\",\"电商\",\"动画\",\"游戏\",\"音乐\",\"攻略\",\"生活\"],\"description\":\"通关实况\"}");

        assertEquals(List.of("游戏", "动画", "音乐"), s.tags());
        assertEquals("通关实况", s.description());
    }

    @Test
    @DisplayName("parse：容忍 markdown 代码块与前后多余文字")
    void test_parseToleratesFences() {
        AiSuggestService service = service(chatReturning("{}"));

        AiSuggestService.Suggestion s = service.parse(
                "好的，建议如下：\n```json\n{\"tags\":[\"攻略\"],\"description\":\"新手入门\"}\n```\n以上。");

        assertEquals(List.of("攻略"), s.tags());
        assertEquals("新手入门", s.description());
    }

    @Test
    @DisplayName("parse：简介超过 120 字截断")
    void test_parseTruncatesDescription() {
        AiSuggestService service = service(chatReturning("{}"));
        String longDesc = "长".repeat(200);

        AiSuggestService.Suggestion s = service.parse(
                "{\"tags\":[],\"description\":\"" + longDesc + "\"}");

        assertEquals(AiSuggestService.DESCRIPTION_MAX, s.description().length());
    }

    @Test
    @DisplayName("parse：没有 JSON 对象时抛 AiUnavailableException")
    void test_parseRejectsNonJson() {
        AiSuggestService service = service(chatReturning("{}"));

        assertThrows(AiUnavailableException.class, () -> service.parse("抱歉，我无法给出建议"));
    }

    @Test
    @DisplayName("suggest：同样输入命中缓存，只调用一次模型")
    void test_suggestUsesCache() {
        AtomicInteger calls = new AtomicInteger();
        ChatClient chat = new ChatClient((url, token, json) -> {
            calls.incrementAndGet();
            return new AiTransport.Response(200,
                    "{\"choices\":[{\"message\":{\"content\":\"{\\\"tags\\\":[\\\"游戏\\\"],\\\"description\\\":\\\"实况\\\"}\"}}]}");
        }, new ObjectMapper(), "https://example.test/v1", "k", "m", 256);
        AiSuggestService service = service(chat);

        AiSuggestService.Suggestion first = service.suggest("  某游戏实况  ", "");
        AiSuggestService.Suggestion second = service.suggest("某游戏实况", "");

        assertEquals(1, calls.get());
        assertEquals(List.of("游戏"), first.tags());
        assertEquals(first.description(), second.description());
    }

    @Test
    @DisplayName("suggest：AI 未配置抛 AiUnavailableException")
    void test_suggestDisabled() {
        ChatClient disabled = new ChatClient((url, token, json) -> {
            throw new AssertionError("不应发起请求");
        }, new ObjectMapper(), "", "", "m", 256);

        assertThrows(AiUnavailableException.class, () -> service(disabled).suggest("标题", ""));
    }

    @Test
    @DisplayName("suggest：未配置标签白名单时直接抛，不浪费一次模型调用")
    void test_suggestWithoutTagWhitelist() {
        AtomicInteger calls = new AtomicInteger();
        ChatClient chat = new ChatClient((url, token, json) -> {
            calls.incrementAndGet();
            return new AiTransport.Response(200, "{}");
        }, new ObjectMapper(), "https://example.test/v1", "k", "m", 256);
        AiSuggestService service = new AiSuggestService(chat, new ObjectMapper(), "", 30);

        assertThrows(AiUnavailableException.class, () -> service.suggest("标题", ""));
        assertEquals(0, calls.get());
    }

    @Test
    @DisplayName("suggest：模型返回空标签是合法结果（没有合适分类）")
    void test_suggestEmptyTagsIsValid() {
        AiSuggestService service = service(chatReturning("{\"tags\":[],\"description\":\"随手拍\"}"));

        AiSuggestService.Suggestion s = service.suggest("随手拍的天空", "");

        assertTrue(s.tags().isEmpty());
        assertEquals("随手拍", s.description());
    }
}