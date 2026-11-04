package com.videosite.config;

import com.videosite.handler.WsHandler;
import com.videosite.handler.WsHandshakeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 配置。
 * 注册统一处理器 WsHandler，路径 /ws，允许跨域，附带握手拦截器提取 userId/videoId。
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final WsHandler wsHandler;
    private final WsHandshakeInterceptor wsHandshakeInterceptor;

    public WebSocketConfig(WsHandler wsHandler, WsHandshakeInterceptor wsHandshakeInterceptor) {
        this.wsHandler = wsHandler;
        this.wsHandshakeInterceptor = wsHandshakeInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(wsHandler, "/ws")
                .addInterceptors(wsHandshakeInterceptor)
                .setAllowedOriginPatterns("*");
    }
}
