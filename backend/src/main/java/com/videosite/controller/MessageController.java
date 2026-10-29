package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.ConversationResponse;
import com.videosite.dto.MessageRequest;
import com.videosite.entity.Message;
import com.videosite.service.MessageService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    public Result<Page<Message>> conversation(
            @PathVariable Long userId,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize
    ) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Page<Message> page = messageService.getConversation(currentUserId, userId, pageNum, pageSize);
        return Result.success(page);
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
}
