package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.DanmakuRequest;
import com.videosite.dto.DanmakuResponse;
import com.videosite.service.DanmakuService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 弹幕接口。
 * 发送弹幕后通过 WebSocket 向该视频的在线房间实时广播（见 WsHandler）。
 */
@RestController
@RequestMapping("/api/danmaku")
public class DanmakuController {

    private final DanmakuService danmakuService;
    private final com.videosite.handler.WsHandler wsHandler;

    public DanmakuController(DanmakuService danmakuService, com.videosite.handler.WsHandler wsHandler) {
        this.danmakuService = danmakuService;
        this.wsHandler = wsHandler;
    }

    /**
     * 发送弹幕。发送成功后通过 WebSocket 向该视频房间广播，所有在线观众即时看到。
     */
    @PostMapping
    public Result<DanmakuResponse> send(@Valid @RequestBody DanmakuRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        DanmakuResponse response = danmakuService.sendDanmaku(request, userId);
        // 实时广播给同一视频房间的在线观众（排除发送者本人，避免重复渲染）
        wsHandler.broadcastToVideoRoom(request.getVideoId(), response, userId);
        return Result.success(response);
    }

    /**
     * 获取视频的全部弹幕（按时间偏移升序），用于播放器历史弹幕加载。
     */
    @GetMapping("/video/{videoId}")
    public Result<List<DanmakuResponse>> getByVideo(@PathVariable Long videoId) {
        return Result.success(danmakuService.getDanmakuByVideo(videoId));
    }

    /**
     * 测试用：返回在线房间统计，便于排查 WebSocket 连接状态。
     */
    @GetMapping("/online-stats")
    public Result<Map<String, Integer>> onlineStats() {
        return Result.success(wsHandler.getOnlineStats());
    }
}
