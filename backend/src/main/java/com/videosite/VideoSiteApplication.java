package com.videosite;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.videosite.mapper")
@EnableAsync
@EnableScheduling
public class VideoSiteApplication {

    public static void main(String[] args) {
        SpringApplication.run(VideoSiteApplication.class, args);
    }
}
