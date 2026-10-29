# 视频网站项目设计文档

## 1. 项目背景与目标

### 为什么做这个项目？
学习练手项目，目标是构建一个完整的视频网站，从 MVP 开始逐步迭代。

### 成功标准
1. 首先能跑起来（MVP 可用）
2. 能够支持一定的用户量（可扩展性）

## 2. 项目概述

### 项目类型
视频分享网站，类似 B 站/YouTube 的基础版本

### 目标用户
普通用户（可上传、观看、互动）

### 核心功能（MVP）
1. **用户系统**
   - 注册、登录
   - 用户主页
   
2. **视频功能**
   - 视频上传
   - 视频播放
   - 视频列表（首页）
   
3. **社交功能**
   - 私信
   
4. **内容发现**
   - 搜索功能
   - 推荐功能（先做简单的：热门/最新）

### 高级功能（后续迭代）
- 弹幕
- 直播
- 短视频
- 评论、点赞、收藏
- 关注系统
- 高级推荐算法

## 3. 技术栈

### 前端
- Vue 3 + Vite
- Vue Router
- Pinia (状态管理)
- Axios (HTTP 客户端)
- Element Plus (UI 组件库)

### 后端
- Java 17
- Spring Boot 3.x
- MyBatis Plus (ORM)
- JWT (认证)
- Spring Security

### 数据库
- MySQL 8.x

### 视频存储
- 本地服务器存储（192.168.1.101）
- 视频文件存储路径：`/data/videos/`
- 上传方式：单次 multipart 上传（前端选择文件 → 一次性上传到后端）
- Nginx 配置：`client_max_body_size 500M`（支持最大 500MB 的视频）
- 缩略图和时长生成：MVP 阶段跳过，后续迭代添加 ffmpeg 支持

### 部署环境
- 服务器：192.168.1.101 (ARM 架构)
- 操作系统：Linux
- Web 服务器：Nginx (用于静态资源和反向代理)
- 应用服务器：Spring Boot 内嵌 Tomcat
- 数据库：MySQL 8（部署在同一台服务器 192.168.1.101）

## 4. 项目架构

### 整体架构
```
┌─────────────────┐
│   Vue 前端      │
│   (Vue 3)      │
└────────┬────────┘
         │ HTTP/HTTPS
         ▼
┌─────────────────┐
│   Nginx         │
│   (反向代理)    │
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ Spring Boot    │
│ (Java 后端)    │
└────────┬────────┘
         │
    ┌────┴────┐
    ▼         ▼
┌────────┐ ┌────────┐
│ MySQL  │ │ 文件存储 │
└────────┘ └────────┘
```

### 项目结构
```
video-site/
├── frontend/          # Vue 前端
│   ├── src/
│   │   ├── components/
│   │   ├── views/
│   │   ├── stores/
│   │   ├── router/
│   │   ├── api/
│   │   ├── assets/
│   │   └── App.vue
│   ├── public/
│   ├── package.json
│   └── vite.config.js
│
├── backend/           # Java 后端
│   ├── src/main/java/com/videosite/
│   │   ├── controller/
│   │   ├── service/
│   │   ├── mapper/
│   │   ├── entity/
│   │   ├── dto/
│   │   ├── config/
│   │   ├── common/
│   │   └── VideoSiteApplication.java
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── mapper/
│   └── pom.xml
│
├── docs/              # 文档
├── uploads/           # 视频上传目录（服务器上）
└── README.md
```

## 5. 数据模型设计

### 用户表 (users)
```sql
CREATE TABLE users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    email VARCHAR(100) UNIQUE,
    avatar VARCHAR(255),
    bio TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

### 视频表 (videos)
```sql
CREATE TABLE videos (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    filename VARCHAR(255) NOT NULL,
    url VARCHAR(500) NOT NULL,
    thumbnail VARCHAR(500),
    uploader_id BIGINT NOT NULL,
    views INT DEFAULT 0,
    likes INT DEFAULT 0,
    duration INT,  -- 视频时长（秒）
    file_size BIGINT,  -- 文件大小（字节）
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    FOREIGN KEY (uploader_id) REFERENCES users(id)
);
```

### 私信表 (messages)
```sql
CREATE TABLE messages (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    is_read TINYINT DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (sender_id) REFERENCES users(id),
    FOREIGN KEY (receiver_id) REFERENCES users(id)
);
```

## 6. API 设计

### 用户相关 API
- `POST /api/auth/register` - 注册
- `POST /api/auth/login` - 登录
- `GET /api/users/{id}` - 获取用户信息（免登录）
- `PUT /api/users/profile` - 更新用户资料（需登录）

### 视频相关 API
- `POST /api/videos/upload` - 上传视频（需登录）
- `GET /api/videos` - 获取视频列表（免登录）
- `GET /api/videos/{id}` - 获取视频详情（免登录）
- `GET /api/videos/{id}/stream` - 视频流播放（免登录，支持 HTTP Range 请求）
- `GET /api/videos/search?q=keyword` - 搜索视频（免登录，MVP 阶段使用 LIKE）

### 私信相关 API
- `POST /api/messages` - 发送私信（需登录）
- `GET /api/messages/{userId}` - 获取与某用户的聊天记录
- `GET /api/messages/unread` - 获取未读消息数
- 私信方式：轮询（前端每 5 秒请求一次 `GET /api/messages/unread` 检查新消息）

## 7. 开发章节划分

### 第一章：项目基础设施搭建
**目标**：搭建前后端项目框架，配置开发环境

**任务**：
1. 初始化 Git 仓库
2. 创建前端项目（Vue 3 + Vite）
3. 创建后端项目（Spring Boot）
4. 配置数据库连接
5. 配置前后端通信（CORS）
6. 搭建基础目录结构

### 第二章：用户系统
**目标**：实现用户注册、登录、个人主页

**任务**：
1. 设计用户表结构
2. 实现用户注册功能
3. 实现用户登录功能（JWT 认证）
4. 实现获取用户信息
5. 实现更新用户资料
6. 前端登录/注册页面
7. 前端用户主页

### 第三章：视频上传与存储
**目标**：实现视频上传、存储、管理

**任务**：
1. 设计视频表结构
2. 实现视频上传接口（单次 multipart 上传，最大 500MB）
3. 实现视频文件存储到服务器 `/data/videos/`
4. 实现视频信息保存到数据库
5. 缩略图和时长生成：MVP 阶段跳过，后续迭代添加 ffmpeg 支持
6. 前端上传页面

### 第四章：视频播放与列表
**目标**：实现视频播放、列表展示

**任务**：
1. 实现视频列表接口
2. 实现视频详情接口
3. 实现视频流播放接口
4. 前端首页（视频列表）
5. 前端视频播放页面

### 第五章：私信功能
**目标**：实现用户间的私信功能

**任务**：
1. 设计私信表结构
2. 实现发送私信接口
3. 实现获取聊天记录接口
4. 前端私信页面

### 第六章：搜索功能
**目标**：实现视频搜索功能

**任务**：
1. 实现视频搜索接口（标题搜索）
2. 前端搜索页面

### 第七章：推荐功能（简单版）
**目标**：实现简单的推荐功能

**任务**：
1. 实现热门视频推荐（按播放量）
2. 实现最新视频推荐（按时间）
3. 前端首页推荐区域

### 第八章：部署与优化
**目标**：部署到服务器，进行性能优化

**任务**：
1. 配置 Nginx 反向代理
2. 配置静态资源服务
3. 打包前端项目
4. 部署后端到服务器
5. 配置数据库
6. 性能优化（缓存、分页等）

## 8. 开发顺序建议

### 阶段一：基础功能（MVP）
1. 第一章：项目基础设施搭建
2. 第二章：用户系统
3. 第三章：视频上传与存储
4. 第四章：视频播放与列表

**目标**：用户可以注册、登录、上传视频、观看视频

### 阶段二：社交功能
5. 第五章：私信功能

**目标**：用户可以互相发送私信

### 阶段三：内容发现
6. 第六章：搜索功能
7. 第七章：推荐功能

**目标**：用户可以搜索视频，首页有推荐

### 阶段四：部署优化
8. 第八章：部署与优化

**目标**：项目上线，支持一定用户量

## 9. 约束与注意事项

### 安全约束
- 密码必须加密存储（使用 BCrypt）
- 使用 JWT 进行认证（观看视频、浏览首页免登录；上传、私信、个人主页需登录）
- 防止 SQL 注入（使用 MyBatis Plus）
- 文件上传验证（文件类型、大小，最大 500MB）
- 视频流播放支持 HTTP Range 请求（支持拖动进度条）

### 性能约束
- 视频文件不存储到数据库，只存储路径
- 列表接口使用分页（每页 20 条）
- 首页推荐使用缓存（缓存热门视频列表，5 分钟过期）
- 搜索功能：MVP 阶段使用 LIKE，后续迭代升级为全文索引

### 代码规范
- 遵循阿里巴巴 Java 开发规范
- 前端使用 Vue 3 Composition API
- 统一的异常处理
- 统一的返回格式

## 10. 后续扩展方向

### 功能扩展
- 评论系统
- 点赞、收藏
- 关注系统
- 弹幕功能
- 直播功能
- 短视频功能

### 技术升级
- 推荐算法升级（协同过滤、深度学习）
- 视频转码（支持多种清晰度）
- 分布式存储（OSS）
- CDN 加速

---

**设计文档版本**：v1.0  
**创建日期**：2026-10-29  
**状态**：待审核
