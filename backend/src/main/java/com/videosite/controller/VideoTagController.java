package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.service.VideoTagService;
import org.springframework.security.core.Authentication;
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
 * 单个视频的标签读写（ch27）。
 * <p>
 * 读：登录即可看（详情页回显）；写：只有视频作者能改，越权统一返回
 * {@code 视频不存在或无权操作}（不区分"不存在"和"不是你的"，避免探测）。
 */
@RestController
@RequestMapping("/api/videos/tags")
public class VideoTagController {

    private final VideoTagService videoTagService;

    public VideoTagController(VideoTagService videoTagService) {
        this.videoTagService = videoTagService;
    }

    /** 某个视频的标签名列表（按展示顺序） */
    @GetMapping("/{videoId}")
    public Result<List<String>> list(@PathVariable Long videoId) {
        return Result.success(videoTagService.listTagNames(videoId));
    }

    /**
     * 覆盖式保存某个视频的标签（投稿编辑 / 上传后补标签）。
     * body: {@code {"tags": ["前端", "算法"]}}
     */
    @PostMapping("/{videoId}")
    public Result<List<String>> save(@PathVariable Long videoId,
                                     @RequestBody(required = false) Map<String, List<String>> body) {
        Long userId = currentUserId();
        if (userId == null || !videoTagService.isVideoOwner(videoId, userId)) {
            return Result.error("视频不存在或无权操作");
        }
        if (body == null || !body.containsKey("tags")) {
            return Result.error("缺少 tags 字段（传空数组表示清空标签）");
        }
        List<String> tags = body.get("tags");
        try {
            videoTagService.replaceTags(videoId, tags);
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
        return Result.success(videoTagService.listTagNames(videoId));
    }

    private Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Long userId)) {
            return null;
        }
        return userId;
    }
}
