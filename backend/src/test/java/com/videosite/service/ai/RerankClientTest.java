package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RerankClientTest {

    private RerankClient client(AiTransport transport) {
        return new RerankClient(transport, new ObjectMapper(),
                "https://api.siliconflow.cn/v1", "test-key", "BAAI/bge-reranker-v2-m3");
    }

    @Test
    @DisplayName("按 relevance_score 降序返回，并截取 topN")
    void test_rerankSortsAndLimits() {
        String body = "{\"results\":["
                + "{\"index\":2,\"relevance_score\":0.1},"
                + "{\"index\":0,\"relevance_score\":0.9},"
                + "{\"index\":1,\"relevance_score\":0.5}]}";
        RerankClient c = client((url, token, json) -> new AiTransport.Response(200, body));

        List<RerankClient.Scored> result = c.rerank("查询", List.of("a", "b", "c"), 2);

        assertEquals(2, result.size());
        assertEquals(0, result.get(0).index());
        assertEquals(0.9, result.get(0).score(), 1e-9);
        assertEquals(1, result.get(1).index());
    }

    @Test
    @DisplayName("兼容 score 字段（部分协议用 score 而非 relevance_score）")
    void test_rerankAcceptsScoreField() {
        String body = "{\"results\":[{\"index\":0,\"score\":0.77}]}";
        RerankClient c = client((url, token, json) -> new AiTransport.Response(200, body));

        List<RerankClient.Scored> result = c.rerank("q", List.of("a"), 1);

        assertEquals(0.77, result.get(0).score(), 1e-9);
    }

    @Test
    @DisplayName("未配置时抛 AiUnavailableException，调用方保留 RRF 结果")
    void test_disabledThrows() {
        RerankClient c = new RerankClient((url, token, json) -> {
            throw new AssertionError("不应发起请求");
        }, new ObjectMapper(), "", "", "m");

        assertTrue(!c.isEnabled());
        assertThrows(AiUnavailableException.class, () -> c.rerank("q", List.of("a"), 1));
    }

    @Test
    @DisplayName("HTTP 非 2xx 抛 AiUnavailableException")
    void test_httpErrorThrows() {
        RerankClient c = client((url, token, json) -> new AiTransport.Response(500, "boom"));

        assertThrows(AiUnavailableException.class, () -> c.rerank("q", List.of("a"), 1));
    }
}