package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.entity.Video;
import com.videosite.entity.VideoEmbedding;
import com.videosite.mapper.VideoEmbeddingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 视频向量的存取与语义检索（第二十四章 P0）。
 * <p>
 * 数据量在千条以内时，"全表载入 + Java 点积"比维护向量库简单得多，也够快；
 * 若将来数据量上来，把这个类换成 Milvus 实现即可，业务代码不用动。
 */
@Service
public class VideoEmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(VideoEmbeddingService.class);

    private final VideoEmbeddingMapper embeddingMapper;
    private final AiSettingsService settings;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public VideoEmbeddingService(VideoEmbeddingMapper embeddingMapper, AiSettingsService settings) {
        this.embeddingMapper = embeddingMapper;
        this.settings = settings;
    }

    public boolean isEnabled() {
        return settings.embeddingClient().isEnabled();
    }

    /**
     * 为一批视频生成并写入向量；单条失败不影响其它条。
     *
     * @return 成功写入的条数
     */
    public int indexAll(List<Video> videos) {
        if (!isEnabled() || videos == null || videos.isEmpty()) {
            return 0;
        }
        List<String> texts = new ArrayList<>(videos.size());
        for (Video video : videos) {
            texts.add(buildText(video));
        }
        List<float[]> vectors;
        try {
            vectors = settings.embeddingClient().embedAll(texts);
        } catch (Exception e) {
            log.warn("批量向量化失败，本轮跳过：{}", e.getMessage());
            return 0;
        }
        int saved = 0;
        for (int i = 0; i < videos.size(); i++) {
            try {
                save(videos.get(i).getId(), vectors.get(i));
                saved++;
            } catch (Exception e) {
                log.warn("写入视频向量失败 videoId={}: {}", videos.get(i).getId(), e.getMessage());
            }
        }
        return saved;
    }

    public void indexVideo(Video video) {
        if (video == null || video.getId() == null || !isEnabled()) {
            return;
        }
        save(video.getId(), settings.embeddingClient().embed(buildText(video)));
    }

    public void delete(long videoId) {
        embeddingMapper.deleteById(videoId);
    }

    /**
     * 语义检索：把查询词向量化后与全量视频向量做点积，返回最相似的 topK 个视频 ID。
     */
    public List<Long> search(String query, int topK) {
        if (!isEnabled()) {
            return List.of();
        }
        return searchVector(settings.embeddingClient().embed(query), topK);
    }

    public List<Long> searchVector(float[] queryVector, int topK) {
        List<VideoEmbedding> rows = embeddingMapper.selectList(null);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        int limit = topK > 0 ? topK : rows.size();
        List<ScoredVideo> scored = new ArrayList<>(rows.size());
        for (VideoEmbedding row : rows) {
            if (row.getVideoId() == null) {
                continue;
            }
            float[] vector = parseVector(row.getVec());
            if (vector == null || vector.length != queryVector.length) {
                continue;
            }
            scored.add(new ScoredVideo(row.getVideoId(), dot(queryVector, vector)));
        }
        scored.sort(Comparator.comparingDouble(ScoredVideo::score).reversed());
        List<Long> result = new ArrayList<>(Math.min(limit, scored.size()));
        for (int i = 0; i < scored.size() && i < limit; i++) {
            result.add(scored.get(i).videoId());
        }
        return result;
    }

    /** 视频被检索的文本：标题 + 简介（简介为空时只留标题）。 */
    String buildText(Video video) {
        String title = video.getTitle() == null ? "" : video.getTitle().trim();
        String description = video.getDescription() == null ? "" : video.getDescription().trim();
        return description.isEmpty() ? title : title + " " + description;
    }

    private void save(long videoId, float[] vector) {
        String json;
        try {
            json = objectMapper.writeValueAsString(vector);
        } catch (Exception e) {
            throw new AiUnavailableException("向量序列化失败：" + e.getMessage(), e);
        }
        VideoEmbedding entity = new VideoEmbedding();
        entity.setVideoId(videoId);
        entity.setModel(settings.embeddingClient().getModel());
        entity.setDim(vector.length);
        entity.setVec(json);
        if (embeddingMapper.selectById(videoId) == null) {
            embeddingMapper.insert(entity);
        } else {
            embeddingMapper.updateById(entity);
        }
    }

    /** 两单位向量的余弦相似度（向量已归一化，点积即余弦）。 */
    static double dot(float[] a, float[] b) {
        int len = Math.min(a.length, b.length);
        double sum = 0;
        for (int i = 0; i < len; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private float[] parseVector(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, float[].class);
        } catch (Exception e) {
            log.warn("解析视频向量失败：{}", e.getMessage());
            return null;
        }
    }

    private static final class ScoredVideo {
        private final Long videoId;
        private final double score;

        private ScoredVideo(Long videoId, double score) {
            this.videoId = videoId;
            this.score = score;
        }

        Long videoId() {
            return videoId;
        }

        double score() {
            return score;
        }
    }
}
