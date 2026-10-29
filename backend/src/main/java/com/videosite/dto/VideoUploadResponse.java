package com.videosite.dto;

import lombok.Data;

@Data
public class VideoUploadResponse {
    private Long videoId;
    private String filename;
    private String url;
}
