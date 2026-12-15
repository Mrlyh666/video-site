package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.DanmakuRequest;
import com.videosite.dto.DanmakuResponse;
import com.videosite.entity.Danmaku;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 弹幕服务。
 * 负责弹幕的发送（落库）与按视频拉取（按时间偏移升序，便于播放器同步渲染）。
 * 实时弹幕的 WebSocket 广播由 WsHandler 在发送成功后触发。
 */
@Service
public class DanmakuService {

    private static final String DEFAULT_TYPE = "scroll";
    private static final String DEFAULT_COLOR = "#ffffff";

    private final DanmakuMapper danmakuMapper;
    private final VideoMapper videoMapper;
    private final UserMapper userMapper;

    public DanmakuService(DanmakuMapper danmakuMapper, VideoMapper videoMapper, UserMapper userMapper) {
        this.danmakuMapper = danmakuMapper;
        this.videoMapper = videoMapper;
        this.userMapper = userMapper;
    }

    /**
     * 发送一条弹幕。
     *
     * @param request 弹幕请求（videoId、content、timeOffset 等）
     * @param userId  发送者 ID（来自安全上下文）
     * @return 已落库的弹幕响应（含发送者信息），供 WebSocket 广播使用
     * @throws IllegalArgumentException 视频不存在或内容为空
     */
    public DanmakuResponse sendDanmaku(DanmakuRequest request, Long userId) {
        // 1. 校验视频可发弹幕：不存在、已删除、已下架、未过审的视频都不接受
        Video video = videoMapper.selectById(request.getVideoId());
        if (video == null) {
            throw new IllegalArgumentException("视频不存在");
        }
        if ((video.getIsHidden() != null && video.getIsHidden() == 1)
                || !ReviewStatus.isPublic(video.getReviewStatus())
                || Visibility.PRIVATE.equals(video.getVisibility())) {
            throw new IllegalArgumentException("视频已下架或未通过审核，无法发送弹幕");
        }

        // 2. 填充默认值
        String type = request.getType() == null || request.getType().isBlank() ? DEFAULT_TYPE : request.getType();
        String color = request.getColor() == null || request.getColor().isBlank() ? DEFAULT_COLOR : request.getColor();
        int timeOffset = request.getTimeOffset() == null ? 0 : request.getTimeOffset();

        // 3. 组装实体并落库
        Danmaku danmaku = new Danmaku();
        danmaku.setVideoId(request.getVideoId());
        danmaku.setUserId(userId);
        danmaku.setContent(request.getContent());
        danmaku.setTimeOffset(timeOffset);
        danmaku.setType(type);
        danmaku.setColor(color);
        danmakuMapper.insert(danmaku);

        // 4. 填充发送者信息
        DanmakuResponse response = DanmakuResponse.from(danmaku);
        User sender = userMapper.selectById(userId);
        if (sender != null) {
            response.setUsername(sender.getUsername());
            response.setAvatar(sender.getAvatar());
        }
        return response;
    }

    /**
     * 获取指定视频的全部弹幕，按时间偏移升序排列，便于播放器按 currentTime 同步渲染。
     *
     * @param videoId 视频 ID
     * @return 弹幕列表（含发送者信息）
     */
    public List<DanmakuResponse> getDanmakuByVideo(Long videoId) {
        LambdaQueryWrapper<Danmaku> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Danmaku::getVideoId, videoId)
               // 因作者被封禁而隐藏的弹幕（hidden_by_ban=1）不展示
               .ne(Danmaku::getHiddenByBan, 1)
               .orderByAsc(Danmaku::getTimeOffset);
        List<Danmaku> danmakus = danmakuMapper.selectList(wrapper);

        List<DanmakuResponse> responses = new ArrayList<>();
        for (Danmaku danmaku : danmakus) {
            DanmakuResponse resp = DanmakuResponse.from(danmaku);
            User sender = userMapper.selectById(danmaku.getUserId());
            if (sender != null) {
                resp.setUsername(sender.getUsername());
                resp.setAvatar(sender.getAvatar());
            }
            responses.add(resp);
        }
        return responses;
    }
}
