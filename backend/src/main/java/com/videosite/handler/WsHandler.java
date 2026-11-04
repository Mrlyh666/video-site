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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 统一 WebSocket 处理器。
 *
 * 采用双 Map 在线路由（参考仿B站项目 chat 模块）：
 * - {@link #userIdToSession}  userId → 会话，用于定向推送（私信、通知）
 * - {@link #videoRooms}       videoId → 在线 userId 集合，用于弹幕房间广播
 *
 * 消息按 JSON 的 type 字段路由，目前支持：
 * - danmaku    弹幕广播（第九章）
 * - chat       实时私信（第十三章）
 * - notification 消息通知推送（第十三章）
 *
 * 多实例部署时需将 session 管理上移到 Redis / spring-session，单实例下内存态即可。
 */
@Component
public class WsHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(WsHandler.class);

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** userId → 当前会话（同一用户只保留最新会话） */
    private static final Map<Long, WebSocketSession> userIdToSession = new ConcurrentHashMap<>();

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

        // 同一用户重连：关闭旧会话，避免脏连接
        WebSocketSession old = userIdToSession.put(userId, session);
        if (old != null && !old.getId().equals(session.getId())) {
            closeQuietly(old);
        }
        sessionToUserId.put(session.getId(), userId);

        // 注册到视频房间（弹幕广播用）；videoId 为空则不入房间
        if (videoId != null) {
            videoRooms.computeIfAbsent(videoId, k -> ConcurrentHashMap.newKeySet()).add(userId);
        }
        log.debug("WebSocket 建立连接: userId={}, videoId={}, sessionId={}", userId, videoId, session.getId());

        // 广播在线状态：通知所有在线用户该用户已上线
        broadcastPresence(userId, true);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = sessionToUserId.remove(session.getId());
        if (userId == null) {
            return;
        }
        userIdToSession.remove(userId, session);
        // 从所有房间移除
        videoRooms.values().forEach(members -> members.remove(userId));
        log.debug("WebSocket 关闭连接: userId={}, sessionId={}", userId, session.getId());

        // 广播在线状态：通知所有在线用户该用户已离线
        broadcastPresence(userId, false);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        // 目前弹幕经 HTTP 发送并触发广播，WebSocket 仅接收。
        // 预留 handleTextMessage 用于未来客户端经 WS 主动发送（私信等）。
        // 解析 type 后路由，目前无需处理。
        String payload = message.getPayload();
        WsMessage wsMessage = objectMapper.readValue(payload, WsMessage.class);
        log.debug("收到 WebSocket 消息: type={}", wsMessage.getType());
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
            WebSocketSession target = userIdToSession.get(memberId);
            sendQuietly(target, json);
        }
    }

    /**
     * 向指定用户推送私信（第十三章实时聊天使用）。用户在线则直推，离线由调用方落库。
     *
     * @param userId 接收者 ID
     * @param data   私信数据
     * @return 是否在线并推送成功
     */
    public boolean pushToUser(Long userId, Object data) {
        WebSocketSession session = userIdToSession.get(userId);
        if (session == null || !session.isOpen()) {
            return false;
        }
        sendQuietly(session, toJson(new WsMessage("chat", data)));
        return true;
    }

    /**
     * 向指定用户推送消息通知（第十三章使用）。
     */
    public void pushNotification(Long userId, Object notification) {
        WebSocketSession session = userIdToSession.get(userId);
        if (session == null || !session.isOpen()) {
            return;
        }
        sendQuietly(session, toJson(new WsMessage("notification", notification)));
    }

    /**
     * 返回在线统计，便于排查。
     */
    public Map<String, Integer> getOnlineStats() {
        Map<String, Integer> stats = new HashMap<>();
        stats.put("onlineUsers", userIdToSession.size());
        stats.put("totalRooms", videoRooms.size());
        int totalMembers = 0;
        for (Set<Long> members : videoRooms.values()) {
            totalMembers += members.size();
        }
        stats.put("totalRoomMembers", totalMembers);
        return stats;
    }

    /**
     * 检查用户是否在线（有活跃的 WebSocket 连接）。
     *
     * @param userId 用户 ID
     * @return 是否在线
     */
    public boolean isOnline(Long userId) {
        WebSocketSession session = userIdToSession.get(userId);
        return session != null && session.isOpen();
    }

    /**
     * 广播在线状态变化给所有在线用户。
     *
     * @param userId 状态变化的用户 ID
     * @param online 是否上线
     */
    public void broadcastPresence(Long userId, boolean online) {
        String json = toJson(new WsMessage("presence", new PresenceMessage(userId, online)));
        for (Long onlineUserId : userIdToSession.keySet()) {
            if (onlineUserId.equals(userId)) continue;
            WebSocketSession target = userIdToSession.get(onlineUserId);
            sendQuietly(target, json);
        }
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
        userIdToSession.clear();
        videoRooms.clear();
        sessionToUserId.clear();
    }
}
