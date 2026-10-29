package com.videosite;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.videosite.mapper")
public class VideoSiteApplication {

    public static void main(String[] args) {
        SpringApplication.run(VideoSiteApplication.class, args);
    }
}
