package com.videosite.service;

import com.videosite.dto.DanmakuRequest;
import com.videosite.dto.DanmakuResponse;
import com.videosite.entity.Danmaku;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DanmakuServiceTest {

    @Mock
    private DanmakuMapper danmakuMapper;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private UserMapper userMapper;

    private DanmakuService danmakuService;

    @BeforeEach
    void setUp() {
        danmakuService = new DanmakuService(danmakuMapper, videoMapper, userMapper);
    }

    @Test
    @DisplayName("sendDanmaku inserts danmaku with default type/color and returns response")
    void test_sendDanmaku_withDefaults() {
        DanmakuRequest request = new DanmakuRequest();
        request.setVideoId(1L);
        request.setContent("hello");

        Video video = new Video();
        video.setId(1L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        when(danmakuMapper.insert(any(Danmaku.class))).thenAnswer(invocation -> {
            Danmaku d = invocation.getArgument(0);
            d.setId(100L);
            return 1;
        });

        User sender = new User();
        sender.setId(2L);
        sender.setUsername("alice");
        sender.setAvatar("/avatars/a.png");
        when(userMapper.selectById(2L)).thenReturn(sender);

        DanmakuResponse response = danmakuService.sendDanmaku(request, 2L);

        assertNotNull(response);
        assertEquals(100L, response.getId());
        assertEquals(1L, response.getVideoId());
        assertEquals(2L, response.getUserId());
        assertEquals("hello", response.getContent());
        assertEquals("scroll", response.getType());
        assertEquals("#ffffff", response.getColor());
        assertEquals(0, response.getTimeOffset());
        assertEquals("alice", response.getUsername());
        assertEquals("/avatars/a.png", response.getAvatar());
    }

    @Test
    @DisplayName("sendDanmaku uses provided type/color/timeOffset")
    void test_sendDanmaku_withCustomFields() {
        DanmakuRequest request = new DanmakuRequest();
        request.setVideoId(1L);
        request.setContent("top danmaku");
        request.setType("top");
        request.setColor("#ff0000");
        request.setTimeOffset(5000);

        Video video = new Video();
        video.setId(1L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        when(danmakuMapper.insert(any(Danmaku.class))).thenAnswer(invocation -> {
            Danmaku d = invocation.getArgument(0);
            d.setId(101L);
            return 1;
        });

        DanmakuResponse response = danmakuService.sendDanmaku(request, 2L);

        assertEquals("top", response.getType());
        assertEquals("#ff0000", response.getColor());
        assertEquals(5000, response.getTimeOffset());
    }

    @Test
    @DisplayName("sendDanmaku rejects danmaku on non-existent video")
    void test_sendDanmaku_videoNotFound() {
        DanmakuRequest request = new DanmakuRequest();
        request.setVideoId(999L);
        request.setContent("test");

        when(videoMapper.selectById(999L)).thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> danmakuService.sendDanmaku(request, 2L));
        verify(danmakuMapper, never()).insert(any(Danmaku.class));
    }

    @Test
    @DisplayName("sendDanmaku rejects danmaku on private video")
    void test_sendDanmaku_privateVideo_rejected() {
        DanmakuRequest request = new DanmakuRequest();
        request.setVideoId(1L);
        request.setContent("test");

        // 审核通过但为私密视频：弹幕一律拒绝（作者本人也不例外）
        Video video = new Video();
        video.setId(1L);
        video.setReviewStatus("APPROVED");
        video.setVisibility("PRIVATE");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> danmakuService.sendDanmaku(request, 2L));
        assertEquals("视频已下架或未通过审核，无法发送弹幕", exception.getMessage());
        verify(danmakuMapper, never()).insert(any(Danmaku.class));
    }

    @Test
    @DisplayName("getDanmakuByVideo returns danmaku with user info (DB ORDER BY 由 wrapper 负责)")
    void test_getDanmakuByVideo_returnsWithUserInfo() {
        Danmaku d2 = new Danmaku();
        d2.setId(2L);
        d2.setVideoId(1L);
        d2.setUserId(3L);
        d2.setContent("second");
        d2.setTimeOffset(500);

        Danmaku d1 = new Danmaku();
        d1.setId(1L);
        d1.setVideoId(1L);
        d1.setUserId(2L);
        d1.setContent("first");
        d1.setTimeOffset(1000);

        User u2 = new User();
        u2.setId(2L);
        u2.setUsername("alice");
        User u3 = new User();
        u3.setId(3L);
        u3.setUsername("bob");

        // 模拟 DB 按 time_offset 升序返回（ORDER BY 在 wrapper 中，由真实 DB 执行）
        when(danmakuMapper.selectList(any())).thenReturn(List.of(d2, d1));
        when(userMapper.selectById(3L)).thenReturn(u3);
        when(userMapper.selectById(2L)).thenReturn(u2);

        List<DanmakuResponse> result = danmakuService.getDanmakuByVideo(1L);

        assertEquals(2, result.size());
        assertEquals(500, result.get(0).getTimeOffset());
        assertEquals("bob", result.get(0).getUsername());
        assertEquals(1000, result.get(1).getTimeOffset());
        assertEquals("alice", result.get(1).getUsername());
    }

    @Test
    @DisplayName("getDanmakuByVideo returns empty list when no danmaku")
    void test_getDanmakuByVideo_empty() {
        when(danmakuMapper.selectList(any())).thenReturn(List.of());

        List<DanmakuResponse> result = danmakuService.getDanmakuByVideo(1L);

        assertEquals(0, result.size());
    }

    @Test
    @DisplayName("getDanmakuByVideo handles user not found gracefully")
    void test_getDanmakuByVideo_userNotFound() {
        Danmaku d = new Danmaku();
        d.setId(1L);
        d.setVideoId(1L);
        d.setUserId(99L);
        d.setContent("anon");
        d.setTimeOffset(0);

        when(danmakuMapper.selectList(any())).thenReturn(List.of(d));
        when(userMapper.selectById(99L)).thenReturn(null);

        List<DanmakuResponse> result = danmakuService.getDanmakuByVideo(1L);

        assertEquals(1, result.size());
        assertNull(result.get(0).getUsername());
        assertNull(result.get(0).getAvatar());
    }
}
