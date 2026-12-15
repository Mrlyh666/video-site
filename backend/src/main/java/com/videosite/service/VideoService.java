package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CollectionResponse;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollection;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectionMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.service.ai.AiAuditService;
import com.videosite.service.ai.HybridRanker;
import com.videosite.service.ai.VideoEmbeddingService;
import com.videosite.service.VideoTagService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "avi", "mov", "mkv", "webm");
    private static final Logger log = LoggerFactory.getLogger(VideoService.class);
    /** 语义检索参与融合的候选条数（每路）。 */
    private static final int SEMANTIC_CANDIDATES = 200;

    private final VideoMapper videoMapper;
    private final VideoCollectionMapper videoCollectionMapper;
    private final UserMapper userMapper;
    private final CollectionService collectionService;
    private final VideoMetadataService videoMetadataService;
    private final AiAuditService aiAuditService;
    private final String uploadPath;
    private final CacheManager cacheManager;
    private final HybridRanker hybridRanker = new HybridRanker();

    /**
     * 语义检索服务：仅在 AI 配置齐全时有用；未装配（如单测）时为 null，aiSearch 自动退回关键词检索。
     */
    @Autowired(required = false)
    private VideoEmbeddingService videoEmbeddingService;

    /**
     * ch27：视频标签服务，best-effort 持久化上传选择的标签（未装配时跳过，不影响上传）。
     */
    @Autowired(required = false)
    private VideoTagService videoTagService;

    public VideoService(VideoMapper videoMapper, UserMapper userMapper, CollectionService collectionService,
                        VideoMetadataService videoMetadataService,
                        @Value("${video.upload-path:uploads/videos/}") String uploadPath,
                        CacheManager cacheManager,
                        AiAuditService aiAuditService,
                        VideoCollectionMapper videoCollectionMapper) {
        this.videoMapper = videoMapper;
        this.videoCollectionMapper = videoCollectionMapper;
        this.userMapper = userMapper;
        this.collectionService = collectionService;
        this.videoMetadataService = videoMetadataService;
        this.uploadPath = uploadPath;
        this.cacheManager = cacheManager;
        this.aiAuditService = aiAuditService;
    }

    /**
     * 将已合并的视频文件完成入库（第十一章：分片上传合并流程复用）。
     * 校验扩展名 → 生成唯一文件名并移动到存储目录 → 插入 Video 实体 → 触发缩略图/时长回填
     * → 合集归属校验 → 清除推荐缓存 → 触发 AI 审核提示。
     * 替代旧的单文件 uploadVideo，由 ChunkedUploadService.merge 调用。
     * <p>
     * <b>事务与 AI 调度</b>：本方法<b>没有</b> {@code @Transactional}（上传路径不加事务是既定决策，
     * 避免把文件移动/大事务绑在一起）。因此 AI 审核提示是<b>best-effort</b>：排在时长回填触发、
     * 合集归属校验（会抛错）之后，任何前置步骤失败都不会白烧一次模型；调度本身异步且吞异常，
     * 不影响上传结果、也不会回滚已入库的视频。合集校验失败时视频已入库（无事务的既有语义），
     * 但不会触发 AI 分析。
     *
     * @param mergedFile       已合并的临时视频文件路径
     * @param originalFilename 原始文件名（用于推导扩展名）
     * @param title            视频标题
     * @param description      视频简介（可选）
     * @param uploaderId       上传者 ID
     * @param collectionId     所属合集 ID（可空）
     * @param tags             上传时选择的视频标签（可空，不传则不持久化标签）
     * @param visibility       可见性：PUBLIC 公开 / PRIVATE 仅作者可见（ch29 私密视频，可空，非法/缺省回落 PUBLIC）
     * <p>
     * <b>标签持久化（ch27）</b>：放在 AI 审核调度之后、返回响应之前，best-effort——
     * 标签写入失败只记日志，绝不影响上传结果（与 AI 调度的降级思路一致）。
     * 方法本身仍无 {@code @Transactional}（上传路径不加事务是既定决策）。
     * @throws IllegalArgumentException if 文件格式不支持
     * @throws IOException if 文件操作失败
     */
    public VideoUploadResponse finalizeVideo(Path mergedFile, String originalFilename, String title, String description, Long uploaderId, Long collectionId, List<String> tags, String visibility) throws IOException {
        // 1. 校验文件类型
        if (originalFilename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String extension = originalFilename.substring(originalFilename.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的视频格式");
        }

        // 2. 生成唯一文件名，按 userId/collectionId 子路径移动到存储目录
        String uniqueFilename = UUID.randomUUID() + "." + extension;
        // 构建相对路径：userId/collectionId/uuid.ext（collectionId 为空时跳过该层）
        StringBuilder subDir = new StringBuilder(uploaderId.toString());
        if (collectionId != null) {
            subDir.append('/').append(collectionId);
        }
        String relativePath = subDir + "/" + uniqueFilename;
        Path target = Paths.get(uploadPath, relativePath);
        Files.createDirectories(target.getParent());
        Files.move(mergedFile, target, StandardCopyOption.REPLACE_EXISTING);

        // 3. 插入 Video 实体（缩略图和时长由 VideoMetadataService 异步生成，不阻塞上传响应）
        Video video = new Video();
        video.setTitle(title);
        video.setDescription(description);
        video.setFilename(relativePath);
        video.setUrl("/videos/" + relativePath);
        video.setUploaderId(uploaderId);
        video.setFileSize(Files.size(target));
        // 预审核：新上传的视频先进入待审核，管理员通过前不出现在任何公开列表
        video.setReviewStatus(ReviewStatus.PENDING);
        // ch29：可见性落库（与审核状态正交，禁改状态机：reviewStatus 仍一律 PENDING）
        video.setVisibility(Visibility.isValid(visibility) ? visibility : Visibility.PUBLIC);
        videoMapper.insert(video);

        // 4. 异步生成缩略图 + 时长（不阻塞上传响应，异常不影响上传结果）
        try {
            videoMetadataService.generateMetadata(video.getId(), target);
        } catch (Exception e) {
            log.warn("异步元数据生成触发失败：videoId={}, error={}", video.getId(), e.getMessage());
        }

        // 若指定了合集，建立单归属关联（校验合集归属）
        if (collectionId != null) {
            collectionService.addVideoToCollection(video.getId(), collectionId, uploaderId);
        }

        // 5. 清除推荐缓存，使新视频立即出现在推荐中
        org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
        if (recCache != null) {
            recCache.clear();
        }

        // 6. AI 审核提示（第二十六章）：放在时长回填触发与合集校验之后——既保证 prompt 能拿到
        //    刚探测到的时长，也保证前面的步骤抛错时不会白烧一次模型。只写 review_hint，
        //    异步执行且吞异常，不影响上传结果；上传路径没有事务，所以这里是 best-effort 立即排程。
        scheduleAiAuditAfterCommit(video.getId());

        // ch27：持久化上传选择的标签（best-effort，失败不影响上传结果）
        if (videoTagService != null && tags != null && !tags.isEmpty()) {
            try {
                videoTagService.saveTags(video.getId(), tags);
            } catch (Exception e) {
                log.warn("视频标签持久化失败（不影响上传）：videoId={}, error={}", video.getId(), e.getMessage());
            }
        }

        // 8. 返回响应
        VideoUploadResponse response = new VideoUploadResponse();
        response.setVideoId(video.getId());
        response.setFilename(relativePath);
        response.setUrl(video.getUrl());
        return response;
    }

    /**
     * 获取视频列表（分页）。
     *
     * @param pageNum  页码（1-based）
     * @param pageSize 每页大小
     * @param sortBy   排序方式：latest（最新）/ views（最多播放）/ likes（点赞最多）/
     *                 hot（累计热度）/ duration（时长最长）/ random（随机），未知值按 latest
     * @return Page<VideoListResponse>，包含上传者信息
     */
    public Page<VideoListResponse> getVideoList(int pageNum, int pageSize, String sortBy) {
        return getVideoList(pageNum, pageSize, sortBy, null);
    }

    /**
     * 首页列表（ch27 起支持按标签筛选）。
     *
     * @param tag 标签名，null/空白表示不筛选；用子查询而不是 join，避免和排序、分页语义打架
     */
    public Page<VideoListResponse> getVideoList(int pageNum, int pageSize, String sortBy, String tag) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        // ch29：私密视频不进任何公开列表（公开谓词统一见 applyPublicPredicate）
        applyPublicPredicate(wrapper);
        if (tag != null && !tag.isBlank()) {
            // {0} 由 MyBatis-Plus 转成占位符参数，不做字符串拼接
            wrapper.apply("id IN (SELECT video_id FROM video_tags WHERE name = {0})", tag.trim());
        }
        switch (sortBy) {
            case "views":
                // 相同播放量之间用 id 兜底：MySQL 不保证同值顺序，翻页会重复/漏项
                wrapper.orderByDesc(Video::getViews, Video::getId);
                break;
            case "likes":
                wrapper.orderByDesc(Video::getLikes, Video::getId);
                break;
            case "hot":
                // 累计热度 = 播放 + 点赞*10；没有浏览明细表，做不到"近期趋势"，别把它当成趋势榜
                wrapper.last("ORDER BY (views + likes * 10) DESC, id DESC");
                break;
            case "duration":
                wrapper.orderByDesc(Video::getDuration, Video::getId);
                break;
            case "random":
                wrapper.last("ORDER BY RAND()");
                return selectAndMap(page, wrapper, pageNum, pageSize);
            default:
                wrapper.orderByDesc(Video::getCreatedAt, Video::getId);
                break;
        }
        return selectAndMap(page, wrapper, pageNum, pageSize);
    }

    /** 执行分页查询并转换成响应对象 */
    private Page<VideoListResponse> selectAndMap(Page<Video> page, LambdaQueryWrapper<Video> wrapper,
                                                 int pageNum, int pageSize) {
        videoMapper.selectPage(page, wrapper);
        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(toResponseList(page.getRecords()));
        return result;
    }

    /**
     * 获取视频详情（公开视角，同时递增播放量）。
     *
     * @param id 视频 ID
     * @return VideoDetailResponse，视频不存在、已撤下、已下架或未过审时返回 null
     */
    public VideoDetailResponse getVideoDetail(Long id) {
        return getVideoDetail(id, null);
    }

    /**
     * 获取视频详情。
     * <p>
     * 公开状态（审核通过 && 未下架）对所有人可见；作者本人可以额外看到自己的
     * 待审核/已驳回/已下架视频（详情页会显示状态说明），此时不递增播放量。
     *
     * @param id       视频 ID
     * @param viewerId 当前登录用户 ID，未登录传 null
     * @return VideoDetailResponse，非作者访问不可见视频时返回 null
     */
    public VideoDetailResponse getVideoDetail(Long id, Long viewerId) {
        Video video = videoMapper.selectById(id);
        // 视频不存在或已撤下（@TableLogic 已过滤）
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            return null;
        }
        boolean owner = viewerId != null && viewerId.equals(video.getUploaderId());
        // ch29：完整公开谓词加 visibility=PUBLIC——私密视频仅作者可见，与审核/下架同一路径拦截
        boolean visible = ReviewStatus.isPublic(video.getReviewStatus())
                && (video.getIsHidden() == null || video.getIsHidden() == 0)
                && Visibility.PUBLIC.equals(video.getVisibility());
        if (!visible && !owner) {
            return null;
        }

        // 只有正常公开的视频才计入播放量，作者预览自己的待审/下架视频不刷播放
        if (visible) {
            video.setViews(video.getViews() + 1);
            videoMapper.updateById(video);
        }

        User uploader = userMapper.selectById(video.getUploaderId());

        VideoDetailResponse resp = new VideoDetailResponse();
        resp.setId(video.getId());
        resp.setTitle(video.getTitle());
        resp.setDescription(video.getDescription());
        resp.setUrl(video.getUrl());
        resp.setThumbnail(video.getThumbnail());
        resp.setUploaderId(video.getUploaderId());
        resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
        resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
        resp.setViews(video.getViews());
        resp.setLikes(video.getLikes());
        resp.setDuration(video.getDuration());
        resp.setFileSize(video.getFileSize());
        resp.setCreatedAt(video.getCreatedAt());
        // 审核/下架状态：前端据此前显示"审核中/已驳回/已下架"提示并隐藏播放器
        resp.setReviewStatus(video.getReviewStatus());
        resp.setReviewReason(video.getReviewReason());
        resp.setIsHidden(video.getIsHidden());
        resp.setHideReason(video.getHideReason());
        // ch29：可见性原样返回（作者预览自己的 PRIVATE 视频时前端据此提示「仅自己可见」）
        resp.setVisibility(video.getVisibility());
        // 查询所属合集（用于播放器页"本视频属于X合集"入口）
        CollectionResponse collection = collectionService.getVideoCollection(video.getId());
        if (collection != null) {
            resp.setCollectionId(collection.getId());
            resp.setCollectionName(collection.getName());
        }
        return resp;
    }

    /**
     * 作者对「已驳回」的视频重新提交审核：REJECTED → PENDING，清空驳回原因。
     * <p>
     * 只有视频作者本人、且视频处于已驳回状态时才能重新提交；待审核/已通过的调用会被拒绝，
     * 避免把已公开的视频打回审核。
     *
     * @param videoId 视频 ID
     * @param userId  当前登录用户 ID
     */
    @org.springframework.transaction.annotation.Transactional
    public void resubmitVideo(Long videoId, Long userId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        if (userId == null || !userId.equals(video.getUploaderId())) {
            throw new IllegalArgumentException("只有视频作者本人可以重新提交审核");
        }
        if (!ReviewStatus.REJECTED.equals(video.getReviewStatus())) {
            throw new IllegalArgumentException("只有被驳回的视频才能重新提交审核");
        }
        videoMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Video>()
                .eq(Video::getId, videoId)
                .set(Video::getReviewStatus, ReviewStatus.PENDING)
                .set(Video::getReviewReason, null));

        // 重新进入待审核后同样异步调度 AI 提示（事务提交后才触发）
        scheduleAiAuditAfterCommit(videoId);
    }

    /**
     * ch29：作者切换视频可见性（PUBLIC ↔ PRIVATE）。
     * <p>
     * 仅视频作者本人可操作；非作者与「视频不存在」返回同一句 {@code 视频不存在}，
     * 避免攻击者借此探测私有视频是否存在（与详情接口同契约）。
     * <ul>
     *   <li><b>PUBLIC → PRIVATE</b>：删除该视频在 video_collections 的全部关联
     *       （防止从合集页泄露），visibility 落库，并驱逐 recommendations 缓存；</li>
     *   <li><b>PRIVATE → PUBLIC</b>：仅审核通过且未下架的视频可以重新进入公开池；
     *       不动合集关联（转公开不误删），驱逐 recommendations 缓存让视频立刻回到推荐池。</li>
     * </ul>
     *
     * @param videoId          视频 ID
     * @param userId           当前登录用户 ID
     * @param targetVisibility 目标可见性：PUBLIC / PRIVATE
     * @throws IllegalArgumentException if 视频不存在/非作者、未过审或已下架时转公开、目标可见性非法
     */
    @org.springframework.transaction.annotation.Transactional
    public void flipVisibility(Long videoId, Long userId, String targetVisibility) {
        // 请求级参数先校验，不碰库
        if (!Visibility.isValid(targetVisibility)) {
            throw new IllegalArgumentException("visibility 非法");
        }
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        // 非作者与「不存在」同话术，防止探测私有视频的存在性
        if (userId == null || !userId.equals(video.getUploaderId())) {
            throw new IllegalArgumentException("视频不存在");
        }

        if (Visibility.PRIVATE.equals(targetVisibility)) {
            // 转私密：切断合集关联（防从合集页泄露），visibility 落库
            videoCollectionMapper.delete(new LambdaQueryWrapper<VideoCollection>()
                    .eq(VideoCollection::getVideoId, videoId));
            videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                    .eq(Video::getId, videoId)
                    .set(Video::getVisibility, Visibility.PRIVATE));
        } else {
            // 转公开：仅审核通过且未下架的私密视频可重新进入公开池
            if (!ReviewStatus.isPublic(video.getReviewStatus())) {
                throw new IllegalArgumentException("审核通过后才能公开");
            }
            if (video.getIsHidden() != null && video.getIsHidden() == 1) {
                throw new IllegalArgumentException("已下架视频不能公开");
            }
            videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                    .eq(Video::getId, videoId)
                    .set(Video::getVisibility, Visibility.PUBLIC));
        }

        // 两个方向都驱逐推荐缓存：变隐蔽要立刻从推荐消失，转公开要立刻进入推荐池
        // 必须等提交后再清：提交前清掉，并发读会在窗口内用未提交数据回填缓存且不再被驱逐
        evictRecommendationsCacheAfterCommit();
    }

    /**
     * 获取视频流资源用于播放。
     * <p>
     * 只对审核通过、未下架且公开（visibility=PUBLIC，ch29）的视频开放：视频流地址是裸 URL
     * （&lt;video src&gt; 不带 Authorization 头），无法在这里区分作者和访客，因此私密视频
     * 一律不走这个入口（返回 404，与「视频不存在」同话术）。
     * 待审核/已驳回/私密视频要预览，走内部预览方法 + 预览凭证（见 PreviewTicketService）。
     *
     * @param videoId 视频 ID
     * @return 视频文件的 FileSystemResource，未找到、已撤下、已下架或未过审返回 null
     */
    public Resource getVideoStreamResource(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        // 视频不存在、已删除、已下架、未过审、私密（ch29）或无文件名
        if (video == null || video.getFilename() == null
                || (video.getIsDeleted() != null && video.getIsDeleted() == 1)
                || (video.getIsHidden() != null && video.getIsHidden() == 1)
                || !ReviewStatus.isPublic(video.getReviewStatus())
                || !Visibility.PUBLIC.equals(video.getVisibility())) {
            return null;
        }
        Path filePath = Paths.get(uploadPath, video.getFilename());
        if (!Files.exists(filePath)) {
            return null;
        }
        return new FileSystemResource(filePath);
    }

    /**
     * 获取视频流资源用于「内部预览」：凭预览凭证（ticket）调用，忽略审核状态与上下架状态。
     * <p>
     * 只给管理员审核、作者自检使用。凭证由 {@link PreviewTicketService} 签发并在
     * VideoController 里校验，这个入口自身不对外暴露。
     *
     * @param videoId 视频 ID
     * @return 视频文件的 FileSystemResource，视频不存在/已删除/文件缺失返回 null
     */
    public Resource getVideoStreamResourceForPreview(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || video.getFilename() == null
                || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            return null;
        }
        Path filePath = Paths.get(uploadPath, video.getFilename());
        if (!Files.exists(filePath)) {
            return null;
        }
        return new FileSystemResource(filePath);
    }

    /**
     * 关键词搜索：标题或描述 LIKE 匹配，支持三种排序。
     * <p>
     * sortBy = relevance（综合，标题命中优先）/ latest（最新发布）/ views（最多播放）。
     * 匹配条件与 LIKE 通配符转义规则和视频列表保持一致。
     *
     * @param keyword  搜索关键词
     * @param pageNum  页码（1-based）
     * @param pageSize 每页大小
     * @param sortBy   排序方式，空或未知时按综合排序
     * @return Page<VideoListResponse>，空关键词直接返回空页（不查库）
     */
    public Page<VideoListResponse> searchVideos(String keyword, int pageNum, int pageSize, String sortBy) {
        // 空关键词直接返回空结果，不查数据库
        if (keyword == null || keyword.trim().isEmpty()) {
            return new Page<>(pageNum, pageSize, 0);
        }

        String escaped = escapeLikePattern(keyword.trim());
        Page<Video> page = new Page<>(pageNum, pageSize);

        if ("latest".equals(sortBy)) {
            videoMapper.selectPage(page, buildSearchWrapper(escaped).orderByDesc(Video::getCreatedAt));
        } else if ("views".equals(sortBy)) {
            videoMapper.selectPage(page, buildSearchWrapper(escaped)
                    .orderByDesc(Video::getViews)
                    .orderByDesc(Video::getCreatedAt));
        } else {
            // 综合：标题命中排在前面，交给自定义 SQL 的 ORDER BY CASE WHEN
            videoMapper.searchByRelevance(page, "%" + escaped + "%");
        }

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(toResponseList(page.getRecords()));
        return result;
    }

    /**
     * 语义搜索（第二十四章）：向量路 + 关键词路，RRF 融合后分页返回。
     *
     * <p>AI 未配置、调用失败、或一条向量结果都没有时，自动退回
     * {@link #searchVideos(String, int, int, String)} 的关键词检索——调用方永远拿到结果。</p>
     */
    public Page<VideoListResponse> aiSearch(String keyword, int pageNum, int pageSize) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new Page<>(pageNum, pageSize, 0);
        }
        if (videoEmbeddingService == null || !videoEmbeddingService.isEnabled()) {
            return searchVideos(keyword, pageNum, pageSize, "relevance");
        }
        List<Long> semantic;
        try {
            semantic = videoEmbeddingService.search(keyword, SEMANTIC_CANDIDATES);
        } catch (Exception e) {
            log.warn("语义检索失败，退回关键词检索：{}", e.getMessage());
            return searchVideos(keyword, pageNum, pageSize, "relevance");
        }
        if (semantic.isEmpty()) {
            return searchVideos(keyword, pageNum, pageSize, "relevance");
        }
        List<Long> keywordIds = new ArrayList<>();
        for (VideoListResponse item : searchVideos(keyword, 1, SEMANTIC_CANDIDATES, "relevance").getRecords()) {
            if (item.getId() != null) {
                keywordIds.add(item.getId());
            }
        }
        List<Long> fused = hybridRanker.fuse(semantic, keywordIds, SEMANTIC_CANDIDATES);
        if (fused.isEmpty()) {
            return searchVideos(keyword, pageNum, pageSize, "relevance");
        }

        // 按融合顺序取当页记录（只保留仍可公开播放的视频；ch29：私密视频同样在此拦截）
        int from = Math.max(0, (pageNum - 1) * pageSize);
        int to = Math.min(fused.size(), from + pageSize);
        List<Long> pageIds = from >= to ? List.of() : fused.subList(from, to);
        List<Video> videos = pageIds.isEmpty() ? List.of() : videoMapper.selectBatchIds(pageIds);
        Map<Long, Video> byId = new HashMap<>();
        for (Video video : videos) {
            byId.put(video.getId(), video);
        }
        List<Video> ordered = new ArrayList<>();
        for (Long id : pageIds) {
            Video video = byId.get(id);
            if (video != null && Integer.valueOf(0).equals(video.getIsDeleted())
                    && Integer.valueOf(0).equals(video.getIsHidden())
                    && ReviewStatus.isPublic(video.getReviewStatus())
                    && Visibility.PUBLIC.equals(video.getVisibility())) {
                ordered.add(video);
            }
        }
        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, fused.size());
        result.setRecords(toResponseList(ordered));
        return result;
    }

    /** 搜索的基础条件：标题或描述 LIKE 匹配，且排除已删除、已下架、私密视频。 */
    private LambdaQueryWrapper<Video> buildSearchWrapper(String escapedKeyword) {
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        // description 为 NULL 时 LIKE 返回 NULL，不会误判命中
        wrapper.and(w -> w.like(Video::getTitle, escapedKeyword).or().like(Video::getDescription, escapedKeyword));
        applyPublicPredicate(wrapper);
        return wrapper;
    }

    /** 转义 LIKE 通配符：MySQL 默认转义符为 \，先转义反斜杠本身，再转义 % 和 _。 */
    private String escapeLikePattern(String keyword) {
        return keyword.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    /**
     * 获取视频推荐：热门（按播放量）和最新（按创建时间）。
     * 通过 Caffeine 缓存 5 分钟（TTL 在 CacheConfig 中配置）。
     * 每个列表最多 10 个视频，附带上传者信息。
     * 已撤下视频不出现在推荐中。
     *
     * @return RecommendResponse，包含 hotVideos 和 latestVideos 列表
     */
    @Cacheable(cacheNames = "recommendations")
    public RecommendResponse getRecommendations() {
        // 热门推荐：views DESC，取前 10
        Page<Video> hotPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> hotWrapper = new LambdaQueryWrapper<>();
        applyPublicPredicate(hotWrapper).orderByDesc(Video::getViews);
        videoMapper.selectPage(hotPage, hotWrapper);

        // 最新推荐：created_at DESC，取前 10
        Page<Video> latestPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> latestWrapper = new LambdaQueryWrapper<>();
        applyPublicPredicate(latestWrapper).orderByDesc(Video::getCreatedAt);
        videoMapper.selectPage(latestPage, latestWrapper);

        RecommendResponse response = new RecommendResponse();
        response.setHotVideos(toResponseList(hotPage.getRecords()));
        response.setLatestVideos(toResponseList(latestPage.getRecords()));
        return response;
    }

    /**
     * Convert Video entities to VideoListResponse with uploader info.
     * 上传者一次性批量查出（selectBatchIds），避免每条视频再查一次用户的 N+1。
     */
    private List<VideoListResponse> toResponseList(List<Video> videos) {
        List<VideoListResponse> records = new ArrayList<>();
        if (videos == null || videos.isEmpty()) {
            return records;
        }

        Set<Long> uploaderIds = new HashSet<>();
        for (Video video : videos) {
            if (video.getUploaderId() != null) {
                uploaderIds.add(video.getUploaderId());
            }
        }
        Map<Long, User> uploaderMap = new HashMap<>();
        if (!uploaderIds.isEmpty()) {
            List<User> uploaders = userMapper.selectBatchIds(uploaderIds);
            if (uploaders != null) {
                for (User user : uploaders) {
                    uploaderMap.put(user.getId(), user);
                }
            }
        }

        // ch27：标签也是批量查一次（video_id IN (...)），不按卡片逐条查
        java.util.Map<Long, List<String>> tagMap = java.util.Map.of();
        if (videoTagService != null) {
            List<Long> videoIds = new ArrayList<>();
            for (Video video : videos) {
                if (video.getId() != null) {
                    videoIds.add(video.getId());
                }
            }
            tagMap = videoTagService.mapTagNames(videoIds);
        }

        for (Video video : videos) {
            User uploader = uploaderMap.get(video.getUploaderId());
            VideoListResponse resp = new VideoListResponse();
            resp.setId(video.getId());
            resp.setTitle(video.getTitle());
            resp.setDescription(video.getDescription());
            resp.setThumbnail(video.getThumbnail());
            resp.setUploaderId(video.getUploaderId());
            resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
            resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
            resp.setViews(video.getViews());
            resp.setLikes(video.getLikes());
            resp.setDuration(video.getDuration());
            resp.setCreatedAt(video.getCreatedAt());
            // 审核/下架状态：作者主页需要据此显示"审核中/已驳回/已下架"标签，其他人的列表永远是 APPROVED
            resp.setReviewStatus(video.getReviewStatus());
            resp.setIsHidden(video.getIsHidden());
            // ch29：可见性（卡片私密徽标、作者主页"转公开"按钮都依赖列表返回该字段）
            resp.setVisibility(video.getVisibility());
            List<String> tags = tagMap.get(video.getId());
            resp.setTags(tags == null || tags.isEmpty() ? null : tags);
            records.add(resp);
        }
        return records;
    }

    /**
     * 获取某上传者的视频列表（公开视角：仅审核通过且未下架）。
     *
     * @param uploaderId 上传者 ID
     * @param pageNum    页码（1-based）
     * @param pageSize   每页大小
     * @return Page<VideoListResponse>，包含上传者信息
     */
    public Page<VideoListResponse> getVideosByUploaderId(Long uploaderId, int pageNum, int pageSize) {
        return getVideosByUploaderId(uploaderId, null, pageNum, pageSize);
    }

    public Page<VideoListResponse> getVideosByUploaderId(Long uploaderId, Long viewerId, int pageNum, int pageSize) {
        return getVideosByUploaderId(uploaderId, viewerId, null, pageNum, pageSize);
    }

    /**
     * 获取某上传者的视频列表。
     * <p>
     * 作者本人查看自己的主页时会额外的待审核/已驳回/已下架视频一并返回（带状态标签），
     * PRIVATE 视频也只在这里对作者本人可见（ch29：私密视频要出现在自己的主页私密区）；
     * 其他人只能看到审核通过、未下架且公开（visibility=PUBLIC）的视频。
     * <p>
     * ch29 补充：作者本人可传 {@code visibility=PRIVATE} 只看私密视频（主页「私密」标签页）；
     * 非作者传该参数会被直接忽略——否则等于给陌生人开了按可见性探测的口子。
     *
     * @param uploaderId 上传者 ID
     * @param viewerId   当前登录用户 ID，未登录传 null
     * @param visibility 可选过滤：仅作者本人传 PRIVATE 时生效，其余情况忽略
     * @param pageNum    页码（1-based）
     * @param pageSize   每页大小
     * @return Page<VideoListResponse>，包含上传者信息
     */
    public Page<VideoListResponse> getVideosByUploaderId(Long uploaderId, Long viewerId, String visibility,
                                                         int pageNum, int pageSize) {
        boolean owner = viewerId != null && viewerId.equals(uploaderId);
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Video::getUploaderId, uploaderId)
               .eq(Video::getIsDeleted, 0);
        if (owner) {
            if (Visibility.PRIVATE.equals(visibility)) {
                // 作者的「私密」标签页：只看私密视频
                wrapper.eq(Video::getVisibility, Visibility.PRIVATE);
            }
            // 作者看全部状态（未传 visibility 时）
            wrapper.orderByDesc(Video::getCreatedAt);
        } else {
            // visibility 参数对非作者一律忽略：公开谓词已经只放行 PUBLIC
            applyPublicPredicate(wrapper).orderByDesc(Video::getCreatedAt);
        }
        videoMapper.selectPage(page, wrapper);

        List<VideoListResponse> records = toResponseList(page.getRecords());

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }

    /**
     * 撤下视频（软删除）。
     *
     * 仅允许上传者本人操作。通过 @TableLogic 将 deleteById 转为
     * UPDATE videos SET is_deleted = 1 WHERE id = ? AND is_deleted = 0。
     * 不删除物理文件和关联数据，撤下后视频从首页、搜索、推荐、播放页均不可见。
     *
     * @param videoId 视频 ID
     * @param userId  当前操作用户 ID
     * @throws IllegalArgumentException if 视频不存在、已撤下或无权操作
     */
    public void deleteVideo(Long videoId, Long userId) {
        // @TableLogic 使 selectById 自动过滤 is_deleted=1，已撤下的视频返回 null
        Video video = videoMapper.selectById(videoId);
        if (video == null) {
            throw new IllegalArgumentException("视频不存在或已撤下");
        }
        // 权限校验：仅上传者本人可撤下
        if (!video.getUploaderId().equals(userId)) {
            throw new IllegalArgumentException("无权操作该视频");
        }

        // 软删除：@TableLogic 将 deleteById 转为 UPDATE is_deleted=1
        // 注意：不能使用 setIsDeleted(1) + updateById，因为 @TableLogic 的
        // updateStrategy=NEVER 会阻止 is_deleted 出现在 UPDATE SET 语句中
        videoMapper.deleteById(videoId);

        // 清除推荐缓存，使已撤下视频立即从推荐中消失
        // deleteVideo 无事务，直接清（helper 内部会判断事务状态）
        evictRecommendationsCacheAfterCommit();
    }

    /**
     * 公开谓词（ch29 起含 visibility）：未删除 && 未下架 && 审核通过 && 公开。
     * <p>
     * 所有"游客可见"的列表/搜索/推荐路径都必须套这一层。新加公开路径时直接复用，
     * 不要再手写四连 eq——改口径时五处一起变一处（VideoTagService 的跨表子查询
     * 是裸 SQL 版本，语义与本方法一致，由各自测试钉住）。
     */
    private LambdaQueryWrapper<Video> applyPublicPredicate(LambdaQueryWrapper<Video> wrapper) {
        return wrapper.eq(Video::getIsDeleted, 0)
                .eq(Video::getIsHidden, 0)
                .eq(Video::getReviewStatus, ReviewStatus.APPROVED)
                .eq(Video::getVisibility, Visibility.PUBLIC);
    }

    /**
     * 驱逐推荐缓存：有活动事务时注册 afterCommit 回调（提交前清缓存会被并发读用
     * 未提交数据回填且不再驱逐），无事务（上传路径/单测）时立即清。
     */
    private void evictRecommendationsCacheAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
                    if (recCache != null) {
                        recCache.clear();
                    }
                }
            });
        } else {
            org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
            if (recCache != null) {
                recCache.clear();
            }
        }
    }

    /**
     * 触发 AI 审核提示（第二十六章）。
     * <p>
     * 上传完成 / 重新提交两条链路都写 {@code review_status=PENDING}，AI 提示只是旁挂字段：
     * <ul>
     *   <li><b>有事务时等提交</b>：事务回滚时 {@code afterCommit} 不会执行，避免「库还没落地就去分析」；
     *       目前只有 {@code resubmitVideo} 带 {@code @Transactional}，上传路径没有事务，走下面的兜底分支；</li>
     *   <li><b>无事务立即排程</b>：没有事务同步（上传路径 / 直接调用 / 单测）时直接异步调度，
     *       此时是 <b>best-effort</b>——调度失败或分析失败都不影响调用方结果，也不回滚任何数据；</li>
     *   <li><b>失败不影响主流程</b>：{@link AiAuditService#schedule(Long)} 自身 @Async 且吞掉所有异常；</li>
     *   <li><b>线程池满不丢任务</b>：{@code aiAuditExecutor} 的拒绝策略是 CallerRunsPolicy，队列满时
     *       退化为在调用线程同步跑完（预期行为：这次响应会被拖慢，但审核任务不会丢）。</li>
     * </ul>
     * <p>
     * 调用点约定：上传/重提路径必须在<b>所有可能抛错的步骤之后</b>（合集归属校验、时长回填触发等），
     * 否则前面的步骤失败时已经白烧一次模型。
     *
     * @param videoId 视频 ID（可能为 null，schedule 内部会跳过）
     */
    private void scheduleAiAuditAfterCommit(Long videoId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    aiAuditService.schedule(videoId);
                }
            });
        } else {
            aiAuditService.schedule(videoId);
        }
    }
}
