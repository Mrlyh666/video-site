package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.videosite.common.Visibility;
import com.videosite.dto.UploadInitRequest;
import com.videosite.dto.UploadInitResponse;
import com.videosite.dto.UploadMergeRequest;
import com.videosite.dto.UploadVerifyResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.VideoUploadMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 分片上传 + 断点续传服务（第十一章）。
 * <p>
 * 流程：init 创建任务并返回 uploadId（含秒传检查）→ 逐分片 uploadChunk → verify 查询已传分片 → merge 合并入库。
 * 相比参考项目 aigcbilibili-main 的改进：
 * <ul>
 *   <li>用 video_uploads 表持久化上传状态（参考项目用内存 HashMap，重启丢失）→ 真正跨重启断点续传</li>
 *   <li>按 chunkIndex 顺序合并（参考项目用 HashMap 不保证顺序）→ 修复分片乱序 bug</li>
 *   <li>用 fileMD5 做同用户秒传（参考项目无秒传）</li>
 *   <li>verify 单次返回全部已传分片（参考项目逐分片 getProcessor，N 次往返）</li>
 * </ul>
 * 分片临时目录放在 uploadPath 之外（chunk-path），避免被 /videos/** 静态映射公开访问。
 */
@Service
public class ChunkedUploadService {

    /** 最大文件大小：10GB */
    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024 * 1024;
    /** 最小分片大小：1MB */
    private static final int MIN_CHUNK_SIZE = 1024 * 1024;
    /** 最大分片大小：50MB */
    private static final int MAX_CHUNK_SIZE = 50 * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "avi", "mov", "mkv", "webm");

    private final VideoUploadMapper videoUploadMapper;
    private final VideoService videoService;
    private final String chunkPath;

    public ChunkedUploadService(VideoUploadMapper videoUploadMapper, VideoService videoService,
                                @Value("${video.chunk-path:uploads/chunks/}") String chunkPath) {
        this.videoUploadMapper = videoUploadMapper;
        this.videoService = videoService;
        this.chunkPath = chunkPath;
    }

    /**
     * 初始化上传任务：校验参数 → 秒传检查 → 复用未完成任务（支持续传）或新建任务 + 分片目录。
     *
     * @param request  初始化请求
     * @param userId   当前用户 ID
     * @return UploadInitResponse（含 uploadId、秒传/续传状态）
     */
    public UploadInitResponse init(UploadInitRequest request, Long userId) {
        // 1. 校验分片大小
        if (request.getChunkSize() < MIN_CHUNK_SIZE || request.getChunkSize() > MAX_CHUNK_SIZE) {
            throw new IllegalArgumentException("分片大小需在 1MB~50MB 之间");
        }
        // 2. 校验文件大小
        if (request.getFileSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("文件大小超过10GB限制");
        }
        // 3. 校验扩展名
        validateExtension(request.getFileName());
        // 4. 校验总分片数合理性
        if (request.getTotalChunks() <= 0) {
            throw new IllegalArgumentException("总分片数必须大于0");
        }

        // 5. 秒传检查：同一用户是否已合并过相同 MD5 的文件
        VideoUpload merged = videoUploadMapper.selectOne(new LambdaQueryWrapper<VideoUpload>()
                .eq(VideoUpload::getUserId, userId)
                .eq(VideoUpload::getFileMd5, request.getFileMd5())
                .eq(VideoUpload::getStatus, "MERGED")
                .last("LIMIT 1"));
        if (merged != null) {
            UploadInitResponse resp = new UploadInitResponse();
            resp.setUploaded(true);
            resp.setVideoId(merged.getVideoId());
            return resp;
        }

        // 6. 复用未完成的上传任务（断点续传：同用户同 MD5 的 UPLOADING 任务）
        VideoUpload existing = videoUploadMapper.selectOne(new LambdaQueryWrapper<VideoUpload>()
                .eq(VideoUpload::getUserId, userId)
                .eq(VideoUpload::getFileMd5, request.getFileMd5())
                .eq(VideoUpload::getStatus, "UPLOADING")
                .last("LIMIT 1"));
        if (existing != null) {
            UploadInitResponse resp = new UploadInitResponse();
            resp.setUploadId(existing.getUploadId());
            resp.setUploaded(false);
            resp.setUploadedChunks(scanChunks(existing.getUploadId()));
            return resp;
        }

        // 7. 新建上传任务
        String uploadId = UUID.randomUUID().toString().replace("-", "");
        VideoUpload upload = new VideoUpload();
        upload.setUploadId(uploadId);
        upload.setUserId(userId);
        upload.setFileMd5(request.getFileMd5());
        upload.setFileName(request.getFileName());
        upload.setFileSize(request.getFileSize());
        upload.setChunkSize(request.getChunkSize());
        upload.setTotalChunks(request.getTotalChunks());
        upload.setTitle(request.getTitle());
        upload.setDescription(request.getDescription());
        upload.setCollectionId(request.getCollectionId());
        upload.setTags(tagsToJson(request.getTags()));
        // ch29：可见性暂存。缺省/非法一律显式回落 PUBLIC——video_uploads.visibility 无 DB 默认值，
        // 依赖 MyBatis-Plus 省略该列会在 MySQL 严格模式下报 1364（列无默认值），必须显式写。
        upload.setVisibility(resolveVisibility(request.getVisibility()));
        upload.setStatus("UPLOADING");
        videoUploadMapper.insert(upload);

        // 8. 创建分片目录
        createChunkDir(uploadId);

        UploadInitResponse resp = new UploadInitResponse();
        resp.setUploadId(uploadId);
        resp.setUploaded(false);
        resp.setUploadedChunks(new ArrayList<>());
        return resp;
    }

    /**
     * 断点续传验证：查询指定上传任务已上传的分片列表。
     *
     * @param uploadId 上传任务标识
     * @param userId   当前用户 ID（校验归属）
     * @return UploadVerifyResponse
     */
    public UploadVerifyResponse verify(String uploadId, Long userId) {
        VideoUpload upload = getUpload(uploadId, userId);
        UploadVerifyResponse resp = new UploadVerifyResponse();
        if ("MERGED".equals(upload.getStatus())) {
            resp.setUploaded(true);
            resp.setVideoId(upload.getVideoId());
            return resp;
        }
        resp.setUploaded(false);
        resp.setUploadedChunks(scanChunks(upload.getUploadId()));
        return resp;
    }

    /**
     * 上传单个分片：保存到 chunkPath/<uploadId>/<chunkIndex>。
     *
     * @param uploadId   上传任务标识
     * @param chunkIndex 分片索引（0-based）
     * @param chunk      分片文件
     * @param userId     当前用户 ID
     * @throws IOException 文件写入失败
     */
    public void uploadChunk(String uploadId, Integer chunkIndex, MultipartFile chunk, Long userId) throws IOException {
        VideoUpload upload = getUpload(uploadId, userId);
        if ("MERGED".equals(upload.getStatus())) {
            throw new IllegalArgumentException("上传已完成，无需再传分片");
        }
        if (chunkIndex == null || chunkIndex < 0 || chunkIndex >= upload.getTotalChunks()) {
            throw new IllegalArgumentException("分片索引越界");
        }
        if (chunk == null || chunk.isEmpty()) {
            throw new IllegalArgumentException("分片内容不能为空");
        }
        Path chunkDir = getChunkDir(uploadId);
        Files.createDirectories(chunkDir);
        Path chunkFile = chunkDir.resolve(String.valueOf(chunkIndex));
        chunk.transferTo(chunkFile);
    }

    /**
     * 合并分片：校验完整性 → 按 chunkIndex 顺序合并 → 调 videoService.finalizeVideo 入库 → 更新状态 → 删除分片目录。
     *
     * @param request 合并请求
     * @param userId  当前用户 ID
     * @return VideoUploadResponse
     * @throws IOException 文件操作失败
     */
    public VideoUploadResponse merge(UploadMergeRequest request, Long userId) throws IOException {
        VideoUpload upload = getUpload(request.getUploadId(), userId);

        // 已合并则直接返回已有视频（幂等）
        if ("MERGED".equals(upload.getStatus())) {
            return buildResponse(upload.getVideoId());
        }

        // 崩溃恢复（两步落库的中间态）：videoId 已落地但状态还停在 UPLOADING——
        // 说明上一次 merge 的 finalizeVideo 已成功、视频已入库，只是后续状态更新没完成。
        // 直接补写状态并返回已有视频，避免重试时 finalizeVideo 把同一个视频再插一遍。
        if (upload.getVideoId() != null) {
            upload.setStatus("MERGED");
            videoUploadMapper.updateById(upload);
            return buildResponse(upload.getVideoId());
        }

        // 校验 MD5 一致
        if (!upload.getFileMd5().equals(request.getFileMd5())) {
            throw new IllegalArgumentException("文件MD5不匹配");
        }

        // 校验所有分片已上传
        List<Integer> uploaded = scanChunks(upload.getUploadId());
        if (uploaded.size() < upload.getTotalChunks()) {
            throw new IllegalArgumentException("分片未全部上传，无法合并");
        }

        // 按 chunkIndex 顺序合并到临时文件
        Path mergedTemp = mergeChunksInOrder(upload);

        // 验证合并后文件的 MD5（防止分片传输过程中损坏）
        String mergedMd5 = calculateFileMd5(mergedTemp);
        if (!mergedMd5.equals(upload.getFileMd5())) {
            // 分片损坏自愈：清空分片目录（含 merged.tmp），下次重试 init 会拿到空的
            // 已传列表、全量重传。否则坏分片会被续传列表当成"已传"，重试永远卡死在这里。
            deleteChunkDir(upload.getUploadId());
            throw new IllegalArgumentException("合并后文件MD5不匹配，可能分片损坏");
        }

        // 入库（移动文件、插入 Video、清缓存）
        // ch27：标签以合并时提交的为准；没提交则回落到 init 阶段存在 video_uploads 里的那份。
        // 没有标签时统一传 null（而不是空集合），与"未选标签"语义一致。
        List<String> tags = (request.getTags() != null && !request.getTags().isEmpty())
                ? request.getTags()
                : getTagsList(upload.getTags());
        if (tags.isEmpty()) {
            tags = null;
        }
        // ch29：可见性与 tags 同生命周期，merge 时一次性消费——合并请求优先（合法值），
        // 缺省回落 init 阶段暂存的那份；历史行/脏数据仍非法时回落 PUBLIC。
        String visibility = resolveVisibility(
                Visibility.isValid(request.getVisibility()) ? request.getVisibility() : upload.getVisibility());
        VideoUploadResponse response = videoService.finalizeVideo(
                mergedTemp, upload.getFileName(), upload.getTitle(), upload.getDescription(),
                userId, upload.getCollectionId(), tags, visibility);

        // 两步落库（防重复入库）：先只持久化 videoId（最小更新），再写 MERGED 状态。
        // 若两步之间失败/崩溃，重试会命中方法开头的 videoId 幂等检查，不会再次 finalizeVideo。
        videoUploadMapper.update(null, new LambdaUpdateWrapper<VideoUpload>()
                .eq(VideoUpload::getUploadId, upload.getUploadId())
                .set(VideoUpload::getVideoId, response.getVideoId()));
        upload.setStatus("MERGED");
        upload.setVideoId(response.getVideoId());
        videoUploadMapper.updateById(upload);

        // 删除分片目录
        deleteChunkDir(upload.getUploadId());

        return response;
    }

    /**
     * 按 chunkIndex 升序合并分片到临时文件。
     */
    private Path mergeChunksInOrder(VideoUpload upload) throws IOException {
        Path chunkDir = getChunkDir(upload.getUploadId());
        Path temp = chunkDir.resolve("merged.tmp");
        try (OutputStream out = Files.newOutputStream(temp)) {
            for (int i = 0; i < upload.getTotalChunks(); i++) {
                Path chunkFile = chunkDir.resolve(String.valueOf(i));
                if (!Files.exists(chunkFile)) {
                    throw new IllegalArgumentException("分片 " + i + " 缺失，无法合并");
                }
                Files.copy(chunkFile, out);
            }
        }
        return temp;
    }

    /**
     * 计算文件的 MD5（分块读取，避免大文件 OOM）。
     */
    private String calculateFileMd5(Path file) throws IOException {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            try (java.io.InputStream is = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    md.update(buffer, 0, read);
                }
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 algorithm not available", e);
        }
    }

    /**
     * 扫描分片目录，返回已上传的分片索引列表（升序）。
     */
    private List<Integer> scanChunks(String uploadId) {
        Path dir = getChunkDir(uploadId);
        if (!Files.exists(dir)) {
            return new ArrayList<>();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().startsWith("merged."))
                    .map(p -> Integer.parseInt(p.getFileName().toString()))
                    .filter(i -> i >= 0)
                    .sorted(Comparator.naturalOrder())
                    .collect(Collectors.toList());
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    /**
     * 获取上传任务并校验归属。
     */
    private VideoUpload getUpload(String uploadId, Long userId) {
        VideoUpload upload = videoUploadMapper.selectOne(new LambdaQueryWrapper<VideoUpload>()
                .eq(VideoUpload::getUploadId, uploadId));
        if (upload == null) {
            throw new IllegalArgumentException("上传任务不存在");
        }
        if (!upload.getUserId().equals(userId)) {
            throw new IllegalArgumentException("无权操作该上传任务");
        }
        return upload;
    }

    /**
     * 标签字符串 → 标签名称列表（去空项、去重、保持顺序），用于保存到 video_tags。
     */
    private List<String> getTagsList(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> list = new ArrayList<>();
        for (String part : tags.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            if (seen.add(trimmed)) {
                list.add(trimmed);
            }
        }
        return list;
    }

    /**
     * 标签列表 → 逗号分隔字符串（写回 video_uploads.tags）。
     */
    private String tagsToJson(List<String> tags) {
        return tags == null ? null : String.join(",", tags);
    }

    /**
     * 可见性白名单兜底：非法/缺省一律回落 PUBLIC（宽容缺省，不 400）。
     */
    private String resolveVisibility(String visibility) {
        return Visibility.isValid(visibility) ? visibility : Visibility.PUBLIC;
    }

    /**
     * 根据 videoId 构建响应（秒传/幂等合并时复用）。
     */
    private VideoUploadResponse buildResponse(Long videoId) {
        VideoUploadResponse response = new VideoUploadResponse();
        response.setVideoId(videoId);
        return response;
    }

    private void createChunkDir(String uploadId) {
        try {
            Files.createDirectories(getChunkDir(uploadId));
        } catch (IOException e) {
            throw new IllegalStateException("创建分片目录失败", e);
        }
    }

    private void deleteChunkDir(String uploadId) {
        Path dir = getChunkDir(uploadId);
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder())
                    .map(Path::toFile)
                    .forEach(File::delete);
        } catch (IOException ignored) {
            // 删除失败不影响主流程
        }
    }

    private Path getChunkDir(String uploadId) {
        return Paths.get(chunkPath, uploadId);
    }

    private void validateExtension(String fileName) {
        if (fileName == null || !fileName.contains(".")) {
            throw new IllegalArgumentException("文件名不合法");
        }
        String extension = fileName.substring(fileName.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的视频格式");
        }
    }
}
