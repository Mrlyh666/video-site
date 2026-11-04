package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.NotificationResponse;
import com.videosite.service.NotificationService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 通知控制器（第十三章消息通知）。
 * 路径 /api/notifications，所有接口取当前登录用户 ID。
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * 分页查询当前用户的通知列表。
     */
    @GetMapping
    public Result<Page<NotificationResponse>> list(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize
    ) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(notificationService.listNotifications(userId, pageNum, pageSize));
    }

    /**
     * 统计当前用户未读通知数（用于导航栏徽标）。
     */
    @GetMapping("/unread")
    public Result<Integer> unread() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(notificationService.getUnreadCount(userId));
    }

    /**
     * 标记单条通知已读。
     */
    @PostMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        notificationService.markRead(userId, id);
        return Result.success();
    }

    /**
     * 标记当前用户全部通知已读。
     */
    @PostMapping("/read-all")
    public Result<Integer> markAllRead() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        int updated = notificationService.markAllRead(userId);
        return Result.success(updated);
    }
}
