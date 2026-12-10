package com.videosite.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 统一 WebSocket 处理器。
 *
 * 采用双 Map 在线路由（参考仿B站项目 chat 模块）：
 * - {@link #userSessions}  userId → 该用户的全部会话，用于定向推送（私信、通知）
 * - {@link #videoRooms}    videoId → 在线 userId 集合，用于弹幕房间广播
 *
 * 消息按 JSON 的 type 字段路由，目前支持：
 * - danmaku      弹幕广播（第九章）
 * - chat         实时私信（第十三章）
 * - notification 消息通知推送（第十三章）
 *
 * 一个用户可能同时开着多个标签页或多个设备，所以 userId 对应的是一个会话集合：
 * 推送时发给该用户的所有连接；某条连接断开不影响其它连接，也不再互相顶掉。
 *
 * 多实例部署时需把 session 管理上移到 Redis / spring-session，单实例下内存态即可。
 */
@Component
public class WsHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(WsHandler.class);

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final com.videosite.service.BanStatusService banStatusService;

    public WsHandler(com.videosite.service.BanStatusService banStatusService) {
        this.banStatusService = banStatusService;
    }

    /** userId → 该用户的全部会话（支持多标签页/多设备同时在线） */
    private static final Map<Long, Set<WebSocketSession>> userSessions = new ConcurrentHashMap<>();

    /** videoId → 该视频房间内在线的 userId 集合 */
    private static final Map<Long, Set<Long>> videoRooms = new ConcurrentHashMap<>();

    /** sessionId → userId，便于连接关闭时反查 */
    private static final Map<String, Long> sessionToUserId = new ConcurrentHashMap<>();

    /**
     * WebSocket 消息信封：type + data。
     */
    @Data
    @AllArgsConstructor
    public static class WsMessage {
        private String type;
        private Object data;
    }

    /**
     * 在线状态通知消息体。
     */
    @Data
    @AllArgsConstructor
    public static class PresenceMessage {
        private Long userId;
        private boolean online;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Map<String, Object> attrs = session.getAttributes();
        Long userId = (Long) attrs.get(WsHandshakeInterceptor.ATTR_USER_ID);
        Long videoId = (Long) attrs.get(WsHandshakeInterceptor.ATTR_VIDEO_ID);
        if (userId == null) {
            closeQuietly(session);
            return;
        }
        // 被封禁用户不能建立实时连接（之前只在 HTTP 请求上拦，已连上的连接一直是漏洞）
        if (banStatusService.isBanned(userId)) {
            log.debug("拒绝 WebSocket 连接：userId={} 已被封禁", userId);
            closeQuietly(session);
            return;
        }

        // 同一用户可以有多条连接：只把新会话加进去，不再关闭其它会话。
        // 之前这里 put 后关旧会话，导致开第二个标签页就把第一个踢下线，两边还会互相重连。
        Set<WebSocketSession> sessions = userSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet());
        boolean firstSession = sessions.isEmpty();
        sessions.add(session);
        sessionToUserId.put(session.getId(), userId);

        // 注册到视频房间（弹幕广播用）；videoId 为空则不入房间
        if (videoId != null) {
            videoRooms.computeIfAbsent(videoId, k -> ConcurrentHashMap.newKeySet()).add(userId);
        }
        log.debug("WebSocket 建立连接: userId={}, videoId={}, sessionId={}", userId, videoId, session.getId());

        // 只在该用户第一条连接建立时广播上线，避免多标签页来回刷在线状态
        if (firstSession) {
            broadcastPresence(userId, true);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = sessionToUserId.remove(session.getId());
        if (userId == null) {
            return;
        }
        Set<WebSocketSession> sessions = userSessions.get(userId);
        if (sessions == null) {
            return;
        }
        sessions.remove(session);
        log.debug("WebSocket 关闭连接: userId={}, sessionId={}", userId, session.getId());

        // 该用户所有连接都断了才算离线
        if (sessions.isEmpty()) {
            userSessions.remove(userId, sessions);
            videoRooms.values().forEach(members -> members.remove(userId));
            broadcastPresence(userId, false);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        // 弹幕走 HTTP 发送并触发广播，WebSocket 目前只负责接收。
        // 这里预留解析入口，方便以后客户端经 WS 主动发消息（例如正在输入提示）。
        String payload = message.getPayload();
        WsMessage wsMessage = objectMapper.readValue(payload, WsMessage.class);
        log.debug("收到 WebSocket 消息: type={}", wsMessage.getType());
    }

    /**
     * 主动断开某用户的全部实时连接（管理员封禁/删除用户时调用）。
     *
     * @param userId 用户 ID
     */
    public void disconnectUser(Long userId) {
        Set<WebSocketSession> sessions = userSessions.remove(userId);
        if (sessions == null) {
            return;
        }
        for (WebSocketSession session : sessions) {
            sessionToUserId.remove(session.getId());
            closeQuietly(session);
        }
        videoRooms.values().forEach(members -> members.remove(userId));
        broadcastPresence(userId, false);
    }

    /**
     * 向指定视频房间广播弹幕，排除发送者本人（避免重复渲染）。
     *
     * @param videoId       视频 ID
     * @param danmaku       弹幕数据
     * @param excludeUserId 发送者 ID（不推送给发送者）
     */
    public void broadcastToVideoRoom(Long videoId, Object danmaku, Long excludeUserId) {
        Set<Long> members = videoRooms.get(videoId);
        if (members == null || members.isEmpty()) {
            return;
        }
        String json = toJson(new WsMessage("danmaku", danmaku));
        for (Long memberId : members) {
            if (excludeUserId != null && memberId.equals(excludeUserId)) {
                continue;
            }
            for (WebSocketSession target : sessionsOf(memberId)) {
                sendQuietly(target, json);
            }
        }
    }

    /**
     * 向指定用户推送私信（第十三章实时聊天使用）。
     * 用户有多个连接（多标签页）时，每条连接都会收到，任一连接在线即算送达。
     *
     * @param userId 接收者 ID
     * @param data   私信数据
     * @return 是否至少有一条连接在线并推送成功
     */
    public boolean pushToUser(Long userId, Object data) {
        String json = toJson(new WsMessage("chat", data));
        boolean delivered = false;
        for (WebSocketSession target : sessionsOf(userId)) {
            if (target.isOpen()) {
                delivered = true;
            }
            sendQuietly(target, json);
        }
        return delivered;
    }

    /**
     * 向指定用户推送消息通知（第十三章使用），多标签页时每个连接都收到。
     */
    public void pushNotification(Long userId, Object notification) {
        String json = toJson(new WsMessage("notification", notification));
        for (WebSocketSession target : sessionsOf(userId)) {
            sendQuietly(target, json);
        }
    }

    /**
     * 返回在线统计，便于排查。
     */
    public Map<String, Integer> getOnlineStats() {
        Map<String, Integer> stats = new HashMap<>();
        stats.put("onlineUsers", userSessions.size());
        stats.put("totalRooms", videoRooms.size());
        int totalMembers = 0;
        for (Set<Long> members : videoRooms.values()) {
            totalMembers += members.size();
        }
        stats.put("totalRoomMembers", totalMembers);
        return stats;
    }

    /**
     * 检查用户是否在线（至少有一条活跃的 WebSocket 连接）。
     *
     * @param userId 用户 ID
     * @return 是否在线
     */
    public boolean isOnline(Long userId) {
        for (WebSocketSession session : sessionsOf(userId)) {
            if (session.isOpen()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 广播在线状态变化给所有在线用户（每个用户的每条连接都收到）。
     *
     * @param userId 状态变化的用户 ID
     * @param online 是否上线
     */
    public void broadcastPresence(Long userId, boolean online) {
        String json = toJson(new WsMessage("presence", new PresenceMessage(userId, online)));
        for (Map.Entry<Long, Set<WebSocketSession>> entry : userSessions.entrySet()) {
            if (entry.getKey().equals(userId)) {
                continue;
            }
            for (WebSocketSession target : entry.getValue()) {
                sendQuietly(target, json);
            }
        }
    }

    /**
     * 取某个用户当前的所有会话（不存在时返回空集合，调用方无需判空）。
     */
    private Set<WebSocketSession> sessionsOf(Long userId) {
        Set<WebSocketSession> sessions = userSessions.get(userId);
        return sessions == null ? Collections.emptySet() : sessions;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (IOException e) {
            log.error("WebSocket 消息序列化失败", e);
            return "{}";
        }
    }

    private void sendQuietly(WebSocketSession session, String json) {
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException e) {
            log.warn("WebSocket 发送失败: sessionId={}", session.getId(), e);
        }
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            session.close();
        } catch (IOException ignored) {
            // 忽略关闭异常
        }
    }

    // 供测试重置静态状态
    static void reset() {
        userSessions.clear();
        videoRooms.clear();
        sessionToUserId.clear();
    }
}