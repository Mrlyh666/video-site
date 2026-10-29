package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.ConversationResponse;
import com.videosite.dto.MessageRequest;
import com.videosite.entity.Message;
import com.videosite.entity.User;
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

    private MessageService messageService;

    @BeforeEach
    void setUp() {
        messageService = new MessageService(messageMapper, userMapper);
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
    @DisplayName("getConversation returns bidirectional messages in chronological order")
    void test_getConversation_returnsMessages() {
        // Simulate selectPage returning a page with messages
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

        doAnswer(invocation -> {
            Page<Message> page = invocation.getArgument(0);
            page.setRecords(List.of(msg1, msg2));
            page.setTotal(2L);
            return page;
        }).when(messageMapper).selectPage(any(Page.class), any(LambdaQueryWrapper.class));

        Page<Message> result = messageService.getConversation(1L, 2L, 1, 20);

        assertEquals(2, result.getRecords().size());
        assertEquals(2L, result.getTotal());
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

        List<ConversationResponse> result = messageService.getConversationList(1L);

        assertEquals(2, result.size());

        // First conversation should be with user 3 (most recent message)
        ConversationResponse conv3 = result.get(0);
        assertEquals(3L, conv3.getOtherUserId());
        assertEquals("user3", conv3.getOtherUserName());
        assertEquals("Hello from user 3", conv3.getLastMessageContent());
        assertEquals(1, conv3.getUnreadCount());

        // Second conversation with user 2
        ConversationResponse conv2 = result.get(1);
        assertEquals(2L, conv2.getOtherUserId());
        assertEquals("user2", conv2.getOtherUserName());
        assertEquals("Hi user 2", conv2.getLastMessageContent());
        assertEquals(0, conv2.getUnreadCount());
    }

    @Test
    @DisplayName("getConversationList returns empty list when no messages")
    void test_getConversationList_noMessages() {
        when(messageMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(new ArrayList<>());

        List<ConversationResponse> result = messageService.getConversationList(1L);

        assertEquals(0, result.size());
    }
}
