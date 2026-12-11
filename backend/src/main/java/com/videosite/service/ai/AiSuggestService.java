package com.videosite.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 上传页「AI 建议标签 / 建议简介」（第二十五章）。
 * <p>
 * 契约：<b>只产出建议、不落库</b>；标签限定在配置的白名单里（防止模型自造分类）。
 * AI 未配置 / 超时 / 返回格式非法时抛 {@link AiUnavailableException}，
 * 调用方（VideoController）降级为空建议，上传流程不受影响。
 */
@Service
public class AiSuggestService {

    /** 建议简介最长字数，与前端展示宽度匹配 */
    static final int DESCRIPTION_MAX = 120;
    /** 最多建议几个标签 */
    static final int TAGS_MAX = 3;

    private static final String SYSTEM_PROMPT = """
            你是视频网站的投稿助手。根据用户给的标题和简介，输出建议标签和建议简介。
            要求：
            1. 标签只能从给定标签集里选，最多 3 个，没有合适的就返回空数组；
            2. 建议简介不超过 80 字，客观描述视频内容，不要夸张、不要卖课；
            3. 只输出 JSON，不要输出解释或 markdown 代码块，格式：
            {"tags":["标签1","标签2"],"description":"建议简介"}
            """;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final List<String> allowedTags;
    private final Cache<String, Suggestion> cache;

    public AiSuggestService(ChatClient chatClient,
                            ObjectMapper objectMapper,
                            @Value("${ai.suggest.tags:}") String tagsCsv,
                            @Value("${ai.suggest.cache-minutes:30}") long cacheMinutes) {
        this.chatClient = chatClient;
        this.objectMapper = objectMapper;
        this.allowedTags = parseTags(tagsCsv);
        this.cache = Caffeine.newBuilder()
                .maximumSize(2000)
                .expireAfterWrite(Duration.ofMinutes(Math.max(1, cacheMinutes)))
                .build();
    }

    public record Suggestion(List<String> tags, String description) {
    }

    /**
     * @param title       视频标题（非空）
     * @param description 视频简介（可为空）
     */
    public Suggestion suggest(String title, String description) {
        if (allowedTags.isEmpty()) {
            throw new AiUnavailableException("未配置建议标签集（ai.suggest.tags）");
        }
        String safeTitle = safe(title);
        String safeDescription = safe(description);
        String cacheKey = safeTitle + '\u0000' + safeDescription;
        Suggestion cached = cache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }

        String userPrompt = "标题：" + safeTitle
                + "\n简介：" + (safeDescription.isEmpty() ? "（无）" : safeDescription)
                + "\n可选标签：" + String.join(" / ", allowedTags);
        String raw = chatClient.complete(SYSTEM_PROMPT, userPrompt);
        Suggestion suggestion = parse(raw);
        cache.put(cacheKey, suggestion);
        return suggestion;
    }

    /** 解析模型输出：容忍 ```json 代码块和 JSON 前后的多余文字，标签过滤白名单。 */
    Suggestion parse(String raw) {
        String json = extractJson(raw);
        try {
            JsonNode root = objectMapper.readTree(json);
            List<String> tags = new ArrayList<>();
            JsonNode tagsNode = root.path("tags");
            if (tagsNode.isArray()) {
                for (JsonNode node : tagsNode) {
                    String tag = node.asText("").trim();
                    if (allowedTags.contains(tag) && !tags.contains(tag) && tags.size() < TAGS_MAX) {
                        tags.add(tag);
                    }
                }
            }
            String description = root.path("description").asText("").trim();
            if (description.length() > DESCRIPTION_MAX) {
                description = description.substring(0, DESCRIPTION_MAX);
            }
            return new Suggestion(List.copyOf(tags), description);
        } catch (Exception e) {
            throw new AiUnavailableException("AI 建议返回格式无法解析：" + e.getMessage(), e);
        }
    }

    private static String extractJson(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new AiUnavailableException("AI 建议返回为空");
        }
        String text = raw.trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new AiUnavailableException("AI 建议返回中没有 JSON 对象：" + abbreviate(text));
        }
        return text.substring(start, end + 1);
    }

    private static List<String> parseTags(String tagsCsv) {
        if (tagsCsv == null || tagsCsv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tagsCsv.split(","))
                .map(String::trim)
                .filter(tag -> !tag.isEmpty())
                .distinct()
                .toList();
    }

    private static String safe(String text) {
        return text == null ? "" : text.trim();
    }

    private static String abbreviate(String text) {
        return text.length() > 100 ? text.substring(0, 100) + "..." : text;
    }
}