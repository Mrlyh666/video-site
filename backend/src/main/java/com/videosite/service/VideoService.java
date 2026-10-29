package com.videosite.service;

import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.Video;
import com.videosite.mapper.VideoMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoService {

    private static final long MAX_FILE_SIZE = 500L * 1024 * 1024; // 500MB
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "avi", "mov", "mkv", "webm");

    private final VideoMapper videoMapper;
    private final String uploadPath;

    public VideoService(VideoMapper videoMapper, @Value("${video.upload-path:uploads/videos/}") String uploadPath) {
        this.videoMapper = videoMapper;
        this.uploadPath = uploadPath;
    }

    /**
     * Upload a video file.
     * Validates file type and size, stores the file on disk, and inserts metadata into the database.
     *
     * @param file         the uploaded video file
     * @param title        video title
     * @param description  video description (optional)
     * @param uploaderId   the ID of the uploading user
     * @return VideoUploadResponse with videoId, filename, and url
     * @throws IllegalArgumentException if file is empty, type is invalid, or size exceeds limit
     * @throws IOException if file storage fails
     */
    public VideoUploadResponse uploadVideo(MultipartFile file, String title, String description, Long uploaderId) throws IOException {
        // 1. Validate file not empty
        if (file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        // 2. Validate file size
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("文件大小超过500MB限制");
        }

        // 3. Validate file type
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String extension = originalFilename.substring(originalFilename.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的视频格式");
        }

        // 4. Generate unique filename: UUID + original extension
        String uniqueFilename = UUID.randomUUID() + "." + extension;

        // 5. Write file to disk
        Path filePath = Paths.get(uploadPath, uniqueFilename);
        Files.createDirectories(filePath.getParent());
        file.transferTo(filePath);

        // 6. Build Video object
        Video video = new Video();
        video.setTitle(title);
        video.setDescription(description);
        video.setFilename(uniqueFilename);
        video.setUrl("/videos/" + uniqueFilename);
        video.setUploaderId(uploaderId);
        video.setFileSize(file.getSize());
        videoMapper.insert(video);

        // 7. Return response
        VideoUploadResponse response = new VideoUploadResponse();
        response.setVideoId(video.getId());
        response.setFilename(uniqueFilename);
        response.setUrl(video.getUrl());
        return response;
    }
}
