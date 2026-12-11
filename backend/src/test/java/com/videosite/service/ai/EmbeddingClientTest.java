package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbeddingClientTest {

    private static final String BASE_URL = "https://example.test/v1";
    private static final String API_KEY = "test-key";

    private EmbeddingClient client(AiTransport transport) {
        return new EmbeddingClient(transport, new ObjectMapper(), BASE_URL, API_KEY, "text-embedding-v4", 3);
    }

    private static String body(float[][] vectors) {
        StringBuilder sb = new StringBuilder("{\"data\":[");
        for (int i = 0; i < vectors.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"embedding\":[");
            for (int j = 0; j < vectors[i].length; j++) {
                if (j > 0) {
                    sb.append(',');
                }
                sb.append(vectors[i][j]);
            }
            sb.append("]}");
        }
        return sb.append("]}").toString();
    }

    @Test
    @DisplayName("未配置 base-url/api-key 时判定不可用，调用即抛 AiUnavailableException")
    void test_disabledWhenNotConfigured() {
        EmbeddingClient c = new EmbeddingClient((url, token, json) -> {
            throw new AssertionError("不应发起请求");
        }, new ObjectMapper(), "", "", "m", 3);

        assertTrue(!c.isEnabled());
        assertThrows(AiUnavailableException.class, () -> c.embed("测试"));
    }

    @Test
    @DisplayName("成功返回：维度正确、向量归一化为单位长度")
    void test_embedReturnsUnitVector() {
        EmbeddingClient c = client((url, token, json) -> new AiTransport.Response(200, body(new float[][]{{3, 4, 0}})));

        float[] v = c.embed("Java 集合");

        assertEquals(3, v.length);
        double norm = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        assertEquals(1.0, norm, 1e-6);
        assertEquals(0.6f, v[0], 1e-6);
        assertEquals(0.8f, v[1], 1e-6);
    }

    @Test
    @DisplayName("HTTP 非 2xx 抛 AiUnavailableException 并带状态码")
    void test_httpErrorThrows() {
        EmbeddingClient c = client((url, token, json) -> new AiTransport.Response(402, "{\"message\":\"需要付款\"}"));

        AiUnavailableException e = assertThrows(AiUnavailableException.class, () -> c.embed("x"));
        assertTrue(e.getMessage().contains("402"));
    }

    @Test
    @DisplayName("返回条数与输入不符 → 判定失败")
    void test_countMismatchThrows() {
        EmbeddingClient c = client((url, token, json) -> new AiTransport.Response(200, body(new float[][]{{1, 0, 0}})));

        assertThrows(AiUnavailableException.class, () -> c.embedAll(List.of("a", "b")));
    }

    @Test
    @DisplayName("维度与配置不符 → 判定失败")
    void test_dimMismatchThrows() {
        EmbeddingClient c = client((url, token, json) -> new AiTransport.Response(200, body(new float[][]{{1, 0, 0, 0}})));

        assertThrows(AiUnavailableException.class, () -> c.embed("x"));
    }

    @Test
    @DisplayName("超过 16 条时自动分批调用")
    void test_batchesOverLimit() {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            texts.add("text-" + i);
        }
        List<Integer> batchSizes = new ArrayList<>();
        EmbeddingClient c = client((url, token, json) -> {
            int count;
            try {
                count = new ObjectMapper().readTree(json).get("input").size();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            batchSizes.add(count);
            float[][] vecs = new float[count][3];
            for (int i = 0; i < count; i++) {
                vecs[i] = new float[]{1, 0, 0};
            }
            return new AiTransport.Response(200, body(vecs));
        });

        List<float[]> vectors = c.embedAll(texts);

        assertEquals(20, vectors.size());
        assertEquals(List.of(16, 4), batchSizes);
    }
}