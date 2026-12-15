package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.Tag;
import com.videosite.entity.Video;
import com.videosite.entity.VideoTag;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoTagMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 视频标签服务（ch27 内容发现）。
 * <p>
 * 标签是视频的内容元数据：一个视频有多个标签，同一视频内名称唯一、按 sort_order 排序。
 * 没有独立的"标签字典表"——标签随视频存在（{@code video_tags}），所以首页按**标签名**筛选，
 * 而不是按某个全局标签 id。
 */
@Service
public class VideoTagService {

    /** 单个视频最多保存的标签数量，防止滥用。 */
    public static final int MAX_TAGS_PER_VIDEO = 10;

    /** 标签名长度上限，与前端标签弹窗校验一致。 */
    public static final int MAX_TAG_NAME_LENGTH = 20;

    /** 首页标签栏固定的默认标签（换排序，不是筛选）。 */
    private static final Tag DEFAULT_LATEST = tag("最新", "latest");
    private static final Tag DEFAULT_VIEWS = tag("最多播放", "views");

    private final VideoTagMapper videoTagMapper;
    private final VideoMapper videoMapper;

    public VideoTagService(VideoTagMapper videoTagMapper, VideoMapper videoMapper) {
        this.videoTagMapper = videoTagMapper;
        this.videoMapper = videoMapper;
    }

    /** 查询某个视频的标签（按 sort_order 升序，同顺序按 id 升序）。 */
    public List<VideoTag> listByVideo(Long videoId) {
        return videoTagMapper.selectList(
                new LambdaQueryWrapper<VideoTag>()
                        .eq(VideoTag::getVideoId, videoId)
                        .orderByAsc(VideoTag::getSortOrder)
                        .orderByAsc(VideoTag::getId)
        );
    }

    /** 查询某个视频的标签名（按 sort_order 升序），供详情/编辑回显。 */
    public List<String> listTagNames(Long videoId) {
        return listByVideo(videoId).stream().map(VideoTag::getName).toList();
    }

    /** 批量查询多个视频的标签名，避免列表页 N+1。 */
    public java.util.Map<Long, List<String>> mapTagNames(List<Long> videoIds) {
        if (videoIds == null || videoIds.isEmpty()) {
            return java.util.Map.of();
        }
        List<VideoTag> rows = videoTagMapper.selectList(
                new LambdaQueryWrapper<VideoTag>()
                        .in(VideoTag::getVideoId, videoIds)
                        .orderByAsc(VideoTag::getSortOrder)
                        .orderByAsc(VideoTag::getId));
        java.util.Map<Long, List<String>> result = new java.util.HashMap<>();
        for (VideoTag row : rows) {
            result.computeIfAbsent(row.getVideoId(), k -> new ArrayList<>()).add(row.getName());
        }
        return result;
    }

    /**
     * 首页标签栏：默认标签（最新 / 最多播放）+ 全站出现过的视频标签名（去重，按首次出现顺序）。
     * <p>
     * ch29：video_tags 不带审核/可见性字段，必须显式关联 videos 套完整公开谓词，
     * 否则私密/待审/已下架视频的标签会泄进标签云（计数口径与 listDistinct 保持一致）。
     */
    public List<Tag> listDistinct() {
        List<Tag> result = new ArrayList<>();
        result.add(DEFAULT_LATEST);
        result.add(DEFAULT_VIEWS);
        Set<String> seen = new LinkedHashSet<>();
        for (VideoTag row : videoTagMapper.selectList(
                publicVideoTagWrapper().orderByAsc(VideoTag::getId))) {
            if (seen.add(row.getName())) {
                result.add(tag(row.getName(), null));
            }
        }
        return result;
    }

    /** 某个标签名下的视频数量，供标签栏显示热度。 */
    public long countVideosByTag(String name) {
        return videoTagMapper.selectCount(
                publicVideoTagWrapper().eq(VideoTag::getName, name));
    }

    /**
     * 只取公开视频标签的查询条件：video_id IN (公开视频 id)。
     * <p>
     * 用绑定参数的子查询（{0}/{1} 进 paramNameValuePairs），与 VideoService.getVideoList
     * 的标签筛选同款写法；is_deleted 在裸 SQL 里必须显式写出（@TableLogic 不作用于子查询）。
     */
    private LambdaQueryWrapper<VideoTag> publicVideoTagWrapper() {
        return new LambdaQueryWrapper<VideoTag>()
                .apply("video_id IN (SELECT id FROM videos WHERE is_deleted = 0 AND is_hidden = 0"
                                + " AND review_status = {0} AND visibility = {1})",
                        ReviewStatus.APPROVED, Visibility.PUBLIC);
    }

    /** 是否存在该视频下同名标签。 */
    public boolean existsByName(Long videoId, String name) {
        return videoTagMapper.selectCount(
                new LambdaQueryWrapper<VideoTag>()
                        .eq(VideoTag::getVideoId, videoId)
                        .eq(VideoTag::getName, name)
        ) > 0;
    }

    /**
     * 保存视频的标签：去重、跳过已存在的标签、按出现顺序分配 sort_order，最多 {@link #MAX_TAGS_PER_VIDEO} 个。
     *
     * @param videoId 视频 ID
     * @param tags    标签名列表（可带首尾空格）
     * @return 本次新写入的标签名（不含已存在的）
     * @throws IllegalArgumentException 标签超过上限、名称为空或过长
     */
    public List<String> saveTags(Long videoId, List<String> tags) {
        Set<String> unique = normalizeAndValidate(tags);
        if (unique.isEmpty()) {
            return List.of();
        }

        // 已存在的标签直接跳过，不重复写入
        Set<String> existingNames = listByVideo(videoId).stream()
                .map(VideoTag::getName)
                .collect(Collectors.toSet());

        return insertTags(videoId, unique, existingNames);
    }

    /**
     * 覆盖式保存：先校验、再删除旧标签、最后写入新标签（标签编辑用）。
     * <p>
     * 校验必须发生在删除之前——否则一次非法请求（超 10 个 / 名太长）会把已有标签删光。
     * 2026-12-13 实测就踩到了这一点：越权之后的两个失败用例把视频 9 的标签清空了。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<String> replaceTags(Long videoId, List<String> tags) {
        Set<String> unique = normalizeAndValidate(tags);
        deleteByVideo(videoId);
        if (unique.isEmpty()) {
            return List.of();
        }
        return insertTags(videoId, unique, Set.of());
    }

    /** 去重（保留首次出现顺序）、trim、校验长度与上限。非法输入抛 IllegalArgumentException。 */
    private Set<String> normalizeAndValidate(List<String> tags) {
        Set<String> unique = new LinkedHashSet<>();
        if (tags == null) {
            return unique;
        }
        for (String tag : tags) {
            if (tag == null) {
                continue;
            }
            String trimmed = tag.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() > MAX_TAG_NAME_LENGTH) {
                throw new IllegalArgumentException("标签名最多 " + MAX_TAG_NAME_LENGTH + " 个字符");
            }
            unique.add(trimmed);
        }
        if (unique.size() > MAX_TAGS_PER_VIDEO) {
            throw new IllegalArgumentException(
                    "单个视频最多 " + MAX_TAGS_PER_VIDEO + " 个标签，当前 " + unique.size() + " 个");
        }
        return unique;
    }

    private List<String> insertTags(Long videoId, Set<String> names, Set<String> skipNames) {
        List<String> created = new ArrayList<>();
        int order = skipNames.size();
        for (String name : names) {
            if (skipNames.contains(name)) {
                continue;
            }
            VideoTag tag = new VideoTag();
            tag.setVideoId(videoId);
            tag.setName(name);
            tag.setSortOrder(order++);
            tag.setCreatedAt(LocalDateTime.now());
            tag.setUpdatedAt(LocalDateTime.now());
            videoTagMapper.insert(tag);
            created.add(name);
        }
        return created;
    }

    /** 删除某个视频的全部标签。 */
    public void deleteByVideo(Long videoId) {
        videoTagMapper.delete(new LambdaQueryWrapper<VideoTag>()
                .eq(VideoTag::getVideoId, videoId));
    }

    /**
     * 校验视频归属：视频存在（未删除）且属于该用户。
     */
    public boolean isVideoOwner(Long videoId, Long userId) {
        if (videoId == null || userId == null) {
            return false;
        }
        Video video = videoMapper.selectById(videoId);
        return video != null
                && video.getUploaderId() != null
                && video.getUploaderId().equals(userId)
                && Integer.valueOf(0).equals(video.getIsDeleted());
    }

    private static Tag tag(String name, String sortBy) {
        Tag tag = new Tag();
        tag.setName(name);
        tag.setSortBy(sortBy);
        return tag;
    }
}
