package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.ConversationResponse;
import com.videosite.dto.MessageRequest;
import com.videosite.entity.Message;
import com.videosite.service.MessageService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

    private final MessageService messageService;

    public MessageController(MessageService messageService) {
        this.messageService = messageService;
    }

    @PostMapping
    public Result<Message> send(@RequestBody @Valid MessageRequest request) {
        Long senderId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Message message = messageService.sendMessage(senderId, request);
        return Result.success(message);
    }

    @GetMapping("/{userId}")
    public Result<List<Message>> conversation(
            @PathVariable Long userId,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
            @RequestParam(value = "beforeId", required = false) Long beforeId
    ) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        List<Message> messages = messageService.getConversation(currentUserId, userId, pageSize, beforeId);
        return Result.success(messages);
    }

    @GetMapping("/conversations")
    public Result<List<ConversationResponse>> conversations() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        List<ConversationResponse> list = messageService.getConversationList(userId);
        return Result.success(list);
    }

    @GetMapping("/unread")
    public Result<Integer> unreadCount() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        int count = messageService.getUnreadCount(userId);
        return Result.success(count);
    }

    /**
     * 标记与某用户的对话为已读。
     */
    @PutMapping("/read/{userId}")
    public Result<Void> markRead(@PathVariable Long userId) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        messageService.markAsRead(currentUserId, userId);
        return Result.success(null);
    }

    /**
     * 删除一条消息（仅发送者可删除）。
     */
    @DeleteMapping("/{messageId}")
    public Result<Void> deleteMessage(@PathVariable Long messageId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        messageService.deleteMessage(userId, messageId);
        return Result.success(null);
    }

    /**
     * 清空与某用户的对话。
     */
    @DeleteMapping("/conversation/{userId}")
    public Result<Void> deleteConversation(@PathVariable Long userId) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        messageService.deleteConversation(currentUserId, userId);
        return Result.success(null);
    }

    /**
     * 检查用户是否在线。
     */
    @GetMapping("/online/{userId}")
    public Result<Boolean> isOnline(@PathVariable Long userId) {
        return Result.success(messageService.isUserOnline(userId));
    }
}
