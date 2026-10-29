# Chapter 4: 视频播放与列表 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现视频列表分页查询、视频详情获取、HTTP Range 流式播放，前端首页视频网格和视频播放页面。

**Architecture:** 后端提供分页列表 API、详情 API、支持 Range 请求的流播放 API。前端首页展示视频网格，点击进入播放页面，使用 `<video>` 标签播放。

**Tech Stack:** Spring Boot 3 + MyBatis Plus 分页插件 / Vue 3 + Element Plus Grid + `<video>` 标签

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 列表分页：每页 20 条，默认按创建时间倒序
- 视频流播放支持 HTTP Range 请求（206 Partial Content）
- 观看视频、浏览首页免登录
- 统一返回格式 `Result<T>`

## Review Focus

1. **Range 请求边界** — 无效 Range（如 `bytes=100-50`）应返回 416
2. **视频不存在** — 请求不存在的视频 id 应返回 404
3. **分页参数异常** — `pageNum=0` 或负数应被拒绝
4. **大文件内存溢出** — 流式播放不应将整个文件加载到内存

---

### Task 1: 实现视频列表分页接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`
- Create: `backend/src/main/java/com/videosite/dto/VideoListResponse.java`

**Interfaces:**
- Consumes: Chapter 3 的 `Video` 实体、`VideoMapper`
- Produces: `GET /api/videos?pageNum=1&pageSize=20&sortBy=latest|popular` 返回 `Result<Page<VideoListResponse>>`
- `VideoListResponse` 包含 `id`, `title`, `description`, `thumbnail`, `uploaderId`, `uploaderName`, `views`, `likes`, `duration`, `createdAt`（不含 filename/url）

- [ ] **Step 1: 配置分页插件**

在 `backend/src/main/java/com/videosite/config/MybatisPlusConfig.java` 创建：
```java
@Configuration
public class MybatisPlusConfig {
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor());
        return interceptor;
    }
}
```

- [ ] **Step 2: 实现分页查询**

在 `VideoService` 添加 `getVideoList(int pageNum, int pageSize, String sortBy)`：
- `pageNum` 默认 1，`pageSize` 默认 20
- `sortBy=latest` 按 `created_at DESC`；`sortBy=popular` 按 `views DESC`
- 使用 `Page<Video>` + `videoMapper.selectPage`
- 关联查询 uploader 用户名（通过 UserMapper）

- [ ] **Step 3: 添加接口到 VideoController**

```java
@GetMapping
public Result<Page<VideoListResponse>> list(
    @RequestParam(defaultValue = "1") int pageNum,
    @RequestParam(defaultValue = "20") int pageSize,
    @RequestParam(defaultValue = "latest") String sortBy
) {
    return Result.success(videoService.getVideoList(pageNum, pageSize, sortBy));
}
```

- [ ] **Step 4: 验证列表接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
curl http://localhost:8080/api/videos?pageNum=1&pageSize=10
```
Expected: 返回分页格式的 JSON，包含视频列表

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/videosite/config/MybatisPlusConfig.java backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/controller/VideoController.java backend/src/main/java/com/videosite/dto/VideoListResponse.java
git commit -m "feat: add video list pagination endpoint"
```

---

### Task 2: 实现视频详情接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`
- Create: `backend/src/main/java/com/videosite/dto/VideoDetailResponse.java`

**Interfaces:**
- Produces: `GET /api/videos/{id}` 返回 `Result<VideoDetailResponse>`
- `VideoDetailResponse` 包含完整视频信息：`id`, `title`, `description`, `url`, `thumbnail`, `uploaderId`, `uploaderName`, `uploaderAvatar`, `views`, `likes`, `duration`, `fileSize`, `createdAt`

- [ ] **Step 1: 实现详情查询**

在 `VideoService` 添加 `getVideoDetail(Long id)`：
- 查询视频，不存在返回 null
- 增加 views 计数（`views + 1`）
- 关联查询 uploader 信息
- 返回 `VideoDetailResponse`

- [ ] **Step 2: 添加接口**

```java
@GetMapping("/{id}")
public Result<VideoDetailResponse> detail(@PathVariable Long id) {
    VideoDetailResponse detail = videoService.getVideoDetail(id);
    if (detail == null) return Result.error("视频不存在");
    return Result.success(detail);
}
```

- [ ] **Step 3: 验证详情接口**

使用 curl 测试：
```bash
curl http://localhost:8080/api/videos/1
```
Expected: 返回视频详细信息，包含 url 字段

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/controller/VideoController.java backend/src/main/java/com/videosite/dto/VideoDetailResponse.java
git commit -m "feat: add video detail endpoint with view count"
```

---

### Task 3: 实现视频流播放接口（Range 支持）

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`

**Interfaces:**
- Produces: `GET /api/videos/{id}/stream` 返回 `ResponseEntity<Resource>`，支持 HTTP Range 请求
- 支持 Range 头：`bytes=0-1023` 返回部分内容，状态码 206
- 无 Range 头返回完整文件，状态码 200
- 无效 Range 返回 416

- [ ] **Step 1: 实现流播放逻辑**

在 `VideoService` 添加 `getVideoStreamResource(Long videoId)`：
- 根据 videoId 获取 filename，构建文件路径
- 使用 `FileSystemResource` 或 `FileUrlResource`

- [ ] **Step 2: 创建流播放接口**

```java
@GetMapping("/{id}/stream")
public ResponseEntity<Resource> stream(@PathVariable Long id, HttpServletRequest request) {
    // 1. 获取视频文件路径
    // 2. 检查文件是否存在
    // 3. 解析 Range 头
    // 4. 返回 ResponseEntity 支持 Range
}
```

- [ ] **Step 3: 验证 Range 请求**

使用 curl 测试：
```bash
# 完整播放
curl -I http://localhost:8080/api/videos/1/stream

# Range 请求
curl -I -H "Range: bytes=0-1023" http://localhost:8080/api/videos/1/stream
```
Expected: 第一个返回 200，第二个返回 206 Partial Content

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/controller/VideoController.java
git commit -m "feat: add video streaming endpoint with HTTP Range support"
```

---

### Task 4: 前端首页（视频网格）

**Files:**
- Modify: `frontend/src/views/Home.vue`
- Create: `frontend/src/components/VideoCard.vue`

**Interfaces:**
- Consumes: Chapter 1 的 `request` axios 实例
- Consumes: Chapter 3 的 `GET /api/videos` 列表接口
- Produces: 首页展示视频网格，每个卡片显示缩略图、标题、上传者、播放量

- [ ] **Step 1: 创建 VideoCard 组件**

在 `frontend/src/components/VideoCard.vue` 创建：
- props: `video` 对象
- 展示：缩略图（或占位图）、标题、上传者、播放量
- 点击跳转到 `/video/:id`

- [ ] **Step 2: 实现首页**

修改 `Home.vue`：
- 调用 `GET /api/videos` 获取视频列表
- 使用 Element Plus `el-row` + `el-col` 布局网格
- 每个视频渲染 `VideoCard` 组件
- 添加分页控件

- [ ] **Step 3: 验证首页**

Run: `cd frontend && npm run dev`
访问 `http://localhost:3000`，页面应展示视频网格

- [ ] **Step 4: Commit**

```bash
git add frontend/src/views/Home.vue frontend/src/components/VideoCard.vue
git commit -m "feat: add frontend home page with video grid"
```

---

### Task 5: 前端视频播放页面

**Files:**
- Create: `frontend/src/views/VideoPlayer.vue`
- Modify: `frontend/src/router/index.js`

**Interfaces:**
- Consumes: Chapter 4 的 `GET /api/videos/{id}` 详情接口
- Consumes: Chapter 4 的 `GET /api/videos/{id}/stream` 流播放接口
- Produces: 播放页面，展示视频播放器、标题、上传者信息

- [ ] **Step 1: 创建播放页面**

在 `frontend/src/views/VideoPlayer.vue` 创建：
- 从路由参数获取 video id
- 调用 `GET /api/videos/{id}` 获取视频详情
- 使用 `<video controls>` 标签，`src` 指向 `/api/videos/{id}/stream`
- 展示标题、上传者、播放量等信息

- [ ] **Step 2: 添加路由**

在路由中添加 `/video/:id` → VideoPlayer.vue（免登录）

- [ ] **Step 3: 验证播放页面**

访问 `http://localhost:3000/video/1`，视频应能正常播放，支持拖动进度条

- [ ] **Step 4: Commit**

```bash
git add frontend/src/views/VideoPlayer.vue frontend/src/router/index.js
git commit -m "feat: add frontend video player page"
```

---

## 自检

**Spec coverage:**
- ✅ 视频列表分页（Task 1）
- ✅ 视频详情（Task 2）
- ✅ 视频流播放（Range 支持）（Task 3）
- ✅ 前端首页视频网格（Task 4）
- ✅ 前端视频播放页面（Task 5）

**类型一致性检查：**
- `VideoListResponse`、`VideoDetailResponse` 定义清晰
- 接口路径 `/api/videos` 前后端一致
- 流播放路径 `/api/videos/{id}/stream` 一致

**比例检查：**
- 5 个任务，每个聚焦一个可交付成果，长度适中
