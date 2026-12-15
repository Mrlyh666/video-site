package com.videosite.service;

import com.videosite.dto.Tag;
import com.videosite.entity.Video;
import com.videosite.entity.VideoTag;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoTagMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 视频标签服务单测（ch27 内容发现）：去重、上限、顺序、跳过已存在、默认标签、归属校验。
 */
@ExtendWith(MockitoExtension.class)
class VideoTagServiceTest {

    @Mock
    private VideoTagMapper videoTagMapper;

    @Mock
    private VideoMapper videoMapper;

    private VideoTagService service;

    /** LambdaQueryWrapper 的列名解析依赖 TableInfo 缓存，纯单测没有 Spring 容器，手动注册一次。 */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, VideoTag.class);
        TableInfoHelper.initTableInfo(assistant, Video.class);
    }

    @BeforeEach
    void setUp() {
        service = new VideoTagService(videoTagMapper, videoMapper);
    }

    private static VideoTag row(Long videoId, String name, int order) {
        VideoTag t = new VideoTag();
        t.setVideoId(videoId);
        t.setName(name);
        t.setSortOrder(order);
        return t;
    }

    // ===== saveTags =====

    @Test
    @DisplayName("saveTags: 去重（含首尾空格）后按出现顺序分配 sort_order")
    void test_saveTags_dedupeAndOrder() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of());
        when(videoTagMapper.insert(any(VideoTag.class))).thenReturn(1);

        List<String> created = service.saveTags(5L, List.of("  技术  ", "技术", "前端", "算法"));

        assertEquals(List.of("技术", "前端", "算法"), created);
        ArgumentCaptor<VideoTag> captor = ArgumentCaptor.forClass(VideoTag.class);
        verify(videoTagMapper, times(3)).insert(captor.capture());
        assertEquals(List.of("技术", "前端", "算法"),
                captor.getAllValues().stream().map(VideoTag::getName).toList());
        assertEquals(List.of(0, 1, 2),
                captor.getAllValues().stream().map(VideoTag::getSortOrder).toList());
        assertTrue(captor.getAllValues().stream().allMatch(t -> t.getVideoId().equals(5L)));
    }

    @Test
    @DisplayName("saveTags: 标签为空或全空白 → 返回空，不写库")
    void test_saveTags_emptyReturnsEmpty() {
        assertTrue(service.saveTags(5L, null).isEmpty());
        assertTrue(service.saveTags(5L, List.of()).isEmpty());
        assertTrue(service.saveTags(5L, java.util.Arrays.asList("", "   ", null)).isEmpty());
        verify(videoTagMapper, never()).insert(any(VideoTag.class));
    }

    @Test
    @DisplayName("saveTags: 超过单个视频上限 10 个 → 抛 IllegalArgumentException，不写库")
    void test_saveTags_overLimitThrows() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < VideoTagService.MAX_TAGS_PER_VIDEO + 1; i++) {
            many.add("标签" + i);
        }
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.saveTags(5L, many));
        assertTrue(e.getMessage().contains("10"));
        verify(videoTagMapper, never()).insert(any(VideoTag.class));
    }

    @Test
    @DisplayName("saveTags: 标签名超过 20 字符 → 抛 IllegalArgumentException")
    void test_saveTags_nameTooLongThrows() {
        String tooLong = "标".repeat(VideoTagService.MAX_TAG_NAME_LENGTH + 1);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.saveTags(5L, List.of(tooLong)));
        assertTrue(e.getMessage().contains("20"));
        verify(videoTagMapper, never()).insert(any(VideoTag.class));
    }

    @Test
    @DisplayName("saveTags: 已存在的标签被跳过，sort_order 接在既有标签之后")
    void test_saveTags_skipExisting() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of(
                row(5L, "已有A", 0), row(5L, "已有B", 1)));
        when(videoTagMapper.insert(any(VideoTag.class))).thenReturn(1);

        List<String> created = service.saveTags(5L, List.of("已有A", "新A"));

        assertEquals(List.of("新A"), created);
        ArgumentCaptor<VideoTag> captor = ArgumentCaptor.forClass(VideoTag.class);
        verify(videoTagMapper, times(1)).insert(captor.capture());
        assertEquals(2, captor.getValue().getSortOrder());
    }

    // ===== 查询 =====

    @Test
    @DisplayName("listTagNames: 返回该视频的标签名")
    void test_listTagNames() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of(
                row(5L, "前端", 0), row(5L, "算法", 1)));
        assertEquals(List.of("前端", "算法"), service.listTagNames(5L));
    }

    @Test
    @DisplayName("mapTagNames: 批量查询按 videoId 分组，空入参不查库")
    void test_mapTagNames_groupsByVideo() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of(
                row(1L, "前端", 0), row(1L, "算法", 1), row(2L, "前端", 0)));

        Map<Long, List<String>> map = service.mapTagNames(List.of(1L, 2L, 3L));

        assertEquals(List.of("前端", "算法"), map.get(1L));
        assertEquals(List.of("前端"), map.get(2L));
        assertNull(map.get(3L));
        assertTrue(service.mapTagNames(List.of()).isEmpty());
    }

    @Test
    @DisplayName("listDistinct: 默认标签在前，视频标签去重后按首次出现顺序追加")
    void test_listDistinct_defaultsFirstThenDeduped() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of(
                row(1L, "前端", 0), row(2L, "前端", 0), row(3L, "算法", 0)));

        List<Tag> tags = service.listDistinct();

        assertEquals(List.of("最新", "最多播放", "前端", "算法"),
                tags.stream().map(Tag::getName).toList());
        assertEquals("latest", tags.get(0).getSortBy());
        assertEquals("views", tags.get(1).getSortBy());
        assertNull(tags.get(2).getSortBy());
    }

    @Test
    @DisplayName("countVideosByTag: 统计标签下的视频数")
    void test_countVideosByTag() {
        when(videoTagMapper.selectCount(any())).thenReturn(3L);
        assertEquals(3L, service.countVideosByTag("前端"));
    }

    // ===== ch29 Task 5：标签云完整公开谓词 =====

    @Test
    @DisplayName("listDistinct: 标签云只取公开视频的标签（显式子查询 videos 套完整公开谓词）")
    void test_listDistinct_excludesPrivate() {
        when(videoTagMapper.selectList(any())).thenReturn(List.of(row(1L, "前端", 0)));

        List<Tag> tags = service.listDistinct();

        assertEquals(List.of("最新", "最多播放", "前端"), tags.stream().map(Tag::getName).toList());
        // 谓词必须下推到 SQL：MP 条件值是懒格式化，先 getTargetSql() 再断言参数
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<VideoTag>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoTagMapper).selectList(captor.capture());
        LambdaQueryWrapper<VideoTag> wrapper = captor.getValue();
        String sql = wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "标签云必须带 visibility='PUBLIC' 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(ReviewStatus.APPROVED),
                "标签云必须带 review_status='APPROVED' 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(sql.contains("video_id IN (SELECT id FROM videos"),
                "必须显式关联 videos 表过滤：" + sql);
        assertTrue(sql.contains("is_deleted = 0") && sql.contains("is_hidden = 0"),
                "子查询必须带完整公开谓词：" + sql);
    }

    @Test
    @DisplayName("countVideosByTag: 计数与标签云同口径，只数公开视频")
    void test_countVideosByTag_excludesPrivate() {
        when(videoTagMapper.selectCount(any())).thenReturn(2L);

        assertEquals(2L, service.countVideosByTag("前端"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<VideoTag>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoTagMapper).selectCount(captor.capture());
        LambdaQueryWrapper<VideoTag> wrapper = captor.getValue();
        String sql = wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "标签计数必须带 visibility='PUBLIC' 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(ReviewStatus.APPROVED),
                "标签计数必须带 review_status='APPROVED' 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(sql.contains("video_id IN (SELECT id FROM videos"),
                "计数必须显式关联 videos 表过滤：" + sql);
        assertTrue(sql.contains("name ="), "必须按标签名过滤：" + sql);
    }

    // ===== 删除 / 覆盖保存 =====

    @Test
    @DisplayName("deleteByVideo: 删除该视频的全部标签")
    void test_deleteByVideo_deletesAll() {
        when(videoTagMapper.delete(any())).thenReturn(1);
        service.deleteByVideo(5L);
        verify(videoTagMapper).delete(any());
    }

    @Test
    @DisplayName("replaceTags: 先删后写，返回新写入的标签")
    void test_replaceTags_deleteThenInsert() {
        when(videoTagMapper.delete(any())).thenReturn(2);
        when(videoTagMapper.insert(any(VideoTag.class))).thenReturn(1);

        List<String> created = service.replaceTags(5L, List.of("新1", "新2"));

        verify(videoTagMapper).delete(any());
        assertEquals(List.of("新1", "新2"), created);
        verify(videoTagMapper, times(2)).insert(any(VideoTag.class));
    }

    @Test
    @DisplayName("replaceTags: 校验失败时不能先删旧标签（回归：2026-12-13 实测清空过视频标签）")
    void test_replaceTags_invalidInput_keepsExistingTags() {
        assertThrows(IllegalArgumentException.class,
                () -> service.replaceTags(5L, List.of("a1", "a2", "a3", "a4", "a5",
                        "a6", "a7", "a8", "a9", "a10", "a11")));
        assertThrows(IllegalArgumentException.class,
                () -> service.replaceTags(5L, List.of("这个标签名字实在是太长了超过二十个字符的限制了")));

        verify(videoTagMapper, never()).delete(any());
        verify(videoTagMapper, never()).insert(any(VideoTag.class));
    }

    // ===== 归属校验 =====

    @Test
    @DisplayName("isVideoOwner: 视频存在且属于该用户（未删除）→ true")
    void test_isVideoOwner_true() {
        Video video = new Video();
        video.setId(5L);
        video.setUploaderId(7L);
        video.setIsDeleted(0);
        when(videoMapper.selectById(5L)).thenReturn(video);

        assertTrue(service.isVideoOwner(5L, 7L));
    }

    @Test
    @DisplayName("isVideoOwner: 别人的视频 / 已删除 / 不存在 / 空参 → false")
    void test_isVideoOwner_false() {
        Video other = new Video();
        other.setId(5L);
        other.setUploaderId(9L);
        other.setIsDeleted(0);
        when(videoMapper.selectById(5L)).thenReturn(other);
        assertFalse(service.isVideoOwner(5L, 7L));

        Video deleted = new Video();
        deleted.setId(6L);
        deleted.setUploaderId(7L);
        deleted.setIsDeleted(1);
        when(videoMapper.selectById(6L)).thenReturn(deleted);
        assertFalse(service.isVideoOwner(6L, 7L));

        when(videoMapper.selectById(99L)).thenReturn(null);
        assertFalse(service.isVideoOwner(99L, 7L));
        assertFalse(service.isVideoOwner(null, 7L));
        assertFalse(service.isVideoOwner(5L, null));
    }
}
