package com.videosite.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CollectGroupResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.entity.CollectGroup;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollect;
import com.videosite.mapper.CollectGroupMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectMapper;
import com.videosite.mapper.VideoMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CollectServiceTest {

    @Mock
    private CollectGroupMapper collectGroupMapper;

    @Mock
    private VideoCollectMapper videoCollectMapper;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private NotificationService notificationService;

    private CollectService collectService;

    /** LambdaQueryWrapper 的列名解析依赖 TableInfo 缓存，纯单测没有 Spring 容器，手动注册一次。 */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Video.class);
    }

    @BeforeEach
    void setUp() {
        collectService = new CollectService(collectGroupMapper, videoCollectMapper, videoMapper, userMapper, notificationService);
    }

    @Test
    @DisplayName("toggleCollect creates default group and inserts on first collect")
    void test_toggleCollect_firstCollect() {
        when(collectGroupMapper.selectOne(any())).thenReturn(null);
        when(collectGroupMapper.insert(any(CollectGroup.class))).thenAnswer(inv -> {
            CollectGroup g = inv.getArgument(0);
            g.setId(100L);
            return 1;
        });
        when(videoCollectMapper.selectOne(any())).thenReturn(null);
        when(videoCollectMapper.insert(any(VideoCollect.class))).thenReturn(1);
        // 第十三章：收藏通知需取视频上传者
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(9L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        assertTrue(collectService.toggleCollect(1L, 2L, null));
        verify(collectGroupMapper).insert(any(CollectGroup.class));
        verify(videoCollectMapper).insert(any(VideoCollect.class));
        verify(notificationService).createAndPush(eq(9L), eq(2L), eq("collect"), eq(1L), anyString());
    }

    @Test
    @DisplayName("toggleCollect deletes when already collected")
    void test_toggleCollect_removes() {
        CollectGroup group = new CollectGroup();
        group.setId(100L);
        group.setUserId(2L);
        // 指定 groupId，校验归属通过
        when(collectGroupMapper.selectById(100L)).thenReturn(group);
        // ch29 守卫：视频必须存在且公开
        Video video = new Video();
        video.setId(1L);
        video.setReviewStatus("APPROVED");
        when(videoMapper.selectById(1L)).thenReturn(video);
        VideoCollect existing = new VideoCollect();
        existing.setId(1L);
        when(videoCollectMapper.selectOne(any())).thenReturn(existing);
        when(videoCollectMapper.delete(any())).thenReturn(1);

        assertFalse(collectService.toggleCollect(1L, 2L, 100L));
        verify(videoCollectMapper).delete(any());
        verify(videoCollectMapper, never()).insert(any(VideoCollect.class));
        // 第十三章：取消收藏不发通知
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("toggleCollect rejects non-owner group")
    void test_toggleCollect_nonOwner() {
        CollectGroup group = new CollectGroup();
        group.setId(100L);
        group.setUserId(99L); // 不属于当前用户
        when(collectGroupMapper.selectById(100L)).thenReturn(group);
        // ch29 守卫：视频必须存在且公开
        Video video = new Video();
        video.setId(1L);
        video.setReviewStatus("APPROVED");
        when(videoMapper.selectById(1L)).thenReturn(video);

        assertThrows(IllegalArgumentException.class,
                () -> collectService.toggleCollect(1L, 2L, 100L));
    }

    @Test
    @DisplayName("toggleCollect rejects on private video")
    void test_toggle_onPrivateVideo_rejected() {
        // 审核通过但为私密视频：收藏一律拒绝（作者本人也不例外）
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L);
        video.setReviewStatus("APPROVED");
        video.setVisibility("PRIVATE");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> collectService.toggleCollect(1L, 2L, null));
        assertEquals("视频不存在或已下架", exception.getMessage());
        verify(videoCollectMapper, never()).insert(any(VideoCollect.class));
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("listGroups returns groups with video counts")
    void test_listGroups() {
        CollectGroup g1 = new CollectGroup();
        g1.setId(1L);
        g1.setUserId(2L);
        g1.setName("默认");
        CollectGroup g2 = new CollectGroup();
        g2.setId(2L);
        g2.setUserId(2L);
        g2.setName("学习");
        when(collectGroupMapper.selectList(any())).thenReturn(List.of(g1, g2));

        VideoCollect c1 = new VideoCollect();
        c1.setCollectGroupId(1L);
        VideoCollect c2 = new VideoCollect();
        c2.setCollectGroupId(1L);
        VideoCollect c3 = new VideoCollect();
        c3.setCollectGroupId(2L);
        when(videoCollectMapper.selectList(any())).thenReturn(List.of(c1, c2, c3));

        List<CollectGroupResponse> result = collectService.listGroups(2L);

        assertEquals(2, result.size());
        assertEquals(2, result.get(0).getVideoCount()); // g1 有 2 个
        assertEquals(1, result.get(1).getVideoCount()); // g2 有 1 个
    }

    @Test
    @DisplayName("createGroup creates group with name")
    void test_createGroup() {
        when(collectGroupMapper.insert(any(CollectGroup.class))).thenAnswer(inv -> {
            CollectGroup g = inv.getArgument(0);
            g.setId(50L);
            return 1;
        });

        CollectGroupResponse resp = collectService.createGroup(2L, "新夹");

        assertEquals(50L, resp.getId());
        assertEquals("新夹", resp.getName());
        assertEquals(0, resp.getVideoCount());
    }

    @Test
    @DisplayName("createGroup rejects empty name")
    void test_createGroup_emptyName() {
        assertThrows(IllegalArgumentException.class,
                () -> collectService.createGroup(2L, "  "));
    }

    @Test
    @DisplayName("deleteGroup rejects non-owner group")
    void test_deleteGroup_nonOwner() {
        CollectGroup group = new CollectGroup();
        group.setId(100L);
        group.setUserId(99L);
        when(collectGroupMapper.selectById(100L)).thenReturn(group);

        assertThrows(IllegalArgumentException.class,
                () -> collectService.deleteGroup(2L, 100L));
        verify(collectGroupMapper, never()).deleteById(any(CollectGroup.class));
    }

    @Test
    @DisplayName("deleteGroup deletes owned group")
    void test_deleteGroup() {
        CollectGroup group = new CollectGroup();
        group.setId(100L);
        group.setUserId(2L);
        when(collectGroupMapper.selectById(100L)).thenReturn(group);
        when(collectGroupMapper.deleteById(100L)).thenReturn(1);

        assertDoesNotThrow(() -> collectService.deleteGroup(2L, 100L));
        verify(collectGroupMapper).deleteById(100L);
    }

    @Test
    @DisplayName("isCollected returns true when collect exists")
    void test_isCollected() {
        when(videoCollectMapper.selectCount(any())).thenReturn(1L);
        assertTrue(collectService.isCollected(1L, 2L));
    }

    // ===== ch29 Task 5：收藏夹视频列表完整公开谓词 =====

    @Test
    @DisplayName("getGroupVideos: 只返回完整公开谓词的视频（对收藏者本人也隐藏 PRIVATE，修 PENDING/REJECTED 泄露）")
    void test_getGroupVideos_excludesPrivate() {
        VideoCollect collect = new VideoCollect();
        collect.setCollectGroupId(100L);
        collect.setVideoId(7L);
        when(videoCollectMapper.selectList(any())).thenReturn(List.of(collect));
        Video publicVideo = new Video();
        publicVideo.setId(7L);
        publicVideo.setTitle("公开视频");
        publicVideo.setUploaderId(9L);
        when(videoMapper.selectList(any())).thenReturn(List.of(publicVideo));

        List<VideoListResponse> result = collectService.getGroupVideos(100L);

        assertEquals(1, result.size());
        assertEquals("公开视频", result.get(0).getTitle());

        // 谓词必须下推到 SQL：MP 条件值是懒格式化，先 getTargetSql() 再断言参数
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectList(captor.capture());
        LambdaQueryWrapper<Video> wrapper = captor.getValue();
        String sql = wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "收藏夹列表必须带 visibility='PUBLIC' 条件（对收藏者本人也隐藏）：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(ReviewStatus.APPROVED),
                "收藏夹列表必须带 review_status='APPROVED' 条件（修待审/驳回泄露）：" + wrapper.getParamNameValuePairs());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(0),
                "收藏夹列表必须带 is_hidden=0 条件：" + wrapper.getParamNameValuePairs());
        assertTrue(sql.contains("id IN"), "必须按收藏的视频 id 查询：" + sql);
    }
}
