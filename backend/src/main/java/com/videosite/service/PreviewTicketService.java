package com.videosite.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.videosite.entity.Video;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 播放凭证（ticket）：给「还没公开」的视频签发短期播放地址。
 * <p>
 * 为什么不直接用 JWT：浏览器的 &lt;video src&gt; 不会带 Authorization 头。
 * 又不能让 /api/videos/{id}/stream 对所有人和所有状态放开（那审核就形同虚设），
 * 所以后端签发一个 5 分钟有效、绑定 videoId 的随机串，视频流接口凭它放行。
 * <p>
 * 使用方：管理员在后台审核待审视频、作者预览自己待审/被驳回的视频。
 */
@Service
public class PreviewTicketService {

    /** 凭证有效期（分钟）：够看完一条视频的开始部分，又不至于长期可分享。 */
    public static final long TTL_MINUTES = 5;

    private final VideoMapper videoMapper;
    private final Cache<String, Long> tickets = Caffeine.newBuilder()
            .expireAfterWrite(TTL_MINUTES, TimeUnit.MINUTES)
            .maximumSize(10_000)
            .build();

    public PreviewTicketService(VideoMapper videoMapper) {
        this.videoMapper = videoMapper;
    }

    /**
     * 作者预览自己的视频（待审核 / 已驳回 / 已下架都能看）。
     *
     * @param videoId     视频 ID
     * @param requesterId 当前登录用户 ID
     * @return 播放凭证
     */
    public String issueForOwner(Long videoId, Long requesterId) {
        Video video = requireVideo(videoId);
        if (requesterId == null || !requesterId.equals(video.getUploaderId())) {
            throw new IllegalArgumentException("只能预览自己上传的视频");
        }
        return issue(videoId);
    }

    /**
     * 管理员审核预览（任意未删除的视频）。
     *
     * @param videoId 视频 ID
     * @return 播放凭证
     */
    public String issueForAdmin(Long videoId) {
        requireVideo(videoId);
        return issue(videoId);
    }

    /**
     * 校验凭证，返回绑定的视频 ID；无效或过期返回 null。
     *
     * @param ticket 凭证
     * @return 视频 ID 或 null
     */
    public Long resolve(String ticket) {
        if (ticket == null || ticket.isBlank()) {
            return null;
        }
        return tickets.getIfPresent(ticket);
    }

    private String issue(Long videoId) {
        String ticket = UUID.randomUUID().toString().replace("-", "");
        tickets.put(ticket, videoId);
        return ticket;
    }

    private Video requireVideo(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        return video;
    }
}