package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.AdminLoginRequest;
import com.videosite.dto.AdminLoginResponse;
import com.videosite.dto.AdminStatsResponse;
import com.videosite.dto.HideVideoRequest;
import com.videosite.dto.VideoBatchReviewRequest;
import com.videosite.entity.Comment;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.service.AdminService;
import com.videosite.service.PreviewTicketService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理员后台 API 控制器。
 * /api/admin/** 路由需要 ROLE_ADMIN 权限（SecurityConfig 中配置）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;
    private final PreviewTicketService previewTicketService;

    public AdminController(AdminService adminService, PreviewTicketService previewTicketService) {
        this.adminService = adminService;
        this.previewTicketService = previewTicketService;
    }

    /**
     * 管理员登录（不需要认证）。
     */
    @PostMapping("/login")
    public Result<AdminLoginResponse> login(@RequestBody AdminLoginRequest request) {
        return Result.success(adminService.login(request));
    }

    /**
     * 重建 AI 向量索引（第二十四章）：把已通过审核的视频重新向量化。
     * AI 未配置时返回 0（不报错）。
     */
    @PostMapping("/ai/index")
    public Result<Integer> reindexAi() {
        return Result.success(adminService.reindexVideoEmbeddings());
    }

    /**
     * 数据统计（D）。
     */
    @GetMapping("/stats")
    public Result<AdminStatsResponse> stats() {
        return Result.success(adminService.getStats());
    }

    /**
     * 用户管理 - 列表（A）。
     */
    @GetMapping("/users")
    public Result<Page<User>> listUsers(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer isBanned,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(adminService.listUsers(keyword, isBanned, pageNum, pageSize));
    }

    /**
     * 用户管理 - 封禁（A）。
     */
    @PutMapping("/users/{id}/ban")
    public Result<Void> banUser(@PathVariable Long id) {
        adminService.banUser(id);
        return Result.success();
    }

    /**
     * 用户管理 - 解封（A）。
     */
    @PutMapping("/users/{id}/unban")
    public Result<Void> unbanUser(@PathVariable Long id) {
        adminService.unbanUser(id);
        return Result.success();
    }

    /**
     * 用户管理 - 删除（A）。
     */
    @DeleteMapping("/users/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        adminService.deleteUser(id);
        return Result.success();
    }

    /**
     * 视频管理 - 列表（B）。
     * 支持标题关键词、上传者用户名、状态（isHidden）筛选与排序（sortBy）。
     */
    @GetMapping("/videos")
    public Result<Page<Video>> listVideos(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String uploaderKeyword,
            @RequestParam(required = false) Integer isHidden,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) String sortBy,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(adminService.listVideos(keyword, uploaderKeyword, isHidden, reviewStatus, sortBy, pageNum, pageSize));
    }

    /**
     * 视频管理 - 详情（B）。返回完整视频信息（含已下架视频），不递增播放量。
     */
    @GetMapping("/videos/{id}")
    public Result<Video> videoDetail(@PathVariable Long id) {
        return Result.success(adminService.getVideoDetail(id));
    }

    /**
     * 视频管理 - 审核预览凭证。签发 5 分钟有效的播放地址，让审核员能在详情弹窗里直接看视频
     * （浏览器的 &lt;video src&gt; 带不了 JWT，待审视频的公开流接口也不放行）。
     *
     * @param id 视频 ID
     * @return { url: 带凭证的播放地址, expiresIn: 有效秒数 }
     */
    @PostMapping("/videos/{id}/preview-ticket")
    public Result<Map<String, Object>> previewTicket(@PathVariable Long id) {
        String ticket = previewTicketService.issueForAdmin(id);
        return Result.success(Map.of(
                "url", "/api/videos/" + id + "/stream?ticket=" + ticket,
                "ticket", ticket,
                "expiresIn", (int) PreviewTicketService.TTL_MINUTES * 60));
    }

    /**
     * 视频管理 - 删除（B）。
     */
    @DeleteMapping("/videos/{id}")
    public Result<Void> deleteVideo(@PathVariable Long id) {
        adminService.deleteVideo(id);
        return Result.success();
    }

    /**
     * 视频管理 - 下架（B）。标记 is_hidden=1，保存下架原因，通知上传者。
     */
    @PutMapping("/videos/{id}/hide")
    public Result<Void> hideVideo(@PathVariable Long id, @RequestBody(required = false) HideVideoRequest request) {
        adminService.hideVideo(id, request != null ? request.getReason() : null);
        return Result.success();
    }

    /**
     * 视频管理 - 上架（B）。标记 is_hidden=0，恢复可见。
     */
    @PutMapping("/videos/{id}/unhide")
    public Result<Void> unhideVideo(@PathVariable Long id) {
        adminService.unhideVideo(id);
        return Result.success();
    }

    /**
     * 视频管理 - 审核通过（B）。标记 APPROVED，通知作者。
     */
    @PutMapping("/videos/{id}/approve")
    public Result<Void> approveVideo(@PathVariable Long id) {
        adminService.approveVideo(id, currentAdminId());
        return Result.success();
    }

    /**
     * 视频管理 - 批量审核通过（B）。只处理待审核的视频，返回实际通过数量。
     */
    @PutMapping("/videos/approve-batch")
    public Result<Integer> approveVideos(@RequestBody VideoBatchReviewRequest request) {
        int approved = adminService.approveVideos(request != null ? request.getVideoIds() : null, currentAdminId());
        return Result.success(approved);
    }

    /**
     * 视频管理 - 审核驳回（B）。标记 REJECTED，保存驳回原因并通知作者。
     */
    @PutMapping("/videos/{id}/reject")
    public Result<Void> rejectVideo(@PathVariable Long id, @RequestBody(required = false) HideVideoRequest request) {
        adminService.rejectVideo(id, request != null ? request.getReason() : null, currentAdminId());
        return Result.success();
    }

    /** 当前登录管理员 ID（JWT 过滤器把管理员 ID 放进 principal）；拿不到返回 null。 */
    private Long currentAdminId() {
        var authentication = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Long adminId)) {
            return null;
        }
        return adminId;
    }

    /**
     * 评论管理 - 列表（C）。
     */
    @GetMapping("/comments")
    public Result<Page<Comment>> listComments(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(adminService.listComments(keyword, pageNum, pageSize));
    }

    /**
     * 评论管理 - 删除（C）。
     */
    @DeleteMapping("/comments/{id}")
    public Result<Void> deleteComment(@PathVariable Long id) {
        adminService.deleteComment(id);
        return Result.success();
    }
}
