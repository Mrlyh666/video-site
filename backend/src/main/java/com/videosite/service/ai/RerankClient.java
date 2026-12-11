package com.videosite.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 重排客户端（POST {baseUrl}/rerank，硅基流 / BAAI bge-reranker 协议）。
 * <p>
 * 契约：返回按相关性降序的 {@link Scored} 列表，index 指回传入的 documents 下标；
 * 未配置或调用失败抛 {@link AiUnavailableException}，调用方应保留 RRF 原始顺序。
 */
public class RerankClient {

    private final AiTransport transport;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;

    public RerankClient(AiTransport transport, ObjectMapper objectMapper,
                        String baseUrl, String apiKey, String model) {
        this.transport = transport;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
    }

    public boolean isEnabled() {
        return baseUrl != null && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank();
    }

    public record Scored(int index, double score) {
    }

    /**
     * @param documents 待重排的文本，调用方要保证顺序与候选列表一致
     * @param topN      最多返回多少条；小于等于 0 时返回全部
     */
    public List<Scored> rerank(String query, List<String> documents, int topN) {
        if (!isEnabled()) {
            throw new AiUnavailableException("AI 重排服务未配置（缺少 ai.rerank.base-url / ai.rerank.api-key）");
        }
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        String body;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("query", query);
            payload.put("documents", documents);
            payload.put("top_n", topN > 0 ? Math.min(topN, documents.size()) : documents.size());
            body = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new AiUnavailableException("重排请求序列化失败：" + e.getMessage(), e);
        }

        AiTransport.Response response = transport.postJson(baseUrl + "/rerank", apiKey, body);
        if (!response.ok()) {
            throw new AiUnavailableException("重排服务返回 HTTP " + response.status()
                    + "：" + abbreviate(response.body()));
        }

        List<Scored> scored = new ArrayList<>();
        try {
            JsonNode results = objectMapper.readTree(response.body()).path("results");
            if (!results.isArray()) {
                throw new AiUnavailableException("重排响应缺少 results 数组");
            }
            for (JsonNode item : results) {
                int index = item.path("index").asInt(-1);
                if (index < 0 || index >= documents.size()) {
                    continue;
                }
                JsonNode scoreNode = item.has("relevance_score") ? item.get("relevance_score") : item.path("score");
                scored.add(new Scored(index, scoreNode.asDouble(0)));
            }
        } catch (AiUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new AiUnavailableException("重排响应解析失败：" + e.getMessage(), e);
        }

        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        if (topN > 0 && scored.size() > topN) {
            return new ArrayList<>(scored.subList(0, topN));
        }
        return scored;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}