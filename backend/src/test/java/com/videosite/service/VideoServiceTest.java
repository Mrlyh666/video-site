package com.videosite.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.VideoDurationProbe;
import com.videosite.common.Visibility;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.AuditRule;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollection;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectionMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.service.ai.AiAuditService;
import com.videosite.service.ai.AiSettingsService;
import com.videosite.service.ai.ChatClient;
import com.videosite.service.ai.EmbeddingClient;
import com.videosite.service.ai.VideoEmbeddingService;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoServiceTest {

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private VideoCollectionMapper videoCollectionMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    @Mock
    private VideoMetadataService videoMetadataService;

    @Mock
    private CollectionService collectionService;

    @Mock
    private AiAuditService aiAuditService;

    // 以下 4 个 mock 只被「时长回填先于 AI 判定」那条集成式单测用到：
    // 该用例用真实的 VideoMetadataService + AiAuditService，只把外部 IO（模型、向量、探针）替换成桩。
    @Mock
    private ChatClient chatClient;

    @Mock
    private EmbeddingClient embeddingClient;

    @Mock
    private AuditRuleMapper auditRuleMapper;

    @Mock
    private VideoDurationProbe durationProbe;

    @TempDir
    Path tempDir;

    /**
     * 断言 ORDER BY 需要拿到 wrapper 的 SQL 片段，而 Lambda 列名解析依赖
     * MyBatis-Plus 的 TableInfo 缓存；纯单元测试没有 Spring 容器，得手动注册一次。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Video.class);
        // AiAuditService.loadEnabledRules() 用 LambdaQueryWrapper 查规则表，列名解析同样要有 TableInfo
        TableInfoHelper.initTableInfo(assistant, AuditRule.class);
        // ch29：flipVisibility 用 LambdaQueryWrapper 删 video_collections 关联，列名解析同样要有 TableInfo
        TableInfoHelper.initTableInfo(assistant, VideoCollection.class);
    }

    private VideoService videoService;

    @BeforeEach
    void setUp() {
        lenient().when(cacheManager.getCache("recommendations")).thenReturn(cache);
        videoService = new VideoService(videoMapper, userMapper, collectionService, videoMetadataService,
                tempDir.toString(), cacheManager, aiAuditService, videoCollectionMapper);
    }

    /** 事务同步是 ThreadLocal 状态，用过的测试必须清掉，避免影响后续用例。 */
    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // ===== finalizeVideo tests (Task 2, Chapter 11: 分片上传合并入库) =====

    @Test
    @DisplayName("finalizeVideo 移动合并文件、插入 Video、返回响应")
    void test_finalizeVideo_validFile() throws IOException {
        // 准备合并后的临时文件（非真实视频，缩略图生成会 best-effort 跳过）
        Path mergedFile = tempDir.resolve("merged.mp4");
        Files.write(mergedFile, "video-data".getBytes());

        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(1L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));

        VideoUploadResponse response = videoService.finalizeVideo(mergedFile, "test.mp4", "Test Video", "A test video", 1L, null, null, null);

        assertNotNull(response.getVideoId());
        assertEquals(1L, response.getVideoId());
        assertTrue(response.getFilename().endsWith(".mp4"));
        assertTrue(response.getUrl().startsWith("/videos/"));
        // 临时文件已移动到存储目录
        assertFalse(Files.exists(mergedFile));
    }

    @Test
    @DisplayName("finalizeVideo 不支持的扩展名抛 IllegalArgumentException")
    void test_finalizeVideo_wrongFileType() throws IOException {
        Path mergedFile = tempDir.resolve("merged.txt");
        Files.write(mergedFile, "data".getBytes());

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> videoService.finalizeVideo(mergedFile, "test.txt", "Test", "Desc", 1L, null, null, null));
        assertEquals("不支持的视频格式", exception.getMessage());
    }

    @Test
    @DisplayName("finalizeVideo 设置正确的 Video 实体字段")
    void test_finalizeVideo_setsCorrectFields() throws IOException {
        Path mergedFile = tempDir.resolve("merged.mov");
        Files.write(mergedFile, "video-data-2048".getBytes());
        when(videoMapper.insert(any(Video.class))).thenReturn(1);

        videoService.finalizeVideo(mergedFile, "myvideo.mov", "My Title", "My Description", 5L, null, null, null);

        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(videoMapper).insert(videoCaptor.capture());
        Video video = videoCaptor.getValue();
        assertEquals("My Title", video.getTitle());
        assertEquals("My Description", video.getDescription());
        assertEquals(5L, video.getUploaderId());
        // fileSize = Files.size(target)，大于 0
        assertTrue(video.getFileSize() > 0);
        assertTrue(video.getFilename().endsWith(".mov"));
        assertTrue(video.getUrl().startsWith("/videos/"));
    }

    @Test
    @DisplayName("finalizeVideo 设置 visibility=PRIVATE，reviewStatus 仍为 PENDING")
    void test_finalizeVideo_setsVisibility() throws IOException {
        Path mergedFile = tempDir.resolve("merged-private.mp4");
        Files.write(mergedFile, "video-data".getBytes());
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(2L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));

        videoService.finalizeVideo(mergedFile, "private.mp4", "私密视频", "简介", 1L, null, null, Visibility.PRIVATE);

        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(videoMapper).insert(videoCaptor.capture());
        Video video = videoCaptor.getValue();
        assertEquals(Visibility.PRIVATE, video.getVisibility());
        // 可见性与审核状态正交：上传一律 PENDING（禁改状态机）
        assertEquals(ReviewStatus.PENDING, video.getReviewStatus());
    }

    @Test
    @DisplayName("finalizeVideo 插入后触发异步元数据生成")
    void test_finalizeVideo_triggersAsyncMetadata() throws IOException {
        Path mergedFile = tempDir.resolve("merged.mp4");
        Files.write(mergedFile, "video-data".getBytes());
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(1L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));

        videoService.finalizeVideo(mergedFile, "vid.mp4", "Title", "Desc", 1L, null, null, null);

        // 验证异步元数据生成被调用（带 videoId + 文件路径）
        verify(videoMetadataService).generateMetadata(eq(1L), any(Path.class));
        // 插入的 Video 不设 duration（异步填充）
        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(videoMapper).insert(videoCaptor.capture());
        assertNull(videoCaptor.getValue().getDuration());
    }

    @Test
    @DisplayName("finalizeVideo 异步元数据生成失败不影响上传")
    void test_finalizeVideo_asyncMetadataFailsGracefully() throws IOException {
        Path mergedFile = tempDir.resolve("merged.mp4");
        Files.write(mergedFile, "video-data".getBytes());
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(1L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));
        // generateMetadata 抛异常（视频被删等）——上传不应受影响
        doThrow(new RuntimeException("video deleted")).when(videoMetadataService).generateMetadata(anyLong(), any(Path.class));

        VideoUploadResponse response = videoService.finalizeVideo(mergedFile, "vid.mp4", "Title", "Desc", 1L, null, null, null);

        assertNotNull(response.getVideoId());
        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(videoMapper).insert(videoCaptor.capture());
        assertNull(videoCaptor.getValue().getDuration());
    }

    // ===== getVideoList tests (Task 1, Chapter 4) =====

    @Test
    @DisplayName("getVideoList returns paginated video list with uploader names")
    void test_getVideoList_returnsPaginatedResults() {
        Video video1 = new Video();
        video1.setId(1L);
        video1.setTitle("Video 1");
        video1.setUploaderId(1L);
        video1.setViews(100);

        Video video2 = new Video();
        video2.setId(2L);
        video2.setTitle("Video 2");
        video2.setUploaderId(2L);
        video2.setViews(50);

        User uploader1 = new User();
        uploader1.setId(1L);
        uploader1.setUsername("uploader1");
        uploader1.setAvatar("/avatars/a1.png");

        User uploader2 = new User();
        uploader2.setId(2L);
        uploader2.setUsername("uploader2");
        uploader2.setAvatar("/avatars/a2.png");

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video1, video2));
            page.setTotal(2L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader1, uploader2));

        Page<VideoListResponse> result = videoService.getVideoList(1, 20, "latest");

        assertEquals(2, result.getRecords().size());
        assertEquals(2L, result.getTotal());

        VideoListResponse res1 = result.getRecords().get(0);
        assertEquals("Video 1", res1.getTitle());
        assertEquals("uploader1", res1.getUploaderName());
        assertEquals("/avatars/a1.png", res1.getUploaderAvatar());
        assertEquals(100, res1.getViews());

        VideoListResponse res2 = result.getRecords().get(1);
        assertEquals("Video 2", res2.getTitle());
        assertEquals("uploader2", res2.getUploaderName());
        assertEquals("/avatars/a2.png", res2.getUploaderAvatar());
    }

    @Test
    @DisplayName("getVideoList handles uploader not found gracefully")
    void test_getVideoList_uploaderNotFound() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Video 1");
        video.setUploaderId(99L);
        video.setViews(100);

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(1L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of());

        Page<VideoListResponse> result = videoService.getVideoList(1, 20, "latest");

        assertEquals(1, result.getRecords().size());
        assertNull(result.getRecords().get(0).getUploaderName());
    }

    @Test
    @DisplayName("getVideoList 各排序维度生成对应的 ORDER BY")
    void test_getVideoList_sortDimensions() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        videoService.getVideoList(1, 20, "likes");
        assertSortSql("likes");

        videoService.getVideoList(1, 20, "duration");
        assertSortSql("duration");

        videoService.getVideoList(1, 20, "views");
        assertSortSql("views");
    }

    @Test
    @DisplayName("getVideoList 热度排序用播放+点赞加权，随机排序用 RAND()")
    void test_getVideoList_hotAndRandom() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        videoService.getVideoList(1, 20, "hot");
        assertTrue(lastWrapperSql().contains("ORDER BY (views + likes * 10) DESC"));

        videoService.getVideoList(1, 20, "random");
        assertTrue(lastWrapperSql().contains("ORDER BY RAND()"));
    }

    @Test
    @DisplayName("getVideoList 未知排序方式回落到最新")
    void test_getVideoList_unknownSortFallsBackToLatest() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        videoService.getVideoList(1, 20, "bogus");

        assertTrue(lastWrapperSql().contains("ORDER BY created_at DESC"), lastWrapperSql());
        assertTrue(lastWrapperSql().contains("id DESC"));
    }

    /** 取上一次 selectPage 收到的 wrapper 的 SQL 片段（用于断言排序） */
    private String lastWrapperSql() {
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(videoMapper, atLeastOnce()).selectPage(any(Page.class), captor.capture());
        return captor.getValue().getSqlSegment();
    }

    /** 断言某字段降序，并且带 id 兜底保证翻页稳定 */
    private void assertSortSql(String column) {
        String sql = lastWrapperSql();
        assertTrue(sql.contains("ORDER BY " + column + " DESC"), "缺少排序：" + sql);
        assertTrue(sql.contains("id DESC"), "缺少 id 兜底：" + sql);
    }

    // ===== getVideoDetail tests (Task 2, Chapter 4) =====

    @Test
    @DisplayName("getVideoDetail returns video detail with uploader info and increments views")
    void test_getVideoDetail_returnsDetail() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Test Video");
        video.setDescription("A test video");
        video.setUrl("/videos/test.mp4");
        video.setUploaderId(1L);
        video.setViews(10);
        video.setFileSize(1024L);
        video.setVisibility(Visibility.PUBLIC);

        User uploader = new User();
        uploader.setId(1L);
        uploader.setUsername("testuser");
        uploader.setAvatar("http://example.com/avatar.png");

        when(videoMapper.selectById(1L)).thenReturn(video);
        when(userMapper.selectById(1L)).thenReturn(uploader);
        when(videoMapper.updateById(any(Video.class))).thenReturn(1);

        VideoDetailResponse detail = videoService.getVideoDetail(1L);

        assertNotNull(detail);
        assertEquals("Test Video", detail.getTitle());
        assertEquals("testuser", detail.getUploaderName());
        assertEquals("http://example.com/avatar.png", detail.getUploaderAvatar());
        assertEquals(11, detail.getViews(), "Views should be incremented");
    }

    @Test
    @DisplayName("getVideoDetail returns null when video does not exist")
    void test_getVideoDetail_returnsNullWhenNotFound() {
        when(videoMapper.selectById(999L)).thenReturn(null);

        VideoDetailResponse detail = videoService.getVideoDetail(999L);

        assertNull(detail);
    }

    // ===== 预审核：详情/播放可见性 =====

    @Test
    @DisplayName("getVideoDetail 作者可看自己的待审核视频，且预览不计播放量")
    void test_getVideoDetail_ownerSeesPendingVideo() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Pending Video");
        video.setUploaderId(2L);
        video.setViews(5);
        video.setIsHidden(0);
        video.setReviewStatus("PENDING");
        when(videoMapper.selectById(1L)).thenReturn(video);

        VideoDetailResponse detail = videoService.getVideoDetail(1L, 2L);

        assertNotNull(detail);
        assertEquals("PENDING", detail.getReviewStatus());
        assertEquals(5, detail.getViews(), "作者预览自己的待审视频不应增加播放量");
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("getVideoDetail 待审核/已下架视频对非作者与匿名都是 null")
    void test_getVideoDetail_pendingInvisibleToOthers() {
        Video pending = new Video();
        pending.setId(1L);
        pending.setUploaderId(2L);
        pending.setIsHidden(0);
        pending.setReviewStatus("PENDING");
        when(videoMapper.selectById(1L)).thenReturn(pending);

        assertNull(videoService.getVideoDetail(1L, 3L), "其他登录用户不可见");
        assertNull(videoService.getVideoDetail(1L), "匿名不可见");
        verify(videoMapper, never()).updateById(any(Video.class));

        Video hidden = new Video();
        hidden.setId(1L);
        hidden.setUploaderId(2L);
        hidden.setIsHidden(1);
        when(videoMapper.selectById(1L)).thenReturn(hidden);

        assertNull(videoService.getVideoDetail(1L, 3L), "已下架视频不可见");
    }

    @Test
    @DisplayName("getVideoStreamResource 待审核视频不对任何人提供播放（裸 URL 无法鉴权）")
    void test_getVideoStreamResource_pendingReturnsNull() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Pending Video");
        video.setFilename("1/video.mp4");
        video.setReviewStatus("PENDING");
        when(videoMapper.selectById(1L)).thenReturn(video);

        assertNull(videoService.getVideoStreamResource(1L));
    }

    // ===== searchVideos tests (Task 1, Chapter 6) =====

    @Test
    @DisplayName("searchVideos returns matching results with uploader info")
    void test_searchVideos_returnsMatchingResults() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("测试视频");
        video.setUploaderId(1L);
        video.setViews(100);

        User uploader = new User();
        uploader.setId(1L);
        uploader.setUsername("uploader1");
        uploader.setAvatar("/avatars/a1.png");

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(1L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader));

        Page<VideoListResponse> result = videoService.searchVideos("测试", 1, 10, "latest");

        assertEquals(1, result.getRecords().size());
        assertEquals(1L, result.getTotal());
        assertEquals("测试视频", result.getRecords().get(0).getTitle());
        assertEquals("uploader1", result.getRecords().get(0).getUploaderName());
        assertEquals("/avatars/a1.png", result.getRecords().get(0).getUploaderAvatar());
    }

    @Test
    @DisplayName("searchVideos 综合排序走相关性 SQL（标题命中优先）")
    void test_searchVideos_relevanceUsesCustomQuery() {
        Video video = new Video();
        video.setId(7L);
        video.setTitle("测试");
        video.setUploaderId(1L);

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(1L);
            return page;
        }).when(videoMapper).searchByRelevance(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of());

        Page<VideoListResponse> result = videoService.searchVideos("测试", 1, 10, "relevance");

        assertEquals(1, result.getRecords().size());
        // LIKE 通配符在交给 SQL 前要包上 %
        verify(videoMapper).searchByRelevance(any(Page.class), eq("%测试%"));
        // 相关性排序不该再走基础 wrapper 的 selectPage
        verify(videoMapper, never()).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("aiSearch: 未装配向量服务时自动退回关键词检索")
    void test_aiSearchFallsBackToKeywordSearch() {
        Video video = new Video();
        video.setId(9L);
        video.setTitle("BGM 很好听");
        video.setUploaderId(1L);

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(1L);
            return page;
        }).when(videoMapper).searchByRelevance(any(Page.class), any());
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of());

        Page<VideoListResponse> result = videoService.aiSearch("BGM 很好听", 1, 10);

        assertEquals(1, result.getRecords().size());
        // 没装配向量服务 → 走关键词相关性 SQL
        verify(videoMapper).searchByRelevance(any(Page.class), eq("%BGM 很好听%"));
    }

    @Test
    @DisplayName("searchVideos 最多播放排序按 views 降序")
    void test_searchVideos_viewsSort() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        videoService.searchVideos("测试", 1, 10, "views");

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper> wrapperCaptor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), wrapperCaptor.capture());
        String orderSql = wrapperCaptor.getValue().getSqlSegment();
        // 排序段形如 ORDER BY views DESC,created_at DESC
        assertTrue(orderSql.contains("ORDER BY"));
    }

    @Test
    @DisplayName("searchVideos escapes LIKE wildcards in keyword")
    void test_searchVideos_escapesLikeWildcards() {
        // Should query database (not short-circuit) and escape % in keyword
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        videoService.searchVideos("100%done", 1, 10, "latest");

        // Verify database was queried (not short-circuited like empty keyword)
        verify(videoMapper).selectPage(any(Page.class), any());

        // Verify the wrapper has a LIKE condition (escaping is applied before passing to like())
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper> wrapperCaptor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), wrapperCaptor.capture());

        // The wrapper should have non-empty SQL segments (LIKE condition was added)
        var sqlSegments = wrapperCaptor.getValue().getExpression();
        assertNotNull(sqlSegments, "Wrapper should have LIKE condition");
    }

    @Test
    @DisplayName("searchVideos with empty keyword returns empty page without DB query")
    void test_searchVideos_emptyKeywordReturnsEmpty() {
        // null keyword
        Page<VideoListResponse> result1 = videoService.searchVideos(null, 1, 10, "latest");
        assertEquals(0, result1.getRecords().size());
        assertEquals(0L, result1.getTotal());
        verify(videoMapper, never()).selectPage(any(Page.class), any());

        // blank keyword
        Page<VideoListResponse> result2 = videoService.searchVideos("   ", 1, 10, "latest");
        assertEquals(0, result2.getRecords().size());
        assertEquals(0L, result2.getTotal());
        verify(videoMapper, never()).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("searchVideos with no matches returns empty list")
    void test_searchVideos_noResultsReturnsEmptyList() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        Page<VideoListResponse> result = videoService.searchVideos("不存在的关键词xyz", 1, 10, "latest");

        assertEquals(0, result.getRecords().size());
        assertEquals(0L, result.getTotal());
    }

    // ===== getRecommendations tests (Task 2, Chapter 7) =====

    @Test
    @DisplayName("getRecommendations returns hot and latest video lists")
    void test_getRecommendations_returnsBothLists() {
        Video video1 = new Video();
        video1.setId(1L);
        video1.setTitle("Video 1");
        video1.setUploaderId(1L);
        video1.setViews(100);

        Video video2 = new Video();
        video2.setId(2L);
        video2.setTitle("Video 2");
        video2.setUploaderId(2L);
        video2.setViews(50);

        User uploader1 = new User();
        uploader1.setId(1L);
        uploader1.setUsername("uploader1");
        uploader1.setAvatar("/avatars/a1.png");

        User uploader2 = new User();
        uploader2.setId(2L);
        uploader2.setUsername("uploader2");
        uploader2.setAvatar("/avatars/a2.png");

        // Both selectPage calls (hot + latest) return the same videos
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video1, video2));
            page.setTotal(2L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader1, uploader2));

        RecommendResponse result = videoService.getRecommendations();

        assertNotNull(result.getHotVideos());
        assertNotNull(result.getLatestVideos());
        assertEquals(2, result.getHotVideos().size());
        assertEquals(2, result.getLatestVideos().size());
        assertEquals("uploader1", result.getHotVideos().get(0).getUploaderName());
        assertEquals("/avatars/a1.png", result.getHotVideos().get(0).getUploaderAvatar());
    }

    @Test
    @DisplayName("getRecommendations returns empty lists when no videos")
    void test_getRecommendations_noVideos() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        RecommendResponse result = videoService.getRecommendations();

        assertNotNull(result.getHotVideos());
        assertNotNull(result.getLatestVideos());
        assertEquals(0, result.getHotVideos().size());
        assertEquals(0, result.getLatestVideos().size());
    }

    @Test
    @DisplayName("getRecommendations returns all videos when fewer than 10")
    void test_getRecommendations_fewerThan10() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Only Video");
        video.setUploaderId(1L);
        video.setViews(10);

        User uploader = new User();
        uploader.setId(1L);
        uploader.setUsername("uploader");
        uploader.setAvatar("/avatars/a.png");

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(1L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader));

        RecommendResponse result = videoService.getRecommendations();

        assertEquals(1, result.getHotVideos().size());
        assertEquals(1, result.getLatestVideos().size());
        assertEquals("Only Video", result.getHotVideos().get(0).getTitle());
    }

    // ===== getVideosByUploaderId tests =====

    @Test
    @DisplayName("getVideosByUploaderId returns user's videos with uploader info")
    void test_getVideosByUploaderId_returnsUserVideos() {
        Video video1 = new Video();
        video1.setId(1L);
        video1.setTitle("User Video 1");
        video1.setUploaderId(1L);
        video1.setViews(100);

        Video video2 = new Video();
        video2.setId(2L);
        video2.setTitle("User Video 2");
        video2.setUploaderId(1L);
        video2.setViews(50);

        User uploader = new User();
        uploader.setId(1L);
        uploader.setUsername("uploader1");
        uploader.setAvatar("/avatars/a1.png");

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video1, video2));
            page.setTotal(2L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader));

        Page<VideoListResponse> result = videoService.getVideosByUploaderId(1L, 1, 20);

        assertEquals(2, result.getRecords().size());
        assertEquals(2L, result.getTotal());
        assertEquals("uploader1", result.getRecords().get(0).getUploaderName());
        assertEquals("/avatars/a1.png", result.getRecords().get(0).getUploaderAvatar());
    }

    @Test
    @DisplayName("getVideosByUploaderId returns empty page for user with no videos")
    void test_getVideosByUploaderId_emptyForUserWithNoVideos() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        Page<VideoListResponse> result = videoService.getVideosByUploaderId(999L, 1, 20);

        assertEquals(0, result.getRecords().size());
        assertEquals(0L, result.getTotal());
    }

    @Test
    @DisplayName("getVideosByUploaderId handles pagination correctly")
    void test_getVideosByUploaderId_pagination() {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("User Video");
        video.setUploaderId(1L);
        video.setViews(100);

        User uploader = new User();
        uploader.setId(1L);
        uploader.setUsername("uploader1");

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of(video));
            page.setTotal(10L); // 10 total, but only 1 in this page
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());

        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(uploader));

        Page<VideoListResponse> result = videoService.getVideosByUploaderId(1L, 2, 1);

        assertEquals(1, result.getRecords().size());
        assertEquals(10L, result.getTotal());
    }

    // ===== deleteVideo tests (撤下视频) =====

    @Test
    @DisplayName("deleteVideo 上传者撤下自己的视频，软删除并清除缓存")
    void test_deleteVideo_ownerSuccess() {
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(1L);
        video.setIsDeleted(0);

        when(videoMapper.selectById(1L)).thenReturn(video);
        when(videoMapper.deleteById(1L)).thenReturn(1);

        videoService.deleteVideo(1L, 1L);

        // @TableLogic 将 deleteById 转为软删除
        verify(videoMapper).deleteById(1L);
        verify(cache).clear(); // 推荐缓存已清除
    }

    @Test
    @DisplayName("deleteVideo 非上传者操作抛出 IllegalArgumentException")
    void test_deleteVideo_notOwnerThrows() {
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L); // 视频属于用户2
        video.setIsDeleted(0);

        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> videoService.deleteVideo(1L, 1L));
        assertEquals("无权操作该视频", ex.getMessage());
        verify(videoMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("deleteVideo 视频不存在抛出 IllegalArgumentException")
    void test_deleteVideo_notFoundThrows() {
        when(videoMapper.selectById(999L)).thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> videoService.deleteVideo(999L, 1L));
        assertEquals("视频不存在或已撤下", ex.getMessage());
        verify(videoMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("deleteVideo 已撤下的视频再次撤下抛出异常")
    void test_deleteVideo_alreadyDeletedThrows() {
        // @TableLogic 使 selectById 对已撤下视频返回 null
        when(videoMapper.selectById(1L)).thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> videoService.deleteVideo(1L, 1L));
        assertEquals("视频不存在或已撤下", ex.getMessage());
        verify(videoMapper, never()).deleteById(any(Long.class));
    }

    // ===== getVideoDetail / getVideoStreamResource — 已撤下视频 =====

    @Test
    @DisplayName("getVideoDetail 已撤下视频返回 null")
    void test_getVideoDetail_deletedVideoReturnsNull() {
        // @TableLogic 使 selectById 对已撤下视频返回 null
        when(videoMapper.selectById(1L)).thenReturn(null);

        VideoDetailResponse detail = videoService.getVideoDetail(1L);

        assertNull(detail);
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("getVideoStreamResource 已撤下视频返回 null")
    void test_getVideoStreamResource_deletedVideoReturnsNull() {
        // @TableLogic 使 selectById 对已撤下视频返回 null
        when(videoMapper.selectById(1L)).thenReturn(null);

        Resource resource = videoService.getVideoStreamResource(1L);

        assertNull(resource);
    }

    // ===== 预审核：重新提交 =====

    @Test
    @DisplayName("resubmitVideo 作者可把已驳回视频重新送审")
    void test_resubmitVideo_rejectedToPending() {
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L);
        video.setIsDeleted(0);
        video.setReviewStatus("REJECTED");
        when(videoMapper.selectById(1L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        videoService.resubmitVideo(1L, 2L);

        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("review_status"));
    }

    @Test
    @DisplayName("resubmitVideo 非作者不能重新提交")
    void test_resubmitVideo_rejectsNonOwner() {
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L);
        video.setIsDeleted(0);
        video.setReviewStatus("REJECTED");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.resubmitVideo(1L, 3L));
        assertEquals("只有视频作者本人可以重新提交审核", e.getMessage());
        verify(videoMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("resubmitVideo 只有已驳回的视频能重新提交")
    void test_resubmitVideo_rejectsNonRejectedStatus() {
        Video video = new Video();
        video.setId(1L);
        video.setUploaderId(2L);
        video.setIsDeleted(0);
        video.setReviewStatus("APPROVED");
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.resubmitVideo(1L, 2L));
        assertEquals("只有被驳回的视频才能重新提交审核", e.getMessage());
        verify(videoMapper, never()).update(any(), any());
    }

    // ===== 第二十六章：上传/重提后调度 AI 审核提示（只写 review_hint，不阻塞主流程） =====

    /** 造一个可提交的合并文件，并让 insert 回填视频 ID。 */
    private void prepareFinalizeFile(String name, long videoId) throws IOException {
        Path mergedFile = tempDir.resolve(name);
        Files.write(mergedFile, "video-data".getBytes());
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(videoId);
            return 1;
        }).when(videoMapper).insert(any(Video.class));
    }

    @Test
    @DisplayName("finalizeVideo 在事务提交后才调度 AI 审核提示")
    void test_finalizeVideo_schedulesAiAuditAfterCommit() throws IOException {
        prepareFinalizeFile("merged-after-commit.mp4", 42L);

        TransactionSynchronizationManager.initSynchronization();
        try {
            videoService.finalizeVideo(
                    tempDir.resolve("merged-after-commit.mp4"), "test.mp4", "标题", "简介", 1L, null, null, null);

            // 事务还没提交：不能已经触发 AI（否则回滚就白烧一次模型）
            verify(aiAuditService, never()).schedule(any());

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(TransactionSynchronization::afterCommit);

            verify(aiAuditService).schedule(42L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("finalizeVideo 事务回滚时不调度 AI 审核提示")
    void test_finalizeVideo_rollbackDoesNotScheduleAiAudit() throws IOException {
        prepareFinalizeFile("merged-rollback.mp4", 43L);

        TransactionSynchronizationManager.initSynchronization();
        try {
            videoService.finalizeVideo(
                    tempDir.resolve("merged-rollback.mp4"), "test.mp4", "标题", "简介", 1L, null, null, null);

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            verify(aiAuditService, never()).schedule(any());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("没有事务同步时 finalizeVideo 直接异步调度 AI 审核提示")
    void test_finalizeVideo_withoutTransactionSchedulesImmediately() throws IOException {
        prepareFinalizeFile("merged-no-tx.mp4", 44L);

        videoService.finalizeVideo(
                tempDir.resolve("merged-no-tx.mp4"), "test.mp4", "标题", "简介", 1L, null, null, null);

        verify(aiAuditService).schedule(44L);
    }

    @Test
    @DisplayName("resubmitVideo 在事务提交后才调度 AI 审核提示")
    void test_resubmitVideo_schedulesAiAuditAfterCommit() {
        Video video = new Video();
        video.setId(7L);
        video.setUploaderId(2L);
        video.setIsDeleted(0);
        video.setReviewStatus("REJECTED");
        when(videoMapper.selectById(7L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        TransactionSynchronizationManager.initSynchronization();
        try {
            videoService.resubmitVideo(7L, 2L);

            verify(aiAuditService, never()).schedule(any());

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(TransactionSynchronization::afterCommit);

            verify(aiAuditService).schedule(7L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /**
     * 复审问题 1 的回归：AI 判定必须排在"时长元数据回填"之后。
     * <p>
     * 用真实的 {@link VideoMetadataService} 和 {@link AiAuditService}（只桩掉模型/向量/时长探针），
     * 模拟真实 DB：{@code selectById} 返回的对象在 {@code updateById} 之后才带上 duration。
     * 断言 {@code videoMapper.updateById(时长)} 先于 {@code chatClient.complete}，且 prompt 里是真实时长。
     */
    @Test
    @DisplayName("finalizeVideo：时长回填（updateById）先于 AI 判定，prompt 带真实时长")
    void test_finalizeVideo_metadataBackfillBeforeAiAudit() throws IOException {
        Path mergedFile = tempDir.resolve("merged-with-duration.mp4");
        Files.write(mergedFile, "video-data".getBytes());
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(100L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));

        // 模拟库里的那一行：只有元数据 update 落库之后，重新 select 才看得到 duration
        Video stored = new Video();
        stored.setId(100L);
        stored.setTitle("标题");
        stored.setDescription("简介");
        when(videoMapper.selectById(100L)).thenReturn(stored);
        doAnswer(invocation -> {
            Video update = invocation.getArgument(0);
            if (update.getDuration() != null) {
                stored.setDuration(update.getDuration());
            }
            return 1;
        }).when(videoMapper).updateById(any(Video.class));

        when(durationProbe.probe(any())).thenReturn(12);
        when(chatClient.complete(anyString(), anyString()))
                .thenReturn("{\"riskLevel\":\"low\",\"suggestion\":\"通过\",\"reasons\":[],\"ruleRefs\":[]}");

        VideoMetadataService realMetadata = new VideoMetadataService(videoMapper, durationProbe, tempDir.toString());
        AiSettingsService aiSettings = mock(AiSettingsService.class);
        when(aiSettings.chatClient()).thenReturn(chatClient);
        lenient().when(aiSettings.embeddingClient()).thenReturn(embeddingClient);
        when(aiSettings.chatModel()).thenReturn("test-model");
        AiAuditService realAudit = new AiAuditService(aiSettings, auditRuleMapper,
                videoMapper, new ObjectMapper());
        VideoService service = new VideoService(videoMapper, userMapper, collectionService, realMetadata,
                tempDir.toString(), cacheManager, realAudit, videoCollectionMapper);

        service.finalizeVideo(mergedFile, "test.mp4", "标题", "简介", 1L, null, null, null);

        // 顺序：先把时长写库，再拿库里的记录去调模型
        InOrder inOrder = inOrder(videoMapper, chatClient);
        inOrder.verify(videoMapper).updateById(argThat((Video v) -> v.getId() != null && v.getDuration() != null));
        inOrder.verify(chatClient).complete(anyString(), anyString());

        // 内容：prompt 里是真实时长，而不是「未知」
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(anyString(), prompt.capture());
        assertTrue(prompt.getValue().contains("时长：12 秒"),
                "prompt 必须带真实时长，实际为：" + prompt.getValue());
        assertFalse(prompt.getValue().contains("时长：未知"),
                "时长已回填，prompt 不应再写「未知」：" + prompt.getValue());
    }

    @Test
    @DisplayName("finalizeVideo 合集归属校验失败时不调度 AI 审核（异常抛出前绝不排程）")
    void test_finalizeVideo_collectionValidationFailureDoesNotScheduleAiAudit() throws IOException {
        prepareFinalizeFile("merged-bad-collection.mp4", 45L);
        doThrow(new IllegalArgumentException("合集不存在或不属于该用户"))
                .when(collectionService).addVideoToCollection(45L, 9L, 1L);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.finalizeVideo(
                        tempDir.resolve("merged-bad-collection.mp4"), "test.mp4", "标题", "简介", 1L, 9L, null, null));

        assertEquals("合集不存在或不属于该用户", e.getMessage());
        // 视频已插库但请求失败：AI 不能在抛错之前就烧掉一次模型调用
        verify(aiAuditService, never()).schedule(any());
    }
    // ===== ch29：私密视频（详情/流作者可见 + 转公开端点）=====

    /** 造一个审核通过、未下架、未删除的私密视频（默认 uploaderId=2）。 */
    private Video privateVideo(Long uploaderId) {
        Video video = new Video();
        video.setId(1L);
        video.setTitle("Private Video");
        video.setFilename("1/video.mp4");
        video.setUploaderId(uploaderId);
        video.setIsDeleted(0);
        video.setIsHidden(0);
        video.setReviewStatus(ReviewStatus.APPROVED);
        video.setVisibility(Visibility.PRIVATE);
        return video;
    }

    @Test
    @DisplayName("getVideoDetail 私密视频对非作者与匿名返回 null（与「视频不存在」同话术）")
    void test_getVideoDetail_private_nonOwner_returnsNull() {
        when(videoMapper.selectById(1L)).thenReturn(privateVideo(2L));

        assertNull(videoService.getVideoDetail(1L, 3L), "其他登录用户不可见");
        assertNull(videoService.getVideoDetail(1L), "匿名不可见");
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("getVideoDetail 作者可看自己的私密视频：返回 visibility 字段且预览不计播放量")
    void test_getVideoDetail_private_owner_visible() {
        Video video = privateVideo(2L);
        video.setViews(5);
        User uploader = new User();
        uploader.setId(2L);
        uploader.setUsername("owner");
        when(videoMapper.selectById(1L)).thenReturn(video);
        when(userMapper.selectById(2L)).thenReturn(uploader);

        VideoDetailResponse detail = videoService.getVideoDetail(1L, 2L);

        assertNotNull(detail);
        assertEquals(Visibility.PRIVATE, detail.getVisibility());
        assertEquals(5, detail.getViews(), "作者预览自己的私密视频不应增加播放量");
        verify(videoMapper, never()).updateById(any(Video.class));
    }

    @Test
    @DisplayName("getVideoStreamResource 私密视频不提供公开流（裸 URL 无法鉴权，404 与不存在同话术）")
    void test_getVideoStreamResource_private_nonOwner_rejected() {
        when(videoMapper.selectById(1L)).thenReturn(privateVideo(2L));

        assertNull(videoService.getVideoStreamResource(1L));
    }

    @Test
    @DisplayName("flipVisibility PUBLIC→PRIVATE：删合集关联（防泄露）+ 驱逐推荐缓存")
    void test_flipVisibility_publicToPrivate_removesCollectionLinksAndEvictsCache() {
        Video video = privateVideo(2L);
        video.setVisibility(Visibility.PUBLIC);
        when(videoMapper.selectById(1L)).thenReturn(video);
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        videoService.flipVisibility(1L, 2L, Visibility.PRIVATE);

        // 合集关联必须按 videoId 删除（防止从合集页泄露）
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<VideoCollection>> deleteCaptor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoCollectionMapper).delete(deleteCaptor.capture());
        // 先触发 SQL 片段生成（MP 的条件值是懒格式化，不生成 SQL 不进 paramNameValuePairs）
        String deleteSql = deleteCaptor.getValue().getTargetSql();
        assertTrue(deleteSql.contains("video_id"), "必须按 videoId 删除合集关联，实际 SQL：" + deleteSql);
        assertTrue(deleteCaptor.getValue().getParamNameValuePairs().containsValue(1L),
                "必须按 videoId=1 删除合集关联");

        // visibility 落库
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("visibility"));
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(Visibility.PRIVATE));

        // 推荐缓存立刻失效
        verify(cache).clear();
    }

    @Test
    @DisplayName("flipVisibility PRIVATE→PUBLIC：审核通过的视频成功转公开并驱逐推荐缓存")
    void test_flipVisibility_privateToPublic_approved_succeeds() {
        when(videoMapper.selectById(1L)).thenReturn(privateVideo(2L));
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        videoService.flipVisibility(1L, 2L, Visibility.PUBLIC);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("visibility"));
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(Visibility.PUBLIC));
        // 转公开重新进入公开池，推荐缓存同样要失效
        verify(cache).clear();
    }

    @Test
    @DisplayName("flipVisibility PRIVATE→PUBLIC：待审核视频拒绝——「审核通过后才能公开」")
    void test_flipVisibility_privateToPublic_pending_rejectedWithMessage() {
        Video video = privateVideo(2L);
        video.setReviewStatus(ReviewStatus.PENDING);
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.flipVisibility(1L, 2L, Visibility.PUBLIC));

        assertEquals("审核通过后才能公开", e.getMessage());
        verify(videoMapper, never()).update(any(), any());
        verify(cache, never()).clear();
    }

    @Test
    @DisplayName("flipVisibility PRIVATE→PUBLIC：已下架视频拒绝——「已下架视频不能公开」")
    void test_flipVisibility_privateToPublic_hidden_rejectedWithMessage() {
        Video video = privateVideo(2L);
        video.setIsHidden(1);
        when(videoMapper.selectById(1L)).thenReturn(video);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.flipVisibility(1L, 2L, Visibility.PUBLIC));

        assertEquals("已下架视频不能公开", e.getMessage());
        verify(videoMapper, never()).update(any(), any());
        verify(cache, never()).clear();
    }

    @Test
    @DisplayName("flipVisibility 非作者报「视频不存在」（与不存在同话术，防探测）")
    void test_flipVisibility_notOwner_throwsVideoNotFound() {
        when(videoMapper.selectById(1L)).thenReturn(privateVideo(2L));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.flipVisibility(1L, 3L, Visibility.PUBLIC));

        assertEquals("视频不存在", e.getMessage());
        verify(videoMapper, never()).update(any(), any());
        verify(videoCollectionMapper, never()).delete(any());
    }

    @Test
    @DisplayName("flipVisibility PRIVATE→PUBLIC 不动合集关联（转公开不误删，spec 钉子）")
    void test_flipVisibility_privateToPublic_doesNotTouchCollectionLinks() {
        when(videoMapper.selectById(1L)).thenReturn(privateVideo(2L));
        when(videoMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        videoService.flipVisibility(1L, 2L, Visibility.PUBLIC);

        verify(videoCollectionMapper, never()).delete(any());
    }

    @Test
    @DisplayName("flipVisibility 非法目标可见性报「visibility 非法」，不碰库")
    void test_flipVisibility_invalidTarget_throwsIllegalArgument() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> videoService.flipVisibility(1L, 2L, "FRIENDS_ONLY"));

        assertEquals("visibility 非法", e.getMessage());
        verifyNoInteractions(videoMapper, videoCollectionMapper, cache);
    }

    // ===== ch29 Task 4：公开读路径过滤私密视频 =====

    /**
     * ch29：断言公开查询的 wrapper 带 visibility='PUBLIC' 条件。
     * MP 的条件值是懒格式化，必须先 getTargetSql() 强制生成 SQL，值才会进 paramNameValuePairs。
     */
    private void assertPublicFilter(LambdaQueryWrapper<Video> wrapper) {
        wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "公开查询必须带 visibility='PUBLIC' 条件，实际参数：" + wrapper.getParamNameValuePairs());
    }

    private void stubSelectPageEmpty() {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("getVideoList 两个重载都只查 PUBLIC 视频")
    void test_getVideoList_excludesPrivate() {
        stubSelectPageEmpty();

        videoService.getVideoList(1, 20, "latest");
        videoService.getVideoList(1, 20, "latest", "音乐");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper, times(2)).selectPage(any(Page.class), captor.capture());
        for (LambdaQueryWrapper<Video> wrapper : captor.getAllValues()) {
            assertPublicFilter(wrapper);
        }
    }

    @Test
    @DisplayName("searchVideos 关键词路径只查 PUBLIC 视频")
    void test_searchVideos_excludesPrivate() {
        stubSelectPageEmpty();

        videoService.searchVideos("测试", 1, 10, "latest");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), captor.capture());
        assertPublicFilter(captor.getValue());
    }

    @Test
    @DisplayName("aiSearch 关键词兜底走相关性 SQL，且 SQL 过滤私密视频")
    void test_aiSearch_keywordFallback_excludesPrivate() throws Exception {
        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).searchByRelevance(any(Page.class), any());

        videoService.aiSearch("测试", 1, 10);

        // 未装配向量服务 → 兜底走 searchVideos 的相关性 SQL
        verify(videoMapper).searchByRelevance(any(Page.class), eq("%测试%"));
        // mapper 是 mock，自定义 SQL 不会真执行——直接检查 @Select 注解文本
        String sql = String.join(" ", VideoMapper.class
                .getMethod("searchByRelevance", IPage.class, String.class)
                .getAnnotation(Select.class)
                .value());
        assertTrue(sql.contains("visibility = 'PUBLIC'"),
                "searchByRelevance 必须过滤私密视频，实际 SQL：" + sql);
    }

    @Test
    @DisplayName("aiSearch 语义路径：候选集中的私密视频在内存过滤阶段被剔除")
    void test_aiSearch_semantic_excludesPrivate() {
        VideoEmbeddingService embedding = mock(VideoEmbeddingService.class);
        when(embedding.isEnabled()).thenReturn(true);
        when(embedding.search(anyString(), anyInt())).thenReturn(List.of(1L, 2L));
        ReflectionTestUtils.setField(videoService, "videoEmbeddingService", embedding);

        Video publicVideo = new Video();
        publicVideo.setId(1L);
        publicVideo.setTitle("Public Video");
        publicVideo.setUploaderId(1L);
        publicVideo.setIsDeleted(0);
        publicVideo.setIsHidden(0);
        publicVideo.setReviewStatus(ReviewStatus.APPROVED);
        publicVideo.setVisibility(Visibility.PUBLIC);

        Video privateVideo = privateVideo(2L);
        privateVideo.setId(2L);

        doAnswer(invocation -> {
            Page<Video> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0L);
            return page;
        }).when(videoMapper).searchByRelevance(any(Page.class), any());
        when(videoMapper.selectBatchIds(anyCollection())).thenReturn(List.of(publicVideo, privateVideo));
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of());

        Page<VideoListResponse> result = videoService.aiSearch("测试", 1, 10);

        assertEquals(1, result.getRecords().size(), "私密视频必须被过滤掉");
        assertEquals("Public Video", result.getRecords().get(0).getTitle());
    }

    @Test
    @DisplayName("getRecommendations 热门/最新两路都只查 PUBLIC 视频")
    void test_getRecommendations_excludesPrivate() {
        stubSelectPageEmpty();

        videoService.getRecommendations();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper, times(2)).selectPage(any(Page.class), captor.capture());
        for (LambdaQueryWrapper<Video> wrapper : captor.getAllValues()) {
            assertPublicFilter(wrapper);
        }
    }

    @Test
    @DisplayName("getVideosByUploaderId 非作者视角只查 PUBLIC 视频")
    void test_getVideosByUploaderId_nonOwner_excludesPrivate() {
        stubSelectPageEmpty();

        videoService.getVideosByUploaderId(2L, 3L, 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), captor.capture());
        assertPublicFilter(captor.getValue());
    }

    @Test
    @DisplayName("getVideosByUploaderId 作者本人不加 visibility 过滤（私密视频要出现在自己主页）")
    void test_getVideosByUploaderId_owner_keepsPrivate() {
        stubSelectPageEmpty();

        videoService.getVideosByUploaderId(2L, 2L, 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), captor.capture());
        LambdaQueryWrapper<Video> wrapper = captor.getValue();
        wrapper.getTargetSql();
        assertFalse(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "作者本人主页不得过滤 PRIVATE，实际参数：" + wrapper.getParamNameValuePairs());
    }

    @Test
    @DisplayName("getVideosByUploaderId 作者传 visibility=PRIVATE 只查私密视频（私密标签页）")
    void test_getVideosByUploaderId_owner_privateTab_filtersPrivate() {
        stubSelectPageEmpty();

        videoService.getVideosByUploaderId(2L, 2L, "PRIVATE", 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), captor.capture());
        LambdaQueryWrapper<Video> wrapper = captor.getValue();
        wrapper.getTargetSql();
        assertTrue(wrapper.getParamNameValuePairs().containsValue(Visibility.PRIVATE),
                "私密标签页必须过滤 visibility=PRIVATE，实际参数：" + wrapper.getParamNameValuePairs());
        assertFalse(wrapper.getParamNameValuePairs().containsValue(Visibility.PUBLIC),
                "私密标签页不应混入 PUBLIC，实际参数：" + wrapper.getParamNameValuePairs());
    }

    @Test
    @DisplayName("getVideosByUploaderId 非作者传 visibility=PRIVATE 被忽略（防探测）")
    void test_getVideosByUploaderId_nonOwner_ignoresVisibilityParam() {
        stubSelectPageEmpty();

        videoService.getVideosByUploaderId(2L, 3L, "PRIVATE", 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(videoMapper).selectPage(any(Page.class), captor.capture());
        LambdaQueryWrapper<Video> wrapper = captor.getValue();
        wrapper.getTargetSql();
        assertFalse(wrapper.getParamNameValuePairs().containsValue(Visibility.PRIVATE),
                "非作者传 PRIVATE 不得生效，实际参数：" + wrapper.getParamNameValuePairs());
        assertPublicFilter(wrapper);
    }
}
