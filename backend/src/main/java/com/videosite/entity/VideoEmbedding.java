package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 视频向量（第二十四章：AI 智能搜索 P0）。
 * <p>
 * 不引入向量库：向量以 JSON 数组存 MySQL，查询时在 Java 里做点积（数据量小，微秒级）。
 * 向量写入前已归一化为单位向量，因此余弦相似度 = 点积。
 */
@Data
@TableName("video_embeddings")
public class VideoEmbedding {

    /** 与 videos.id 一一对应，不自增。 */
    @TableId(type = IdType.INPUT)
    private Long videoId;

    /** 生成该向量的模型名，换模型后可据此判断是否需要重建。 */
    private String model;

    private Integer dim;

    /** JSON 数组形式的 float 向量。 */
    private String vec;

    private LocalDateTime updatedAt;
}