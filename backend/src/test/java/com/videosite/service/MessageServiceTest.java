package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.videosite.dto.ConversationResponse;
import com.videosite.dto.MessageRequest;
import com.videosite.entity.Message;
import com.videosite.entity.User;
import com.videosite.handler.WsHandler;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MessageServiceTest {

    @Mock
    private MessageMapper messageMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private WsHandler wsHandler;

    private MessageService messageService;

    @BeforeEach
    void setUp() {
        messageService = new MessageService(messageMapper, userMapper, wsHandler);
    }

    // ===== sendMessage tests =====

    @Test
    @DisplayName("sendMessage creates and saves a new message")
    void test_sendMessage_validMessage() {
        User receiver = new User();
        receiver.setId(2L);
        receiver.setUsername("receiver");

        MessageRequest request = new MessageRequest();
        request.setReceiverId(2L);
        request.setContent("Hello!");

        when(userMapper.selectById(2L)).thenReturn(receiver);
        doAnswer(invocation -> {
            Message m = invocation.getArgument(0);
            m.setId(1L);
            return 1;
        }).when(messageMapper).insert(any(Message.class));

        Message result = messageService.sendMessage(1L, request);

        assertNotNull(result.getId());
        assertEquals(1L, result.getSenderId());
        assertEquals(2L, result.getReceiverId());
        assertEquals("Hello!", result.getContent());
        assertEquals(0, result.getIsRead());
        // 第十三章：实时推送给接收者
        verify(wsHandler).pushToUser(eq(2L), eq(result));
    }

    @Test
    @DisplayName("sendMessage rejects sending to self")
    void test_sendMessage_selfSend() {
        MessageRequest request = new MessageRequest();
        request.setReceiverId(1L);
        request.setContent("Hello to myself");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> messageService.sendMessage(1L, request));
        assertEquals("不能给自己发送私信", exception.getMessage());
    }

    @Test
    @DisplayName("sendMessage rejects non-existent receiver")
    void test_sendMessage_receiverNotFound() {
        MessageRequest request = new MessageRequest();
        request.setReceiverId(99L);
        request.setContent("Hello!");

        when(userMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> messageService.sendMessage(1L, request));
        assertEquals("接收者不存在", exception.getMessage());
    }

    // ===== getConversation tests =====

    @Test
    @DisplayName("getConversation returns latest messages in chronological order")
    void test_getConversation_returnsMessages() {
        Message msg1 = new Message();
        msg1.setId(1L);
        msg1.setSenderId(1L);
        msg1.setReceiverId(2L);
        msg1.setContent("Hi");
        msg1.setIsRead(1);
        msg1.setCreatedAt(LocalDateTime.now().minusHours(1));

        Message msg2 = new Message();
        msg2.setId(2L);
        msg2.setSenderId(2L);
        msg2.setReceiverId(1L);
        msg2.setContent("Hello");
        msg2.setIsRead(0);
        msg2.setCreatedAt(LocalDateTime.now());

        when(messageMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(msg2, msg1))); // backend returns DESC

        List<Message> result = messageService.getConversation(1L, 2L, 20, null);

        assertEquals(2, result.size());
        // Reversed to chronological order
        assertEquals("Hi", result.get(0).getContent());
        assertEquals("Hello", result.get(1).getContent());
    }

    @Test
    @DisplayName("getConversation with beforeId returns older messages")
    void test_getConversation_withBeforeId() {
        Message msg1 = new Message();
        msg1.setId(1L);
        msg1.setSenderId(1L);
        msg1.setReceiverId(2L);
        msg1.setContent("Old message");
        msg1.setIsRead(1);
        msg1.setCreatedAt(LocalDateTime.now().minusDays(1));

        when(messageMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(msg1)));

        List<Message> result = messageService.getConversation(1L, 2L, 20, 100L);

        assertEquals(1, result.size());
        assertEquals("Old message", result.get(0).getContent());
    }

    // ===== markAsRead tests =====

    @Test
    @DisplayName("markAsRead updates isRead to 1 for messages from other user")
    void test_markAsRead_updatesMessages() {
        messageService.markAsRead(1L, 2L);

        verify(messageMapper).update(eq(null), any(UpdateWrapper.class));
    }

    // ===== deleteMessage tests =====

    @Test
    @DisplayName("deleteMessage deletes message when user is the sender")
    void test_deleteMessage_validSender() {
        Message message = new Message();
        message.setId(1L);
        message.setSenderId(1L);
        message.setReceiverId(2L);
        message.setContent("Hello");

        when(messageMapper.selectById(1L)).thenReturn(message);

        messageService.deleteMessage(1L, 1L);

        verify(messageMapper).deleteById(1L);
    }

    @Test
    @DisplayName("deleteMessage rejects when user is not the sender")
    void test_deleteMessage_notSender() {
        Message message = new Message();
        message.setId(1L);
        message.setSenderId(2L);
        message.setReceiverId(1L);

        when(messageMapper.selectById(1L)).thenReturn(message);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> messageService.deleteMessage(1L, 1L));
        assertEquals("只能删除自己发送的消息", exception.getMessage());
    }

    @Test
    @DisplayName("deleteMessage rejects when message does not exist")
    void test_deleteMessage_notFound() {
        when(messageMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> messageService.deleteMessage(1L, 99L));
        assertEquals("消息不存在", exception.getMessage());
    }

    // ===== deleteConversation tests =====

    @Test
    @DisplayName("deleteConversation removes all messages between two users")
    void test_deleteConversation_deletesMessages() {
        messageService.deleteConversation(1L, 2L);

        verify(messageMapper).delete(any(LambdaQueryWrapper.class));
    }

    // ===== isUserOnline tests =====

    @Test
    @DisplayName("isUserOnline returns true when user is online")
    void test_isUserOnline_online() {
        when(wsHandler.isOnline(1L)).thenReturn(true);

        assertTrue(messageService.isUserOnline(1L));
    }

    @Test
    @DisplayName("isUserOnline returns false when user is offline")
    void test_isUserOnline_offline() {
        when(wsHandler.isOnline(1L)).thenReturn(false);

        assertFalse(messageService.isUserOnline(1L));
    }

    // ===== getUnreadCount tests =====

    @Test
    @DisplayName("getUnreadCount returns correct count of unread messages")
    void test_getUnreadCount_returnsCorrectCount() {
        when(messageMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(3L);

        int result = messageService.getUnreadCount(1L);

        assertEquals(3, result);
    }

    // ===== getConversationList tests =====

    @Test
    @DisplayName("getConversationList returns conversations with other users")
    void test_getConversationList_returnsConversations() {
        // Messages from user 1 to user 2 (sent by 1, received by 2)
        Message sent1 = new Message();
        sent1.setId(1L);
        sent1.setSenderId(1L);
        sent1.setReceiverId(2L);
        sent1.setContent("Hi user 2");
        sent1.setIsRead(1);
        sent1.setCreatedAt(LocalDateTime.now().minusHours(2));

        // Messages from user 3 to user 1 (received by 1, unread)
        Message received1 = new Message();
        received1.setId(2L);
        received1.setSenderId(3L);
        received1.setReceiverId(1L);
        received1.setContent("Hello from user 3");
        received1.setIsRead(0);
        received1.setCreatedAt(LocalDateTime.now().minusHours(1));

        when(messageMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(received1, sent1));

        User user2 = new User();
        user2.setId(2L);
        user2.setUsername("user2");
        user2.setAvatar("http://example.com/avatar2.png");

        User user3 = new User();
        user3.setId(3L);
        user3.setUsername("user3");
        user3.setAvatar("http://example.com/avatar3.png");

        when(userMapper.selectById(2L)).thenReturn(user2);
        when(userMapper.selectById(3L)).thenReturn(user3);
        when(wsHandler.isOnline(2L)).thenReturn(false);
        when(wsHandler.isOnline(3L)).thenReturn(true);

        List<ConversationResponse> result = messageService.getConversationList(1L);

        assertEquals(2, result.size());

        // First conversation should be with user 3 (most recent message)
        ConversationResponse conv3 = result.get(0);
        assertEquals(3L, conv3.getOtherUserId());
        assertEquals("user3", conv3.getOtherUserName());
        assertEquals("Hello from user 3", conv3.getLastMessageContent());
        assertEquals(1, conv3.getUnreadCount());
        assertTrue(conv3.getOnline());

        // Second conversation with user 2
        ConversationResponse conv2 = result.get(1);
        assertEquals(2L, conv2.getOtherUserId());
        assertEquals("user2", conv2.getOtherUserName());
        assertEquals("Hi user 2", conv2.getLastMessageContent());
        assertEquals(0, conv2.getUnreadCount());
        assertFalse(conv2.getOnline());
    }

    @Test
    @DisplayName("getConversationList returns empty list when no messages")
    void test_getConversationList_noMessages() {
        when(messageMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(new ArrayList<>());

        List<ConversationResponse> result = messageService.getConversationList(1L);

        assertEquals(0, result.size());
    }
}
