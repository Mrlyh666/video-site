package com.videosite.service;

import com.videosite.dto.CommentRequest;
import com.videosite.dto.CommentResponse;
import com.videosite.entity.Comment;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.CommentMapper;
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
class CommentServiceTest {

    @Mock
    private CommentMapper commentMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private NotificationService notificationService;

    private CommentService commentService;

    @BeforeEach
    void setUp() {
        commentService = new CommentService(commentMapper, userMapper, videoMapper, notificationService);
    }

    @Test
    @DisplayName("addComment inserts comment and returns response with user info")
    void test_addComment_returnsComment() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(1L);
        request.setContent("Great video!");

        User commenter = new User();
        commenter.setId(1L);
        commenter.setUsername("alice");
        commenter.setAvatar("/avatars/a.png");

        when(commentMapper.insert(any(Comment.class))).thenAnswer(invocation -> {
            Comment c = invocation.getArgument(0);
            c.setId(1L);
            return 1;
        });
        when(userMapper.selectById(1L)).thenReturn(commenter);
        // 视频存在且公开（审核通过是 NULL 兼容值），才能评论
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(1L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        CommentResponse response = commentService.addComment(request, 1L);

        assertNotNull(response);
        assertEquals(1L, response.getId());
        assertEquals(1L, response.getVideoId());
        assertEquals(1L, response.getUserId());
        assertEquals("alice", response.getUsername());
        assertEquals("/avatars/a.png", response.getAvatar());
        assertEquals("Great video!", response.getContent());
    }

    @Test
    @DisplayName("addComment notifies video owner")
    void test_addComment_notifiesUploader() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(1L);
        request.setContent("Nice!");

        when(commentMapper.insert(any(Comment.class))).thenAnswer(invocation -> {
            Comment c = invocation.getArgument(0);
            c.setId(1L);
            return 1;
        });
        User commenter = new User();
        commenter.setId(1L);
        commenter.setUsername("alice");
        when(userMapper.selectById(1L)).thenReturn(commenter);
        // 视频上传者是用户9，与评论者不同
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(9L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        commentService.addComment(request, 1L);

        verify(notificationService).createAndPush(eq(9L), eq(1L), eq("comment"), eq(1L), anyString());
    }

    @Test
    @DisplayName("addComment does not notify when commenting own video")
    void test_addComment_noNotifyOnOwnVideo() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(1L);
        request.setContent("My own video");

        when(commentMapper.insert(any(Comment.class))).thenAnswer(invocation -> {
            Comment c = invocation.getArgument(0);
            c.setId(1L);
            return 1;
        });
        User commenter = new User();
        commenter.setId(1L);
        commenter.setUsername("alice");
        when(userMapper.selectById(1L)).thenReturn(commenter);
        // 评论者即上传者，不通知自己
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(1L);
        when(videoMapper.selectById(1L)).thenReturn(video);

        commentService.addComment(request, 1L);

        verify(notificationService, never()).createAndPush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("addComment rejects comment on non-existent video")
    void test_addComment_videoNotFound() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(999L);
        request.setContent("Test comment");

        // 视频查不到 → 在入库前就被拒绝（不再依赖外键失败兜底）
        assertThrows(IllegalArgumentException.class,
                () -> commentService.addComment(request, 1L));
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("addComment rejects comment on hidden or pending-review video")
    void test_addComment_rejectsUnavailableVideo() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(1L);
        request.setContent("Test comment");

        Video hidden = new Video();
        hidden.setId(1L);
        hidden.setUploaderId(9L);
        hidden.setIsHidden(1);
        when(videoMapper.selectById(1L)).thenReturn(hidden);

        assertThrows(IllegalArgumentException.class,
                () -> commentService.addComment(request, 1L));
        verify(commentMapper, never()).insert(any(Comment.class));

        Video pending = new Video();
        pending.setId(1L);
        pending.setUploaderId(9L);
        pending.setIsHidden(0);
        pending.setReviewStatus("PENDING");
        when(videoMapper.selectById(1L)).thenReturn(pending);

        assertThrows(IllegalArgumentException.class,
                () -> commentService.addComment(request, 1L));
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("addComment rejects comment on private video")
    void test_addComment_privateVideo_rejected() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(1L);
        request.setContent("Test comment");

        // 审核通过但为私密视频：评论一律拒绝（作者本人也不例外）
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(9L);
        video.setReviewStatus("APPROVED");
        video.setVisibility("PRIVATE");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> commentService.addComment(request, 1L));
        assertEquals("视频已下架或未通过审核，无法评论", exception.getMessage());
        verify(commentMapper, never()).insert(any(Comment.class));
    }

    @Test
    @DisplayName("getCommentsByVideo returns comments with user info, ordered by time desc")
    void test_getCommentsByVideo_returnsComments() {
        Comment comment1 = new Comment();
        comment1.setId(1L);
        comment1.setVideoId(1L);
        comment1.setUserId(1L);
        comment1.setContent("First comment");

        Comment comment2 = new Comment();
        comment2.setId(2L);
        comment2.setVideoId(1L);
        comment2.setUserId(2L);
        comment2.setContent("Second comment");

        User user1 = new User();
        user1.setId(1L);
        user1.setUsername("alice");
        user1.setAvatar("/avatars/a1.png");

        User user2 = new User();
        user2.setId(2L);
        user2.setUsername("bob");
        user2.setAvatar("/avatars/a2.png");

        when(commentMapper.selectList(any())).thenReturn(List.of(comment1, comment2));
        when(userMapper.selectById(1L)).thenReturn(user1);
        when(userMapper.selectById(2L)).thenReturn(user2);

        List<CommentResponse> result = commentService.getCommentsByVideo(1L);

        assertEquals(2, result.size());
        assertEquals("alice", result.get(0).getUsername());
        assertEquals("/avatars/a1.png", result.get(0).getAvatar());
        assertEquals("bob", result.get(1).getUsername());
        assertEquals("/avatars/a2.png", result.get(1).getAvatar());
    }

    @Test
    @DisplayName("getCommentsByVideo returns empty list when no comments")
    void test_getCommentsByVideo_empty() {
        when(commentMapper.selectList(any())).thenReturn(List.of());

        List<CommentResponse> result = commentService.getCommentsByVideo(1L);

        assertEquals(0, result.size());
    }

    @Test
    @DisplayName("getCommentsByVideo handles user not found gracefully")
    void test_getCommentsByVideo_userNotFound() {
        Comment comment = new Comment();
        comment.setId(1L);
        comment.setVideoId(1L);
        comment.setUserId(99L);
        comment.setContent("Anonymous comment");

        when(commentMapper.selectList(any())).thenReturn(List.of(comment));
        when(userMapper.selectById(99L)).thenReturn(null);

        List<CommentResponse> result = commentService.getCommentsByVideo(1L);

        assertEquals(1, result.size());
        assertNull(result.get(0).getUsername());
        assertNull(result.get(0).getAvatar());
    }
}
