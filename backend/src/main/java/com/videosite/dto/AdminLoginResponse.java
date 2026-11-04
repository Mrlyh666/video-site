package com.videosite.dto;

import lombok.Data;

@Data
public class AdminLoginResponse {
    private String token;
    private Long adminId;
    private String username;
}
