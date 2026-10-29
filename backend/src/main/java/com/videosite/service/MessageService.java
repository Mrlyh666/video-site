package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.ConversationResponse;
import com.videosite.dto.MessageRequest;
import com.videosite.entity.Message;
import com.videosite.entity.User;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MessageService {

    private final MessageMapper messageMapper;
    private final UserMapper userMapper;

    public MessageService(MessageMapper messageMapper, UserMapper userMapper) {
        this.messageMapper = messageMapper;
        this.userMapper = userMapper;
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

        return message;
    }

    /**
     * Get paginated conversation between two users (bidirectional).
     *
     * @param userId       current user ID
     * @param otherUserId  the other user's ID
     * @param pageNum      page number (1-based)
     * @param pageSize     page size
     * @return Page<Message> with messages in chronological order
     */
    public Page<Message> getConversation(Long userId, Long otherUserId, int pageNum, int pageSize) {
        Page<Message> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> w
                .eq(Message::getSenderId, userId).eq(Message::getReceiverId, otherUserId)
                .or()
                .eq(Message::getSenderId, otherUserId).eq(Message::getReceiverId, userId)
        );
        wrapper.orderByAsc(Message::getCreatedAt);
        messageMapper.selectPage(page, wrapper);
        return page;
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

            result.add(conv);
        }

        return result;
    }
}
