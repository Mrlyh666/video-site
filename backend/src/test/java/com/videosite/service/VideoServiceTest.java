package com.videosite.service;

import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.Video;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoServiceTest {

    @Mock
    private VideoMapper videoMapper;

    @TempDir
    Path tempDir;

    private VideoService videoService;

    @BeforeEach
    void setUp() {
        videoService = new VideoService(videoMapper, tempDir.toString());
    }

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
        when(file.getSize()).thenReturn(600L * 1024 * 1024); // 600MB

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> videoService.uploadVideo(file, "Test", "Desc", 1L));
        assertEquals("文件大小超过500MB限制", exception.getMessage());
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
}
