package com.videosite.service.ai;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HybridRankerTest {

    private final HybridRanker ranker = new HybridRanker();

    @Test
    @DisplayName("两路都命中的结果排在只命中一路的前面")
    void test_bothRoutesWin() {
        List<Long> dense = List.of(10L, 20L, 30L);
        List<Long> keyword = List.of(20L, 40L);

        List<Long> fused = ranker.fuse(dense, keyword, 10);

        assertEquals(20L, fused.get(0), "两路都命中的 20 应排第一");
        assertEquals(4, fused.size());
        assertTrue(fused.containsAll(List.of(10L, 30L, 40L)));
    }

    @Test
    @DisplayName("RRF 分数按 1/(k+rank) 累加，排序与手算一致")
    void test_rrfScore() {
        List<Long> dense = List.of(1L, 2L);
        List<Long> keyword = List.of(2L, 1L);

        List<Long> fused = ranker.fuse(dense, keyword, 2);

        // 1 和 2 各得 1/61 + 1/62，同分；按首次出现顺序 1 在前
        assertEquals(List.of(1L, 2L), fused);
    }

    @Test
    @DisplayName("空输入返回空列表，不抛异常")
    void test_emptyInputs() {
        assertTrue(ranker.fuse(List.of(), List.of(), 5).isEmpty());
        assertTrue(ranker.fuse(null, null, 5).isEmpty());
    }

    @Test
    @DisplayName("单路输入时保持原有顺序")
    void test_singleRoute() {
        List<Long> fused = ranker.fuse(List.of(7L, 8L, 9L), null, 2);

        assertEquals(List.of(7L, 8L), fused);
    }

    @Test
    @DisplayName("每路最多取 50 条参与融合")
    void test_perRouteLimit() {
        List<Long> many = new java.util.ArrayList<>();
        for (long i = 0; i < 60; i++) {
            many.add(i);
        }
        List<Long> fused = ranker.fuse(many, List.of(), 100);

        assertEquals(50, fused.size(), "超过 50 条的候选不参与融合");
        assertEquals(0L, fused.get(0));
    }
}