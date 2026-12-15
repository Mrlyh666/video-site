package com.videosite.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 初始化分片上传请求。
 * 前端计算文件 MD5 后调用，创建上传任务并获取 uploadId。
 */
@Data
public class UploadInitRequest {

    /** 文件 MD5（十六进制字符串），用于秒传与完整性校验 */
    @NotBlank(message = "文件MD5不能为空")
    private String fileMd5;

    /** 原始文件名（含扩展名） */
    @NotBlank(message = "文件名不能为空")
    private String fileName;

    /** 文件总大小（字节） */
    @NotNull(message = "文件大小不能为空")
    private Long fileSize;

    /** 分片大小（字节） */
    @NotNull(message = "分片大小不能为空")
    private Integer chunkSize;

    /** 总分片数 */
    @NotNull(message = "总分片数不能为空")
    private Integer totalChunks;

    /** 视频标题 */
    @NotBlank(message = "标题不能为空")
    @Size(max = 200, message = "标题最多200字符")
    private String title;

    /** 视频简介（可选） */
    private String description;

    /** 所属合集 ID（可选，不归入任何合集则不传） */
    private Long collectionId;

    /** 上传时选择的视频标签（可选，逗号分隔，服务端校验去重与上限） */
    private List<String> tags;

    /**
     * 视频可见性（ch29 私密视频，可选）：PUBLIC 公开 / PRIVATE 仅作者可见。
     * 缺省或非法值由服务端回落 PUBLIC，不报 400（宽容缺省）。
     */
    private String visibility;
}
