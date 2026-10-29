package com.videosite.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${video.upload-path:uploads/videos/}")
    private String uploadPath;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String absolutePath = Paths.get(uploadPath).toAbsolutePath().toString();
        registry.addResourceHandler("/videos/**")
                .addResourceLocations("file:" + absolutePath + "/");

        String thumbPath = Paths.get(uploadPath, "thumbnails").toAbsolutePath().toString();
        registry.addResourceHandler("/thumbnails/**")
                .addResourceLocations("file:" + thumbPath + "/");
    }
}
