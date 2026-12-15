package com.videosite.service;

import com.videosite.dto.LikeResponse;
import com.videosite.entity.Video;
import com.videosite.entity.VideoLike;
import com.videosite.mapper.VideoLikeMapper;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LikeServiceTest {

    @Mock
    private VideoLikeMapper videoLikeMapper;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private NotificationService notificationService;

    private LikeService likeService;

    @BeforeEach
    void setUp() {
        likeService = new LikeService(videoLikeMapper, videoMapper, notificationService);
    }

    @Test
    @DisplayName("toggleLike inserts like and increments count when not liked")
    void test_toggleLike_inserts() {
        when(videoLikeMapper.selectOne(any())).thenReturn(null);
        when(videoLikeMapper.insert(any(VideoLike.class))).thenReturn(1);
        when(videoMapper.update(isNull(), any())).thenReturn(1);

        Video video = new Video();
        video.setId(1L);
        video.setLikes(1);
        when(videoMapper.selectById(1L)).thenReturn(video);

        LikeResponse response = likeService.toggleLike(1L, 2L);

        assertTrue(response.isLiked());
        assertEquals(1, response.getLikes());
        verify(videoLikeMapper).insert(any(VideoLike.class));
        verify(videoMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("toggleLike deletes like and decrements count when already liked")
    void test_toggleLike_deletes() {
        VideoLike existing = new VideoLike();
        existing.setId(10L);
        existing.setVideoId(1L);
        existing.setUserId(2L);
        when(videoLikeMapper.selectOne(any())).thenReturn(existing);
        when(videoLikeMapper.delete(any())).thenReturn(1);
        when(videoMapper.update(isNull(), any())).thenReturn(1);

        Video video = new Video();
        video.setId(1L);
        video.setLikes(5);
        when(videoMapper.selectById(1L)).thenReturn(video);

        LikeResponse response = likeService.toggleLike(1L, 2L);

        assertFalse(response.isLiked());
        assertEquals(5, response.getLikes());
        verify(videoLikeMapper).delete(any());
        verify(videoLikeMapper, never()).insert(any(VideoLike.class));
    }

    @Test
    @DisplayName("getLikeStatus returns liked=true when like exists")
    void test_getLikeStatus_liked() {
        when(videoLikeMapper.selectCount(any())).thenReturn(1L);
        Video video = new Video();
        video.setLikes(3);
        when(videoMapper.selectById(1L)).thenReturn(video);

        LikeResponse response = likeService.getLikeStatus(1L, 2L);

        assertTrue(response.isLiked());
        assertEquals(3, response.getLikes());
    }

    @Test
    @DisplayName("getLikeStatus returns liked=false and count 0 when no likes and no video")
    void test_getLikeStatus_notLiked() {
        when(videoLikeMapper.selectCount(any())).thenReturn(0L);
        when(videoMapper.selectById(1L)).thenReturn(null);

        LikeResponse response = likeService.getLikeStatus(1L, 2L);

        assertFalse(response.isLiked());
        assertEquals(0, response.getLikes());
    }

    // ===== 通知测试（第十三章：点赞通知） =====

    @Test
    @DisplayName("toggleLike notifies video owner when liking")
    void test_toggleLike_notifiesUploader() {
        when(videoLikeMapper.selectOne(any())).thenReturn(null);
        when(videoLikeMapper.insert(any(VideoLike.class))).thenReturn(1);
        when(videoMapper.update(isNull(), any())).thenReturn(1);

        Video video = new Video();
        video.setId(1L);
        video.setLikes(1);
        video.setUploaderId(9L); // 上传者是用户9
        when(videoMapper.selectById(1L)).thenReturn(video);

        likeService.toggleLike(1L, 2L);

        verify(notificationService).createAndPush(eq(9L), eq(2L), eq("like"), eq(1L), anyString());
    }

    @Test
    @DisplayName("toggleLike does not notify when unliking")
    void test_toggleLike_noNotifyOnUnlike() {
        VideoLike existing = new VideoLike();
        existing.setId(10L);
        existing.setVideoId(1L);
        existing.setUserId(2L);
        when(videoLikeMapper.selectOne(any())).thenReturn(existing);
        when(videoLikeMapper.delete(any())).thenReturn(1);
        when(videoMapper.update(isNull(), any())).thenReturn(1);

        Video video = new Video();
        video.setId(1L);
        video.setLikes(5);
        video.setUploaderId(9L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        likeService.toggleLike(1L, 2L);

        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("toggleLike rejects on private video")
    void test_toggle_onPrivateVideo_rejected() {
        // 审核通过但为私密视频：点赞一律拒绝（作者本人也不例外）
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L);
        video.setReviewStatus("APPROVED");
        video.setVisibility("PRIVATE");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> likeService.toggleLike(1L, 2L));
        assertEquals("视频不存在或已下架", exception.getMessage());
        verify(videoLikeMapper, never()).insert(any(VideoLike.class));
        verify(videoLikeMapper, never()).delete(any());
        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }
}
