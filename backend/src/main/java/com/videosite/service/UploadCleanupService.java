package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.VideoUploadMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

/**
 * 孤儿上传任务清理服务。
 * <p>
 * 用户上传中断（关闭浏览器、网络断开不再续传）后，video_uploads 表会残留
 * UPLOADING 状态记录和 uploads/chunks/<uploadId>/ 目录。本服务每天凌晨 3 点
 * 扫描超过 24 小时仍为 UPLOADING 的记录，删除分片目录 + 删除数据库记录。
 */
@Service
public class UploadCleanupService {

    private static final Logger log = LoggerFactory.getLogger(UploadCleanupService.class);

    /** 过期阈值：24 小时 */
    private static final int EXPIRE_HOURS = 24;

    private final VideoUploadMapper videoUploadMapper;
    private final String chunkPath;

    public UploadCleanupService(VideoUploadMapper videoUploadMapper,
                                @Value("${video.chunk-path:uploads/chunks/}") String chunkPath) {
        this.videoUploadMapper = videoUploadMapper;
        this.chunkPath = chunkPath;
    }

    /**
     * 每天凌晨 3 点清理过期的上传任务。
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredUploads() {
        LocalDateTime cutoff = LocalDateTime.now().minusHours(EXPIRE_HOURS);

        List<VideoUpload> expired = videoUploadMapper.selectList(
                new LambdaQueryWrapper<VideoUpload>()
                        .eq(VideoUpload::getStatus, "UPLOADING")
                        .lt(VideoUpload::getCreatedAt, cutoff)
        );

        if (expired.isEmpty()) {
            log.debug("孤儿上传清理：无过期任务");
            return;
        }

        log.info("孤儿上传清理：发现 {} 个过期任务，开始清理", expired.size());

        for (VideoUpload upload : expired) {
            // 删除分片目录
            deleteChunkDir(upload.getUploadId());
            // 删除数据库记录
            videoUploadMapper.deleteById(upload.getId());
            log.info("已清理过期上传任务：uploadId={}, userId={}", upload.getUploadId(), upload.getUserId());
        }

        log.info("孤儿上传清理完成：共清理 {} 个过期任务", expired.size());
    }

    private void deleteChunkDir(String uploadId) {
        Path dir = Paths.get(chunkPath, uploadId);
        if (!java.nio.file.Files.exists(dir)) {
            return;
        }
        try (Stream<Path> stream = java.nio.file.Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .map(Path::toFile)
                    .forEach(File::delete);
        } catch (Exception e) {
            log.warn("分片目录删除失败：uploadId={} - {}", uploadId, e.getMessage());
        }
    }
}
