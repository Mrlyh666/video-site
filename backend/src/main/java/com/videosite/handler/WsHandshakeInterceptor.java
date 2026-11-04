package com.videosite.handler;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WebSocket 握手拦截器。
 * 从连接 URL 的查询参数中提取 userId 与 videoId，存入 session 属性，
 * 供 WsHandler 在连接建立时完成在线路由注册。
 *
 * 连接格式：ws://host/ws?userId=1&videoId=2
 *
 * 注意：userId 由前端传入，学习项目信任客户端；生产环境应校验 JWT。
 */
@Component
public class WsHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "userId";
    public static final String ATTR_VIDEO_ID = "videoId";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String query = request.getURI().getQuery();
        if (query == null) {
            return false;
        }
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            switch (kv[0]) {
                case "userId" -> attributes.put(ATTR_USER_ID, parseLong(kv[1]));
                case "videoId" -> attributes.put(ATTR_VIDEO_ID, parseLong(kv[1]));
            }
        }
        // 没有 userId 则拒绝握手
        return attributes.get(ATTR_USER_ID) != null;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 握手后无需处理
    }

    private Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
