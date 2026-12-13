package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.Tag;
import com.videosite.service.VideoTagService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 首页标签栏（ch27）：返回默认排序标签 + 全站出现过的视频标签。
 * <p>
 * 只读接口。标签是视频的内容元数据，随视频上传/编辑写入（见 {@link VideoTagController}），
 * 不存在"建一个空标签"这种语义，所以不提供增删改。
 */
@RestController
@RequestMapping("/api/tags")
public class TagController {

    private final VideoTagService videoTagService;

    public TagController(VideoTagService videoTagService) {
        this.videoTagService = videoTagService;
    }

    /** 标签栏数据：默认标签（sortBy 非空）+ 视频标签（name 非空，按出现顺序去重） */
    @GetMapping
    public Result<List<Tag>> list() {
        return Result.success(videoTagService.listDistinct());
    }
}
