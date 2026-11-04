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
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MessageService {

    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final WsHandler wsHandler;

    public MessageService(MessageMapper messageMapper, UserMapper userMapper, WsHandler wsHandler) {
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
        this.wsHandler = wsHandler;
    }

    /**
     * Send a private message.
     *
     * @param senderId  ID of the sender
     * @param request   message request (receiverId + content)
     * @return the saved Message
     * @throws IllegalArgumentException if sending to self or receiver does not exist
     */
    public Message sendMessage(Long senderId, MessageRequest request) {
        // 1. Validate receiverId != senderId
        if (request.getReceiverId().equals(senderId)) {
            throw new IllegalArgumentException("不能给自己发送私信");
        }

        // 2. Validate receiver exists
        User receiver = userMapper.selectById(request.getReceiverId());
        if (receiver == null) {
            throw new IllegalArgumentException("接收者不存在");
        }

        // 3. Create Message, isRead = 0
        Message message = new Message();
        message.setSenderId(senderId);
        message.setReceiverId(request.getReceiverId());
        message.setContent(request.getContent());
        message.setIsRead(0);

        // 4. Insert into database
        messageMapper.insert(message);

        // 5. 实时推送：接收者在线则经 WebSocket 直推，离线由下次拉取对话补齐（第十三章）
        wsHandler.pushToUser(request.getReceiverId(), message);

        return message;
    }

    /**
     * Get messages between two users (bidirectional).
     * Returns the latest pageSize messages (or messages before beforeId for "load more").
     * Results are in chronological order (ascending).
     *
     * @param userId       current user ID
     * @param otherUserId  the other user's ID
     * @param pageSize     number of messages to return
     * @param beforeId     if provided, return messages with id < beforeId (for loading older messages);
     *                     if null, return the latest pageSize messages
     * @return list of messages in chronological order
     */
    public List<Message> getConversation(Long userId, Long otherUserId, int pageSize, Long beforeId) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> w
                .eq(Message::getSenderId, userId).eq(Message::getReceiverId, otherUserId)
                .or()
                .eq(Message::getSenderId, otherUserId).eq(Message::getReceiverId, userId)
        );
        if (beforeId != null) {
            wrapper.lt(Message::getId, beforeId);
        }
        wrapper.orderByDesc(Message::getCreatedAt);
        wrapper.last("LIMIT " + pageSize);
        List<Message> messages = messageMapper.selectList(wrapper);
        // Reverse to chronological order for display
        Collections.reverse(messages);
        return messages;
    }

    /**
     * Get unread message count for a user.
     *
     * @param userId current user ID
     * @return number of unread messages
     */
    public int getUnreadCount(Long userId) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Message::getReceiverId, userId)
               .eq(Message::getIsRead, 0);
        return Math.toIntExact(messageMapper.selectCount(wrapper));
    }

    /**
     * 将对方发来的消息标记为已读。
     *
     * @param userId      current user ID
     * @param otherUserId the other user's ID
     */
    public void markAsRead(Long userId, Long otherUserId) {
        UpdateWrapper<Message> wrapper = new UpdateWrapper<>();
        wrapper.eq("sender_id", otherUserId)
               .eq("receiver_id", userId)
               .eq("is_read", 0)
               .set("is_read", 1);
        messageMapper.update(null, wrapper);
    }

    /**
     * 删除一条消息（仅发送者可删除）。
     *
     * @param userId    current user ID
     * @param messageId message ID to delete
     * @throws IllegalArgumentException if message does not exist or user is not the sender
     */
    public void deleteMessage(Long userId, Long messageId) {
        Message message = messageMapper.selectById(messageId);
        if (message == null) {
            throw new IllegalArgumentException("消息不存在");
        }
        if (!message.getSenderId().equals(userId)) {
            throw new IllegalArgumentException("只能删除自己发送的消息");
        }
        messageMapper.deleteById(messageId);
    }

    /**
     * 清空与某用户的对话（删除双方之间的所有消息）。
     *
     * @param userId      current user ID
     * @param otherUserId the other user's ID
     */
    public void deleteConversation(Long userId, Long otherUserId) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> w
                .eq(Message::getSenderId, userId).eq(Message::getReceiverId, otherUserId)
                .or()
                .eq(Message::getSenderId, otherUserId).eq(Message::getReceiverId, userId)
        );
        messageMapper.delete(wrapper);
    }

    /**
     * 检查用户是否在线。
     *
     * @param userId user ID
     * @return 是否在线
     */
    public boolean isUserOnline(Long userId) {
        return wsHandler.isOnline(userId);
    }

    /**
     * Get list of conversations for a user.
     * Each conversation includes the other user's info, last message, and unread count.
     *
     * @param userId current user ID
     * @return list of ConversationResponse, ordered by last message time (most recent first)
     */
    public List<ConversationResponse> getConversationList(Long userId) {
        // Get all messages where user is sender or receiver, ordered by time DESC
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> w.eq(Message::getSenderId, userId).or().eq(Message::getReceiverId, userId))
               .orderByDesc(Message::getCreatedAt);
        List<Message> allMessages = messageMapper.selectList(wrapper);

        // Group by other user, preserving order (most recent first)
        Map<Long, List<Message>> conversations = new LinkedHashMap<>();
        for (Message msg : allMessages) {
            Long otherUserId = msg.getSenderId().equals(userId) ? msg.getReceiverId() : msg.getSenderId();
            conversations.computeIfAbsent(otherUserId, k -> new ArrayList<>()).add(msg);
        }

        // Build responses
        List<ConversationResponse> result = new ArrayList<>();
        for (Map.Entry<Long, List<Message>> entry : conversations.entrySet()) {
            Long otherUserId = entry.getKey();
            List<Message> msgs = entry.getValue();
            Message lastMsg = msgs.get(0); // already sorted DESC, first is latest

            ConversationResponse conv = new ConversationResponse();
            conv.setOtherUserId(otherUserId);
            User otherUser = userMapper.selectById(otherUserId);
            conv.setOtherUserName(otherUser != null ? otherUser.getUsername() : null);
            conv.setOtherUserAvatar(otherUser != null ? otherUser.getAvatar() : null);
            conv.setLastMessageContent(lastMsg.getContent());
            conv.setLastMessageTime(lastMsg.getCreatedAt());

            // Count unread messages from this user
            int unread = 0;
            for (Message m : msgs) {
                if (m.getReceiverId().equals(userId) && m.getIsRead() == 0) {
                    unread++;
                }
            }
            conv.setUnreadCount(unread);

            // Check online status
            conv.setOnline(wsHandler.isOnline(otherUserId));

            result.add(conv);
        }

        return result;
    }
}
