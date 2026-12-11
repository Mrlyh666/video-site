package com.videosite.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议的嵌入客户端（POST {baseUrl}/embeddings）。
 * <p>
 * 契约对齐 mewhelp 的 embedding.py：
 * <ul>
 *   <li>未配置 base-url / api-key → {@link AiUnavailableException}（上层降级）</li>
 *   <li>返回条数必须等于输入条数、向量维度必须等于配置维度，否则判失败</li>
 *   <li>返回前统一归一化成单位向量，之后余弦相似度可以直接用点积</li>
 * </ul>
 */
public class EmbeddingClient {

    /** 单次请求最多携带的文本条数，避免请求体过大。 */
    static final int BATCH_SIZE = 16;

    private final AiTransport transport;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int dim;

    public EmbeddingClient(AiTransport transport, ObjectMapper objectMapper,
                           String baseUrl, String apiKey, String model, int dim) {
        this.transport = transport;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.dim = dim;
    }

    /** 只有配置齐全才认为可用；调用方应先用它判断，再决定是否走 AI 分支。 */
    public boolean isEnabled() {
        return baseUrl != null && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank();
    }

    public String getModel() {
        return model;
    }

    public int getDim() {
        return dim;
    }

    public float[] embed(String text) {
        return embedAll(List.of(text)).get(0);
    }

    public List<float[]> embedAll(List<String> texts) {
        if (!isEnabled()) {
            throw new AiUnavailableException("AI 嵌入服务未配置（缺少 ai.embed.base-url / ai.embed.api-key）");
        }
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        List<float[]> result = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, texts.size());
            result.addAll(request(texts.subList(from, to)));
        }
        return result;
    }

    private List<float[]> request(List<String> batch) {
        String body;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("input", batch);
            payload.put("encoding_format", "float");
            body = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new AiUnavailableException("嵌入请求序列化失败：" + e.getMessage(), e);
        }

        AiTransport.Response response = transport.postJson(baseUrl + "/embeddings", apiKey, body);
        if (!response.ok()) {
            throw new AiUnavailableException("嵌入服务返回 HTTP " + response.status()
                    + "：" + abbreviate(response.body()));
        }

        JsonNode data;
        try {
            data = objectMapper.readTree(response.body()).path("data");
        } catch (Exception e) {
            throw new AiUnavailableException("嵌入响应解析失败：" + e.getMessage(), e);
        }
        if (!data.isArray() || data.size() != batch.size()) {
            throw new AiUnavailableException("嵌入服务返回条数不符：期望 " + batch.size()
                    + "，实际 " + data.size());
        }

        List<float[]> vectors = new ArrayList<>(data.size());
        for (JsonNode item : data) {
            JsonNode embedding = item.path("embedding");
            if (embedding.size() != dim) {
                throw new AiUnavailableException("嵌入维度不符：配置 " + dim + "，实际 " + embedding.size());
            }
            float[] vector = new float[dim];
            double squareSum = 0;
            for (int i = 0; i < dim; i++) {
                vector[i] = (float) embedding.get(i).asDouble();
                squareSum += vector[i] * vector[i];
            }
            if (squareSum <= 0) {
                throw new AiUnavailableException("嵌入向量全为 0，无法归一化");
            }
            double norm = Math.sqrt(squareSum);
            for (int i = 0; i < dim; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }
}