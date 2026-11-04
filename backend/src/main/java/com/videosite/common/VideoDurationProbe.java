package com.videosite.common;

import org.jcodec.common.io.FileChannelWrapper;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.containers.mp4.demuxer.MP4Demuxer;
import org.jcodec.containers.mp4.boxes.MovieBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * 视频时长探测器（基于 JCodec，best-effort）。
 * 上传完成后解析视频元数据得到时长（秒），存入 videos.duration，供管理端展示与排序。
 * <p>
 * 仅支持 JCodec 可解析的容器（MP4/MOV）；解析失败返回 null，绝不抛出异常，不影响上传流程。
 * 与缩略图生成（generateThumbnail）保持一致的降级策略。
 */
@Component
public class VideoDurationProbe {

    private static final Logger log = LoggerFactory.getLogger(VideoDurationProbe.class);

    /**
     * 探测视频时长（秒）。best-effort：任何异常都返回 null，不影响上传。
     *
     * @param videoFile 已落盘的视频文件
     * @return 时长（秒），解析失败返回 null
     */
    public Integer probe(Path videoFile) {
        FileChannelWrapper channel = null;
        try {
            channel = NIOUtils.readableChannel(videoFile.toFile());
            MP4Demuxer demuxer = MP4Demuxer.createMP4Demuxer(channel);
            MovieBox movie = demuxer.getMovie();
            return toSeconds(movie.getDuration(), movie.getTimescale());
        } catch (Exception e) {
            log.warn("视频时长解析失败，跳过：{} - {}", videoFile, e.getMessage());
            return null;
        } finally {
            if (channel != null) {
                try {
                    channel.close();
                } catch (Exception ignored) {
                    // 关闭失败不影响探测结果
                }
            }
        }
    }

    /**
     * 将时间刻度（ticks）换算为秒（四舍五入）。纯函数，便于单元测试。
     *
     * @param ticks     时长（时间刻度单位）
     * @param timescale 每秒的刻度数
     * @return 秒数；timescale 非法（<=0）时返回 0
     */
    public int toSeconds(long ticks, int timescale) {
        if (timescale <= 0) {
            return 0;
        }
        return (int) Math.round((double) ticks / timescale);
    }
}
