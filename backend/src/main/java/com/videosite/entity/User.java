package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("users")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    /** 密码哈希：仅用于服务端校验，任何接口响应中都不应出现（@JsonIgnore 防止实体被整体序列化时泄露） */
    @JsonIgnore
    private String password;

    private String email;

    private String avatar;

    private String bio;

    private Integer isBanned; // 0正常 1封禁

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
