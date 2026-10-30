package com.videosite.service;

import com.videosite.dto.CommentRequest;
import com.videosite.dto.CommentResponse;
import com.videosite.entity.Comment;
import com.videosite.entity.User;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.UserMapper;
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

    private CommentService commentService;

    @BeforeEach
    void setUp() {
        commentService = new CommentService(commentMapper, userMapper);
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
    @DisplayName("addComment rejects comment on non-existent video")
    void test_addComment_videoNotFound() {
        CommentRequest request = new CommentRequest();
        request.setVideoId(999L);
        request.setContent("Test comment");

        when(commentMapper.insert(any(Comment.class))).thenAnswer(invocation -> {
            Comment c = invocation.getArgument(0);
            c.setId(1L);
            return 0; // insert failed, video doesn't exist
        });

        assertThrows(IllegalArgumentException.class,
                () -> commentService.addComment(request, 1L));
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
