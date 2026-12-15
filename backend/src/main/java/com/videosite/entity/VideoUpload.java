package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 上传任务实体（第十一章：分片上传 + 断点续传）。
 * 跟踪每次分片上传的状态，支持断点续传与秒传。
 */
@Data
@TableName("video_uploads")
public class VideoUpload {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上传唯一标识，init 时生成并返回给前端 */
    private String uploadId;

    private Long userId;

    /** 文件 MD5，用于秒传与完整性校验 */
    private String fileMd5;

    private String fileName;

    private Long fileSize;

    /** 分片大小（字节） */
    private Integer chunkSize;

    /** 总分片数 */
    private Integer totalChunks;

    private String title;

    private String description;

    /** 上传时指定的所属合集ID（可空） */
    private Long collectionId;

    /** 上传时选择的视频标签（逗号分隔字符串，保存时已由服务端校验去重与上限） */
    private String tags;

    /** 可见性：PUBLIC 公开 / PRIVATE 仅作者可见（ch29 私密视频，合并成视频时写入 videos） */
    private String visibility;

    /** UPLOADING 上传中 / MERGED 已合并 */
    private String status;

    /** 合并成功后指向 videos.id，用于秒传 */
    private Long videoId;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
