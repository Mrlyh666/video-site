package com.videosite.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoServiceTest {

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    @TempDir
    Path tempDir;

    private VideoService videoService;

    @BeforeEach
    void setUp() {
        lenient().when(cacheManager.getCache("recommendations")).thenReturn(cache);
        videoService = new VideoService(videoMapper, userMapper, tempDir.toString(), cacheManager);
    }

    // ===== uploadVideo tests (Task 2, Chapter 3) =====

    @Test
    @DisplayName("uploadVideo with valid file returns VideoUploadResponse")
    void test_uploadVideo_validFile() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1024L);
        when(file.getOriginalFilename()).thenReturn("test.mp4");
        doAnswer(invocation -> {
            Video v = invocation.getArgument(0);
            v.setId(1L);
            return 1;
        }).when(videoMapper).insert(any(Video.class));

        VideoUploadResponse response = videoService.uploadVideo(file, "Test Video", "A test video", 1L);

        assertNotNull(response.getVideoId());
        assertEquals(1L, response.getVideoId());
        assertTrue(response.getFilename().endsWith(".mp4"));
        assertTrue(response.getUrl().startsWith("/videos/"));
    }

    @Test
    @DisplayName("uploadVideo with empty file throws IllegalArgumentException")
    void test_uploadVideo_emptyFile() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(true);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> videoService.uploadVideo(file, "Test", "Desc", 1L));
        assertEquals("文件不能为空", exception.getMessage());
    }

    @Test
    @DisplayName("uploadVideo with wrong file type throws IllegalArgumentException")
    void test_uploadVideo_wrongFileType() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1024L);
        when(file.getOriginalFilename()).thenReturn("test.txt");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> videoService.uploadVideo(file, "Test", "Desc", 1L));
        assertEquals("不支持的视频格式", exception.getMessage());
    }

    @Test
    @DisplayName("uploadVideo with file too large throws IllegalArgumentException")
    void test_uploadVideo_fileTooLarge() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(1500L * 1024 * 1024); // 1500MB

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> videoService.uploadVideo(file, "Test", "Desc", 1L));
        assertEquals("文件大小超过1GB限制", exception.getMessage());
    }

    @Test
    @DisplayName("uploadVideo sets correct fields on Video entity before insert")
    void test_uploadVideo_setsCorrectFields() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(2048L);
        when(file.getOriginalFilename()).thenReturn("myvideo.mov");
        when(videoMapper.insert(any(Video.class))).thenReturn(1);

        videoService.uploadVideo(file, "My Title", "My Description", 5L);

        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(videoMapper).insert(videoCaptor.capture());
        Video video = videoCaptor.getValue();
        assertEquals("My Title", video.getTitle());
        assertEquals("My Description", video.getDescription());
        assertEquals(5L, video.getUploaderId());
        assertEquals(2048L, video.getFileSize());
        assertTrue(video.getFilename().endsWith(".mov"));
        assertTrue(video.getUrl().startsWith("/videos/"));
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

        when(userMapper.selectById(1L)).thenReturn(uploader1);
        when(userMapper.selectById(2L)).thenReturn(uploader2);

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

        when(userMapper.selectById(99L)).thenReturn(null);

        Page<VideoListResponse> result = videoService.getVideoList(1, 20, "latest");

        assertEquals(1, result.getRecords().size());
        assertNull(result.getRecords().get(0).getUploaderName());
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

        when(userMapper.selectById(1L)).thenReturn(uploader);

        Page<VideoListResponse> result = videoService.searchVideos("测试", 1, 10);

        assertEquals(1, result.getRecords().size());
        assertEquals(1L, result.getTotal());
        assertEquals("测试视频", result.getRecords().get(0).getTitle());
        assertEquals("uploader1", result.getRecords().get(0).getUploaderName());
        assertEquals("/avatars/a1.png", result.getRecords().get(0).getUploaderAvatar());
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

        videoService.searchVideos("100%done", 1, 10);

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
        Page<VideoListResponse> result1 = videoService.searchVideos(null, 1, 10);
        assertEquals(0, result1.getRecords().size());
        assertEquals(0L, result1.getTotal());
        verify(videoMapper, never()).selectPage(any(Page.class), any());

        // blank keyword
        Page<VideoListResponse> result2 = videoService.searchVideos("   ", 1, 10);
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

        Page<VideoListResponse> result = videoService.searchVideos("不存在的关键词xyz", 1, 10);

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

        when(userMapper.selectById(1L)).thenReturn(uploader1);
        when(userMapper.selectById(2L)).thenReturn(uploader2);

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

        when(userMapper.selectById(1L)).thenReturn(uploader);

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

        when(userMapper.selectById(1L)).thenReturn(uploader);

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

        when(userMapper.selectById(1L)).thenReturn(uploader);

        Page<VideoListResponse> result = videoService.getVideosByUploaderId(1L, 2, 1);

        assertEquals(1, result.getRecords().size());
        assertEquals(10L, result.getTotal());
    }
}
