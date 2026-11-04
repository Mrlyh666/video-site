package com.videosite.service;

import com.videosite.common.VideoDurationProbe;
import com.videosite.entity.Video;
import com.videosite.mapper.VideoMapper;
import org.jcodec.api.FrameGrab;
import org.jcodec.common.model.Picture;
import org.jcodec.scale.AWTUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/**
 * 视频元数据异步生成服务。
 * <p>
 * 上传合并后，缩略图生成（JCodec 解码）和时长探测（JCodec 解析）都是 CPU 密集操作，
 * 在大文件上可能耗时数秒到数十秒。本服务用线程池异步执行，不阻塞上传响应。
 * <p>
 * 生成完成后更新 videos 表的 thumbnail 和 duration 字段。
 * 若视频在此期间已被删除，update 不生效，仅记录日志。
 */
@Service
public class VideoMetadataService {

    private static final Logger log = LoggerFactory.getLogger(VideoMetadataService.class);

    private final VideoMapper videoMapper;
    private final VideoDurationProbe durationProbe;
    private final String uploadPath;

    public VideoMetadataService(VideoMapper videoMapper, VideoDurationProbe durationProbe,
                                @Value("${video.upload-path:uploads/videos/}") String uploadPath) {
        this.videoMapper = videoMapper;
        this.durationProbe = durationProbe;
        this.uploadPath = uploadPath;
    }

    /**
     * 异步生成视频缩略图 + 时长，更新到数据库。
     *
     * @param videoId  视频 ID
     * @param videoPath 视频文件路径
     */
    @Async
    public void generateMetadata(Long videoId, Path videoPath) {
        String thumbnailUrl = generateThumbnail(videoPath);
        Integer duration = durationProbe.probe(videoPath);

        try {
            Video update = new Video();
            update.setId(videoId);
            update.setThumbnail(thumbnailUrl);
            update.setDuration(duration);
            videoMapper.updateById(update);
            log.info("视频元数据生成完成：videoId={}, thumbnail={}, duration={}", videoId, thumbnailUrl, duration);
        } catch (Exception e) {
            // 视频可能在异步执行期间被删除
            log.warn("视频元数据更新失败（视频可能已删除）：videoId={}, error={}", videoId, e.getMessage());
        }
    }

    /**
     * 从视频文件提取首帧缩略图，保存为 PNG。
     * Best-effort：失败返回 null。
     */
    private String generateThumbnail(Path videoPath) {
        try {
            String thumbFilename = "thumb_" + UUID.randomUUID() + ".png";
            Path thumbDir = Paths.get(uploadPath, "thumbnails");
            Files.createDirectories(thumbDir);
            Path thumbPath = thumbDir.resolve(thumbFilename);

            // 尝试第 1 秒帧，失败回退到第 0 帧
            Picture picture = null;
            try {
                picture = FrameGrab.getFrameAtSec(videoPath.toFile(), 1.0);
            } catch (Exception ignored) {
                // fall through
            }
            if (picture == null) {
                picture = FrameGrab.getFrameFromFile(videoPath.toFile(), 0);
            }
            if (picture == null) {
                return null;
            }
            BufferedImage image = AWTUtil.toBufferedImage(picture);
            ImageIO.write(image, "png", thumbPath.toFile());

            return "/thumbnails/" + thumbFilename;
        } catch (Exception e) {
            log.warn("缩略图生成失败：{} - {}", videoPath, e.getMessage());
            return null;
        }
    }
}
