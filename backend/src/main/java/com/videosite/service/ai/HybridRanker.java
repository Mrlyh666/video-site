package com.videosite.service.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RRF（Reciprocal Rank Fusion）融合：把多路召回结果合并成一个有序列表。
 * <p>
 * 参数对齐 mewhelp 的 retriever.py：每路取 Top-50 参与融合，k=60。
 * 记分公式 score(d) = Σ 1 / (k + rank_i(d))，rank 从 1 开始；
 * 同一 id 在多路出现时分数相加，最终按分数降序；分数相同按首次出现顺序，保证结果稳定可测。
 */
public class HybridRanker {

    /** RRF 平滑常数，mewhelp 默认 60。 */
    static final int RRF_K = 60;

    /** 每路参与融合的候选上限，mewhelp 的 _HYBRID_TOP_N=50。 */
    static final int PER_ROUTE_LIMIT = 50;

    public List<Long> fuse(List<Long> denseRanked, List<Long> keywordRanked, int topK) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        accumulate(scores, denseRanked);
        accumulate(scores, keywordRanked);

        List<Map.Entry<Long, Double>> entries = new ArrayList<>(scores.entrySet());
        entries.sort((a, b) -> {
            int byScore = Double.compare(b.getValue(), a.getValue());
            return byScore != 0 ? byScore : 0;
        });

        int limit = topK > 0 ? Math.min(topK, entries.size()) : entries.size();
        List<Long> fused = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            fused.add(entries.get(i).getKey());
        }
        return fused;
    }

    private void accumulate(Map<Long, Double> scores, List<Long> ranked) {
        if (ranked == null) {
            return;
        }
        int limit = Math.min(ranked.size(), PER_ROUTE_LIMIT);
        for (int rank = 1; rank <= limit; rank++) {
            Long id = ranked.get(rank - 1);
            if (id == null) {
                continue;
            }
            scores.merge(id, 1.0 / (RRF_K + rank), Double::sum);
        }
    }
}