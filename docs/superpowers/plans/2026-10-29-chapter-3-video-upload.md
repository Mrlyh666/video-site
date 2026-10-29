# Chapter 3: 视频上传与存储 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现视频上传接口（单次 multipart 上传，最大 500MB），将视频文件存储到服务器 `/data/videos/`，视频元数据存入数据库。

**Architecture:** 前端通过 axios 上传 multipart 文件到 `POST /api/videos/upload`，后端接收文件流写入服务器文件系统，同时将视频信息（标题、描述、文件名、URL）写入 videos 表。

**Tech Stack:** Spring Boot 3 + MyBatis Plus + File I/O / Vue 3 + axios + Element Plus Upload

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 单次 multipart 上传，最大 500MB
- Nginx `client_max_body_size 500M`
- 视频文件存储路径：`/data/videos/`（服务器上）
- 开发环境本地路径：`backend/uploads/videos/`
- 上传接口需登录（JWT）
- 统一返回格式 `Result<T>`

## Review Focus

1. **文件类型验证** — 非视频文件（如 .txt、.exe）应被拒绝
2. **文件大小超限** — 超过 500MB 应返回明确错误
3. **空文件上传** — 应返回错误
4. **磁盘空间不足** — 应返回友好的错误提示

---

### Task 1: 创建 Video 实体和 Mapper

**Files:**
- Create: `backend/src/main/java/com/videosite/entity/Video.java`
- Create: `backend/src/main/java/com/videosite/mapper/VideoMapper.java`

**Interfaces:**
- Consumes: Chapter 2 的 `User` 实体
- Produces: `Video` 实体类，字段与 videos 表对应：`id`, `title`, `description`, `filename`, `url`, `thumbnail`, `uploaderId`, `views`, `likes`, `duration`, `fileSize`, `createdAt`, `updatedAt`
- Produces: `VideoMapper extends BaseMapper<Video>`

- [ ] **Step 1: 创建 Video 实体**

在 `backend/src/main/java/com/videosite/entity/Video.java` 创建 `@TableName("videos")` 实体：
- 字段与表结构对应，`@TableId(type = IdType.AUTO)`
- 使用 Lombok `@Data`
- `@TableField(exist = false)` 标注 `uploader` 字段（用于关联查询，不存库）

- [ ] **Step 2: 创建 VideoMapper**

在 `backend/src/main/java/com/videosite/mapper/VideoMapper.java` 创建 `interface VideoMapper extends BaseMapper<Video>`

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/entity/Video.java backend/src/main/java/com/videosite/mapper/VideoMapper.java
git commit -m "feat: add Video entity and mapper"
```

---

### Task 2: 实现视频上传服务

**Files:**
- Create: `backend/src/main/java/com/videosite/service/VideoService.java`
- Create: `backend/src/main/java/com/videosite/dto/VideoUploadResponse.java`

**Interfaces:**
- Consumes: `Video`, `VideoMapper`, `User`（从 SecurityContext 获取当前用户）
- Produces: `VideoService.uploadVideo(MultipartFile file, String title, String description) -> VideoUploadResponse`
- `VideoUploadResponse` 包含 `videoId`、`filename`、`url`

- [ ] **Step 1: 实现上传逻辑**

在 `backend/src/main/java/com/videosite/service/VideoService.java` 创建：
```java
public VideoUploadResponse uploadVideo(MultipartFile file, String title, String description, Long uploaderId) {
    // 1. 验证文件不为空
    // 2. 验证文件大小 <= 500MB
    // 3. 验证文件类型（视频格式：mp4, avi, mov, mkv, webm）
    // 4. 生成唯一文件名：UUID + 原始扩展名
    // 5. 将文件写入 uploads/videos/ 目录
    // 6. 构建 Video 对象，设置 url = /videos/{filename}
    // 7. 插入数据库
    // 8. 返回 VideoUploadResponse
}
```

- [ ] **Step 2: 创建开发环境上传目录**

Run: `mkdir -p backend/uploads/videos`

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/dto/VideoUploadResponse.java
git commit -m "feat: add video upload service"
```

---

### Task 3: 实现视频上传接口

**Files:**
- Create: `backend/src/main/java/com/videosite/controller/VideoController.java`

**Interfaces:**
- Consumes: `VideoService`, `Result<T>`
- Produces: `POST /api/videos/upload` 接收 multipart file + title + description，返回 `Result<VideoUploadResponse>`
- 需登录（JWT），当前用户 id 从 SecurityContext 获取

- [ ] **Step 1: 创建 VideoController**

在 `backend/src/main/java/com/videosite/controller/VideoController.java` 创建：
```java
@RestController
@RequestMapping("/api/videos")
public class VideoController {
    @PostMapping("/upload")
    public Result<VideoUploadResponse> upload(
        @RequestParam("file") MultipartFile file,
        @RequestParam("title") String title,
        @RequestParam(value = "description", required = false) String description
    ) {
        // 从 SecurityContext 获取当前用户 id
        // 调用 videoService.uploadVideo
    }
}
```

- [ ] **Step 2: 配置文件上传大小限制**

在 `application.yml` 添加：
```yaml
spring:
  servlet:
    multipart:
      max-file-size: 500MB
      max-request-size: 500MB
```

- [ ] **Step 3: 验证上传接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
curl -X POST http://localhost:8080/api/videos/upload \
  -H "Authorization: Bearer <token>" \
  -F "file=@test.mp4" \
  -F "title=测试视频" \
  -F "description=这是一个测试视频"
```
Expected: 返回 `{"code":200,"message":"success","data":{"videoId":1,"filename":"xxx.mp4","url":"/videos/xxx.mp4"}}`

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/VideoController.java backend/src/main/resources/application.yml
git commit -m "feat: add video upload endpoint with file storage"
```

---

### Task 4: 配置静态资源访问（开发环境）

**Files:**
- Modify: `backend/src/main/java/com/videosite/config/WebConfig.java`

**Interfaces:**
- Produces: Spring Boot 配置，将 `/videos/**` 映射到 `uploads/videos/` 目录，支持直接访问视频文件

- [ ] **Step 1: 创建 WebConfig**

在 `backend/src/main/java/com/videosite/config/WebConfig.java` 创建 `WebMvcConfigurer`：
```java
@Override
public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry.addResourceHandler("/videos/**")
            .addResourceLocations("file:uploads/videos/");
}
```

- [ ] **Step 2: 验证视频文件可访问**

上传视频后，访问 `http://localhost:8080/videos/{filename}` 应能下载/播放视频文件

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/config/WebConfig.java
git commit -m "feat: configure static resource handler for video files"
```

---

### Task 5: 前端上传页面

**Files:**
- Create: `frontend/src/views/Upload.vue`
- Modify: `frontend/src/router/index.js`

**Interfaces:**
- Consumes: Chapter 2 的 `useUserStore`（登录守卫）
- Consumes: Chapter 1 的 `request` axios 实例
- Produces: 上传页面，支持选择文件、填写标题/描述、提交上传

- [ ] **Step 1: 创建上传页面**

在 `frontend/src/views/Upload.vue` 创建：
- 使用 Element Plus `el-upload` 组件选择文件
- 表单字段：标题（必填）、描述（可选）
- 提交时使用 `request.post('/videos/upload', formData)` 上传
- 上传成功后显示成功消息，跳转到首页

- [ ] **Step 2: 添加路由**

在路由中添加 `/upload` → Upload.vue（需登录守卫）

- [ ] **Step 3: 验证上传页面**

访问 `http://localhost:3000/upload`，选择视频文件，填写标题，提交后视频应上传成功

- [ ] **Step 4: Commit**

```bash
git add frontend/src/views/Upload.vue frontend/src/router/index.js
git commit -m "feat: add frontend video upload page"
```

---

## 自检

**Spec coverage:**
- ✅ Video 实体和 Mapper（Task 1）
- ✅ 视频上传服务（Task 2）
- ✅ 视频上传接口（Task 3）
- ✅ 静态资源访问配置（Task 4）
- ✅ 前端上传页面（Task 5）

**类型一致性检查：**
- `VideoUploadResponse` 在 Task 2 定义，Task 3 使用一致
- 上传接口路径 `/api/videos/upload` 前后端一致
- 文件路径 `uploads/videos/` 配置一致

**比例检查：**
- 5 个任务，每个聚焦一个可交付成果，长度适中
