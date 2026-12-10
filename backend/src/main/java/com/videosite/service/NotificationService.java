package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.NotificationResponse;
import com.videosite.entity.Notification;
import com.videosite.entity.User;
import com.videosite.handler.WsHandler;
import com.videosite.mapper.NotificationMapper;
import com.videosite.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 通知服务（第十三章：消息通知推送）。
 * 点赞/收藏/关注/评论等行为触发时创建通知：
 * 1. 落库（receiver 离线后仍可查看历史通知）
 * 2. 经 WebSocket 实时推送（receiver 在线时即时收到）
 */
@Service
public class NotificationService {

    private final NotificationMapper notificationMapper;
    private final UserMapper userMapper;
    private final WsHandler wsHandler;

    public NotificationService(NotificationMapper notificationMapper, UserMapper userMapper, WsHandler wsHandler) {
        this.notificationMapper = notificationMapper;
        this.userMapper = userMapper;
        this.wsHandler = wsHandler;
    }

    /**
     * 创建并推送通知。幂等：自触发（actor == receiver）不创建。
     *
     * @param receiverId 接收者 ID
     * @param actorId    触发行为者 ID
     * @param type       like / collect / follow / comment
     * @param videoId    关联视频 ID（可空）
     * @param content    通知摘要文本
     */
    public Notification createAndPush(Long receiverId, Long actorId, String type, Long videoId, String content) {
        // 自触发不创建通知（自己赞自己/关注自己等）
        if (receiverId == null || receiverId.equals(actorId)) {
            return null;
        }
        Notification notification = new Notification();
        notification.setReceiverId(receiverId);
        notification.setActorId(actorId);
        notification.setType(type);
        notification.setVideoId(videoId);
        notification.setContent(content);
        notification.setIsRead(0);
        notificationMapper.insert(notification);

        // 在线实时推送；离线则仅落库，用户下次打开通知列表可见
        wsHandler.pushNotification(receiverId, notification);
        return notification;
    }

    /**
     * 分页查询用户的通知列表，附带触发行为者用户名/头像（批量填充避免 N+1）。
     */
    public Page<NotificationResponse> listNotifications(Long userId, int pageNum, int pageSize) {
        Page<Notification> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getReceiverId, userId)
               .orderByDesc(Notification::getCreatedAt);
        notificationMapper.selectPage(page, wrapper);
        return toResponsePage(page);
    }

    /**
     * 标记单条通知已读（校验归属）。
     */
    public void markRead(Long userId, Long notificationId) {
        Notification notification = notificationMapper.selectById(notificationId);
        if (notification == null || !notification.getReceiverId().equals(userId)) {
            throw new IllegalArgumentException("通知不存在或无权操作");
        }
        notification.setIsRead(1);
        notificationMapper.updateById(notification);
    }

    /**
     * 标记用户全部通知已读。
     */
    public int markAllRead(Long userId) {
        Notification notification = new Notification();
        notification.setIsRead(1);
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getReceiverId, userId)
               .eq(Notification::getIsRead, 0);
        return notificationMapper.update(notification, wrapper);
    }

    /**
     * 统计用户未读通知数。
     */
    public int getUnreadCount(Long userId) {
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getReceiverId, userId)
               .eq(Notification::getIsRead, 0);
        return Math.toIntExact(notificationMapper.selectCount(wrapper));
    }

    /**
     * 将通知分页转换为带行为者信息的响应分页。
     */
    private Page<NotificationResponse> toResponsePage(Page<Notification> page) {
        List<Notification> records = page.getRecords();
        Page<NotificationResponse> respPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        if (records.isEmpty()) {
            respPage.setRecords(List.of());
            return respPage;
        }
        // 批量取触发行为者信息，避免 N+1（过滤 null actorId，管理员操作无行为者）
        List<Long> actorIds = records.stream()
                .map(Notification::getActorId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        // 整页都是管理员操作（actorId 全为 null）时不能 selectBatchIds(空集合)，
        // 否则 MyBatis-Plus 会拼出 `WHERE id IN ()` 导致 SQL 语法错误；
        // 这里用 Collections.emptyMap()（Map.of() 不接受 null 键，后面 actorMap.get(null) 会 NPE）
        Map<Long, User> actorMap = actorIds.isEmpty()
                ? java.util.Collections.emptyMap()
                : userMapper.selectBatchIds(actorIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity()));

        List<NotificationResponse> list = new ArrayList<>();
        for (Notification n : records) {
            NotificationResponse r = new NotificationResponse();
            r.setId(n.getId());
            r.setReceiverId(n.getReceiverId());
            r.setActorId(n.getActorId());
            r.setType(n.getType());
            r.setVideoId(n.getVideoId());
            r.setContent(n.getContent());
            r.setIsRead(n.getIsRead());
            r.setCreatedAt(n.getCreatedAt());
            User actor = actorMap.get(n.getActorId());
            r.setActorUsername(actor != null ? actor.getUsername() : null);
            r.setActorAvatar(actor != null ? actor.getAvatar() : null);
            list.add(r);
        }
        respPage.setRecords(list);
        return respPage;
    }
}
