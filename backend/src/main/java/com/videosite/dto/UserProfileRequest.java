package com.videosite.dto;

import jakarta.validation.constraints.Email;
import lombok.Data;

@Data
public class UserProfileRequest {

    @Email(message = "邮箱格式不正确")
    private String email;

    private String avatar;

    private String bio;
}
