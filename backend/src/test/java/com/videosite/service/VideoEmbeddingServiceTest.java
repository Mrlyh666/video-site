package com.videosite.service;

import com.videosite.entity.Video;
import com.videosite.entity.VideoEmbedding;
import com.videosite.mapper.VideoEmbeddingMapper;
import com.videosite.service.ai.AiSettingsService;
import com.videosite.service.ai.EmbeddingClient;
import com.videosite.service.ai.VideoEmbeddingService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VideoEmbeddingServiceTest {

    @Mock
    private VideoEmbeddingMapper videoEmbeddingMapper;

    @Mock
    private EmbeddingClient embeddingClient;

    @Mock
    private AiSettingsService settings;

    private VideoEmbeddingService service;

    @BeforeAll
    static void warmUpTableInfo() {
        // 预热 MyBatis-Plus 的元数据，避免 Lambda 查询在测试里找不到缓存
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
            new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
            VideoEmbedding.class);
    }

    private VideoEmbedding row(Long videoId, String vec) {
        VideoEmbedding row = new VideoEmbedding();
        row.setVideoId(videoId);
        row.setVec(vec);
        return row;
    }

    private VideoEmbeddingService newService() {
        return new VideoEmbeddingService(videoEmbeddingMapper, settings);
    }

    @BeforeEach
    void stubSettings() {
        when(settings.embeddingClient()).thenReturn(embeddingClient);
    }

    @Test
    @DisplayName("未启用时 search 直接返回空，不查库")
    void test_searchDisabled() {
        when(embeddingClient.isEnabled()).thenReturn(false);

        List<Long> result = newService().search("Java 集合", 10);

        assertTrue(result.isEmpty());
        verify(videoEmbeddingMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("按余弦相似度降序返回，最多 limit 条")
    void test_searchOrderedBySimilarity() {
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.embed("查询")).thenReturn(new float[]{1, 0});
        when(videoEmbeddingMapper.selectList(any())).thenReturn(List.of(
                row(30L, "[0.0,1.0]"),
                row(10L, "[1.0,0.0]"),
                row(20L, "[0.6,0.8]")));

        List<Long> result = newService().search("查询", 2);

        assertEquals(List.of(10L, 20L), result, "10 相似度 1.0、20 相似度 0.6、30 相似度 0 只取前 2");
    }

    @Test
    @DisplayName("向量 JSON 解析失败的行走跳过，不影响其它结果")
    void test_searchSkipsBrokenVectors() {
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.embed("q")).thenReturn(new float[]{1, 0});
        when(videoEmbeddingMapper.selectList(any())).thenReturn(List.of(
                row(1L, "not-json"),
                row(2L, ""),
                row(null, "[1,0]"),
                row(3L, "[1,0]")));

        List<Long> result = newService().search("q", 10);

        assertEquals(List.of(3L), result);
    }

    private Video video(Long id) {
        Video v = new Video();
        v.setId(id);
        v.setTitle("视频-" + id);
        v.setDescription("简介");
        return v;
    }

    @Test
    @DisplayName("AI 不可用时 indexAll 直接返回 0，不调用 embed")
    void test_indexAllDisabled() {
        when(embeddingClient.isEnabled()).thenReturn(false);

        assertEquals(0, newService().indexAll(List.of(video(1L), video(2L))));
        verify(embeddingClient, never()).embedAll(any());
    }

    @Test
    @DisplayName("indexAll 逐条入库：已存在则更新、不存在则插入")
    void test_indexAllSavesRows() {
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.embedAll(any())).thenReturn(List.of(
                new float[]{0.6f, 0.8f},
                new float[]{1f, 0f}));
        when(videoEmbeddingMapper.selectById(1L)).thenReturn(row(1L, "[0.6,0.8]"));

        int saved = newService().indexAll(List.of(video(1L), video(2L)));

        assertEquals(2, saved);
        ArgumentCaptor<VideoEmbedding> captor = ArgumentCaptor.forClass(VideoEmbedding.class);
        verify(videoEmbeddingMapper).updateById(captor.capture());
        assertEquals(1L, captor.getValue().getVideoId());
        assertEquals(2, captor.getValue().getDim());
        verify(videoEmbeddingMapper).insert(captor.capture());
        assertEquals(2L, captor.getValue().getVideoId());
    }

    @Test
    @DisplayName("indexAll 遇到 AI 异常返回 0，不抛给调用方")
    void test_indexAllSwallowsAiFailure() {
        when(embeddingClient.isEnabled()).thenReturn(true);
        when(embeddingClient.embedAll(any())).thenThrow(
                new com.videosite.service.ai.AiUnavailableException("超时"));

        assertEquals(0, newService().indexAll(List.of(video(1L))));
        verify(videoEmbeddingMapper, never()).insert(any(VideoEmbedding.class));
    }

    @Test
    @DisplayName("空列表 / null 直接返回 0")
    void test_indexAllEmpty() {
        assertEquals(0, newService().indexAll(List.<Video>of()));
        assertEquals(0, newService().indexAll(null));
    }
}
