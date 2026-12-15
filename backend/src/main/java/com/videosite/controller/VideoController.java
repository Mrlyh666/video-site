package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.AiSuggestRequest;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.service.PreviewTicketService;
import com.videosite.service.VideoService;
import com.videosite.service.ai.AiSuggestService;
import com.videosite.service.ai.AiUnavailableException;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("/api/videos")
public class VideoController {

    /** 搜索结果支持的排序方式：综合（相关性）/ 最新发布 / 最多播放 */
    private static final Set<String> SEARCH_SORTS = Set.of("relevance", "latest", "views");

    /** 首页列表支持的排序方式：最新 / 最多播放 / 点赞最多 / 累计热度 / 时长 / 随机。
     *  与前端 Home.vue 弹窗里的可选项保持一致；未知值回落到 latest，避免旧标签把页面打挂。 */
    private static final Set<String> LIST_SORTS = Set.of("latest", "views", "likes", "hot", "duration", "random");

    private final VideoService videoService;
    private final PreviewTicketService previewTicketService;
    private final AiSuggestService aiSuggestService;

    public VideoController(VideoService videoService, PreviewTicketService previewTicketService,
                           AiSuggestService aiSuggestService) {
        this.videoService = videoService;
        this.previewTicketService = previewTicketService;
        this.aiSuggestService = aiSuggestService;
    }

    @GetMapping
    public Result<Page<VideoListResponse>> list(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
            @RequestParam(value = "sortBy", defaultValue = "latest") String sortBy,
            @RequestParam(value = "tag", required = false) String tag
    ) {
        // 排序白名单：不在白名单内的（比如本地残留的旧值）按最新处理，不报错
        String effectiveSort = LIST_SORTS.contains(sortBy) ? sortBy : "latest";
        Page<VideoListResponse> page = videoService.getVideoList(pageNum, pageSize, effectiveSort, tag);
        return Result.success(page);
    }

    @GetMapping("/search")
    public Result<Page<VideoListResponse>> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(defaultValue = "relevance") String sortBy
    ) {
        if (keyword.trim().length() > 100) {
            return Result.error(400, "搜索关键词过长，最多100字符");
        }
        // 排序方式走白名单，避免把参数原样带进 ORDER BY
        if (!SEARCH_SORTS.contains(sortBy)) {
            return Result.error(400, "不支持的排序方式：" + sortBy);
        }
        return Result.success(videoService.searchVideos(keyword, pageNum, pageSize, sortBy));
    }

    /**
     * 语义搜索（第二十四章）：向量路 + 关键词路 RRF 融合；AI 不可用时自动退回关键词检索。
     */
    @GetMapping("/ai-search")
    public Result<Page<VideoListResponse>> aiSearch(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize
    ) {
        if (keyword.trim().length() > 100) {
            return Result.error(400, "搜索关键词过长，最多100字符");
        }
        return Result.success(videoService.aiSearch(keyword, pageNum, pageSize));
    }

    @GetMapping("/recommendations")
    public Result<RecommendResponse> recommendations() {
        return Result.success(videoService.getRecommendations());
    }

    /**
     * 上传页「AI 建议」：根据标题/简介给出建议标签与建议简介（只返回建议，不落库）。
     * AI 未配置或调用失败时返回空建议 + available=false，前端静默隐藏，不影响上传。
     */
    @PostMapping("/ai-suggest")
    public Result<Map<String, Object>> aiSuggest(@Valid @RequestBody AiSuggestRequest request) {
        Map<String, Object> data = new HashMap<>();
        try {
            AiSuggestService.Suggestion suggestion =
                    aiSuggestService.suggest(request.getTitle(), request.getDescription());
            data.put("suggestedTags", suggestion.tags());
            data.put("suggestedDescription", suggestion.description());
            data.put("available", true);
        } catch (AiUnavailableException e) {
            log.warn("AI 建议不可用，降级为空建议：{}", e.getMessage());
            data.put("suggestedTags", List.of());
            data.put("suggestedDescription", "");
            data.put("available", false);
        }
        return Result.success(data);
    }

    @GetMapping("/{id}")
    public Result<VideoDetailResponse> detail(@PathVariable Long id) {
        VideoDetailResponse detail = videoService.getVideoDetail(id, currentUserId());
        if (detail == null) {
            return Result.error("视频不存在");
        }
        return Result.success(detail);
    }

    /** 当前登录用户 ID；匿名访问返回 null（详情接口允许未登录访问）。 */
    private Long currentUserId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Long userId)) {
            return null;
        }
        return userId;
    }

    @GetMapping("/{id}/stream")
    public ResponseEntity<Resource> stream(@PathVariable Long id,
                                           @RequestParam(value = "ticket", required = false) String ticket) {
        Resource resource;
        if (ticket != null && !ticket.isBlank()) {
            // 预览凭证：管理员审核 / 作者自检，忽略审核状态（凭证由后端签发，5 分钟有效）
            Long ticketVideoId = previewTicketService.resolve(ticket);
            resource = id.equals(ticketVideoId) ? videoService.getVideoStreamResourceForPreview(id) : null;
        } else {
            resource = videoService.getVideoStreamResource(id);
        }
        if (resource == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("video/mp4"))
                .body(resource);
    }

    /**
     * 预览自己的视频（待审核 / 已驳回 / 已下架都能看），签发 5 分钟有效的播放凭证。
     * <p>
     * 为什么不直接给 JWT：浏览器 &lt;video src&gt; 不会带 Authorization 头，只能靠凭证放行。
     *
     * @param id 视频 ID
     * @return { url: 带凭证的播放地址, expiresIn: 有效秒数 }
     */
    @PostMapping("/{id}/preview-ticket")
    public Result<Map<String, Object>> previewTicket(@PathVariable Long id) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        String ticket = previewTicketService.issueForOwner(id, userId);
        return Result.success(Map.of(
                "url", "/api/videos/" + id + "/stream?ticket=" + ticket,
                "ticket", ticket,
                "expiresIn", (int) PreviewTicketService.TTL_MINUTES * 60));
    }

    /**
     * 撤下视频（软删除）。仅上传者本人可操作。
     *
     * @param id 视频 ID
     * @return Result<Void>，成功返回 200，失败返回错误信息
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        videoService.deleteVideo(id, userId);
        return Result.success();
    }

    /**
     * 重新提交审核：作者把自己被驳回的视频重新送审（REJECTED → PENDING）。
     *
     * @param id 视频 ID
     * @return Result<Void>，成功返回 200
     */
    @PostMapping("/{id}/resubmit")
    public Result<Void> resubmit(@PathVariable Long id) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        videoService.resubmitVideo(id, userId);
        return Result.success();
    }

    /**
     * ch29：切换视频可见性（PUBLIC ↔ PRIVATE），仅作者可操作。
     * <p>
     * 非作者/不存在统一返回「视频不存在」，与详情接口同契约（防探测）。
     *
     * @param id   视频 ID
     * @param body {"visibility": "PUBLIC" | "PRIVATE"}
     * @return Result<Void>，成功返回 200，失败返回错误信息
     */
    @PostMapping("/{id}/visibility")
    public Result<Void> flipVisibility(@PathVariable Long id, @RequestBody Map<String, String> body) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        try {
            videoService.flipVisibility(id, userId, body.get("visibility"));
            return Result.success();
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }
}
