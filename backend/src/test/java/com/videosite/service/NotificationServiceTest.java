package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.NotificationResponse;
import com.videosite.entity.Notification;
import com.videosite.entity.User;
import com.videosite.handler.WsHandler;
import com.videosite.mapper.NotificationMapper;
import com.videosite.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 通知服务测试（第十三章：消息通知推送）。
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationMapper notificationMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private WsHandler wsHandler;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(notificationMapper, userMapper, wsHandler);
    }

    // ===== createAndPush 测试 =====

    @Test
    @DisplayName("createAndPush stores notification and pushes via WebSocket")
    void test_createAndPush_storesAndPushes() {
        doAnswer(invocation -> {
            Notification n = invocation.getArgument(0);
            n.setId(1L);
            return 1;
        }).when(notificationMapper).insert(any(Notification.class));

        Notification result = notificationService.createAndPush(2L, 1L, "like", 5L, "赞了你的视频");

        assertNotNull(result);
        assertEquals(2L, result.getReceiverId());
        assertEquals(1L, result.getActorId());
        assertEquals("like", result.getType());
        assertEquals(5L, result.getVideoId());
        assertEquals(0, result.getIsRead());
        verify(notificationMapper).insert(any(Notification.class));
        verify(wsHandler).pushNotification(eq(2L), eq(result));
    }

    @Test
    @DisplayName("createAndPush skips self-triggered notification")
    void test_createAndPush_selfTriggerSkipped() {
        Notification result = notificationService.createAndPush(1L, 1L, "like", 5L, "赞了自己的视频");

        assertNull(result);
        verify(notificationMapper, never()).insert(any(Notification.class));
        verify(wsHandler, never()).pushNotification(any(), any());
    }

    @Test
    @DisplayName("createAndPush skips null receiver")
    void test_createAndPush_nullReceiverSkipped() {
        Notification result = notificationService.createAndPush(null, 1L, "like", 5L, "x");

        assertNull(result);
        verify(notificationMapper, never()).insert(any(Notification.class));
    }

    // ===== listNotifications 测试 =====

    @Test
    @DisplayName("listNotifications returns notifications with actor info")
    void test_listNotifications_withActorInfo() {
        Notification n = new Notification();
        n.setId(1L);
        n.setReceiverId(2L);
        n.setActorId(1L);
        n.setType("like");
        n.setVideoId(5L);
        n.setContent("赞了你的视频");
        n.setIsRead(0);
        n.setCreatedAt(LocalDateTime.now());

        doAnswer(invocation -> {
            Page<Notification> page = invocation.getArgument(0);
            page.setRecords(List.of(n));
            page.setTotal(1L);
            return page;
        }).when(notificationMapper).selectPage(any(Page.class), any());

        User actor = new User();
        actor.setId(1L);
        actor.setUsername("alice");
        actor.setAvatar("/avatars/a.png");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(actor));

        Page<NotificationResponse> result = notificationService.listNotifications(2L, 1, 10);

        assertEquals(1, result.getRecords().size());
        NotificationResponse r = result.getRecords().get(0);
        assertEquals("alice", r.getActorUsername());
        assertEquals("/avatars/a.png", r.getActorAvatar());
        assertEquals("like", r.getType());
        assertEquals("赞了你的视频", r.getContent());
    }

    @Test
    @DisplayName("listNotifications returns empty page when no notifications")
    void test_listNotifications_empty() {
        doAnswer(invocation -> {
            Page<Notification> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(notificationMapper).selectPage(any(Page.class), any());

        Page<NotificationResponse> result = notificationService.listNotifications(2L, 1, 10);

        assertEquals(0, result.getRecords().size());
        verify(userMapper, never()).selectBatchIds(any());
    }

    @Test
    @DisplayName("listNotifications: 整页都是管理员操作（actorId 全为 null）时不查用户表，避免 IN () 语法错误")
    void test_listNotifications_allAdminActors() {
        Notification approved = new Notification();
        approved.setId(1L);
        approved.setReceiverId(2L);
        approved.setActorId(null);
        approved.setType("video_approved");
        approved.setVideoId(9L);
        approved.setContent("你的视频已审核通过");
        approved.setIsRead(0);

        Notification rejected = new Notification();
        rejected.setId(2L);
        rejected.setReceiverId(2L);
        rejected.setActorId(null);
        rejected.setType("video_rejected");
        rejected.setVideoId(10L);
        rejected.setContent("你的视频未通过审核");
        rejected.setIsRead(0);

        doAnswer(invocation -> {
            Page<Notification> page = invocation.getArgument(0);
            page.setRecords(List.of(approved, rejected));
            page.setTotal(2L);
            return page;
        }).when(notificationMapper).selectPage(any(Page.class), any());

        Page<NotificationResponse> result = notificationService.listNotifications(2L, 1, 10);

        assertEquals(2, result.getRecords().size());
        assertNull(result.getRecords().get(0).getActorUsername());
        assertEquals("video_approved", result.getRecords().get(0).getType());
        assertEquals("video_rejected", result.getRecords().get(1).getType());
        // 空 actorIds 不能调用 selectBatchIds，否则生成 WHERE id IN ()
        verify(userMapper, never()).selectBatchIds(any());
    }

    // ===== markRead 测试 =====

    @Test
    @DisplayName("markRead marks notification read for owner")
    void test_markRead_owner() {
        Notification n = new Notification();
        n.setId(1L);
        n.setReceiverId(2L);
        n.setIsRead(0);
        when(notificationMapper.selectById(1L)).thenReturn(n);
        when(notificationMapper.updateById(any(Notification.class))).thenReturn(1);

        notificationService.markRead(2L, 1L);

        assertEquals(1, n.getIsRead());
        verify(notificationMapper).updateById(any(Notification.class));
    }

    @Test
    @DisplayName("markRead rejects notification owned by another user")
    void test_markRead_nonOwner() {
        Notification n = new Notification();
        n.setId(1L);
        n.setReceiverId(99L); // 属于用户99
        when(notificationMapper.selectById(1L)).thenReturn(n);

        assertThrows(IllegalArgumentException.class,
                () -> notificationService.markRead(2L, 1L));
        verify(notificationMapper, never()).updateById(any(Notification.class));
    }

    @Test
    @DisplayName("markRead rejects non-existent notification")
    void test_markRead_notFound() {
        when(notificationMapper.selectById(99L)).thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> notificationService.markRead(2L, 99L));
    }

    // ===== markAllRead 测试 =====

    @Test
    @DisplayName("markAllRead updates all unread notifications")
    void test_markAllRead() {
        when(notificationMapper.update(any(Notification.class), any(LambdaQueryWrapper.class))).thenReturn(3);

        int updated = notificationService.markAllRead(2L);

        assertEquals(3, updated);
    }

    // ===== getUnreadCount 测试 =====

    @Test
    @DisplayName("getUnreadCount returns count of unread notifications")
    void test_getUnreadCount() {
        when(notificationMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(5L);

        int count = notificationService.getUnreadCount(2L);

        assertEquals(5, count);
    }
}
