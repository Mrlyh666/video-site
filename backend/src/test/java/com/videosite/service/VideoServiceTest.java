package com.videosite.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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

    @TempDir
    Path tempDir;

    private VideoService videoService;

    @BeforeEach
    void setUp() {
        videoService = new VideoService(videoMapper, userMapper, tempDir.toString());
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
}
