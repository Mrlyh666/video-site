# Chapter 6: 搜索功能 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现视频搜索功能（MVP 阶段使用 LIKE），前端搜索页面。

**Architecture:** 后端提供标题搜索 API，使用 MySQL LIKE 查询。前端搜索页面提供搜索框，展示搜索结果。

**Tech Stack:** Spring Boot 3 + MyBatis Plus Lambda Query / Vue 3 + Element Plus Search + 搜索结果列表

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- MVP 阶段使用 LIKE 搜索（后续迭代升级为全文索引）
- 搜索免登录
- 统一返回格式 `Result<T>`

## Review Focus

1. **空搜索关键词** — 空字符串或纯空格应返回空列表而非全表
2. **特殊字符注入** — LIKE 通配符 `%`、`_` 应被转义
3. **搜索无结果** — 应返回空列表而非错误
4. **超长关键词** — 关键词长度应限制（如 100 字符）

---

### Task 1: 实现视频搜索服务

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`

**Interfaces:**
- Consumes: Chapter 3 的 `Video`、`VideoMapper`
- Produces: `searchVideos(String keyword, int pageNum, int pageSize) -> Page<VideoListResponse>`

- [ ] **Step 1: 实现搜索逻辑**

在 `VideoService` 添加 `searchVideos(String keyword, int pageNum, int pageSize)`：
- 使用 `LambdaQueryWrapper<Video>` 构建查询
- `title LIKE %keyword%`（需转义 LIKE 通配符）
- 按 `created_at DESC` 排序
- 分页返回，关联查询 uploader 用户名

- [ ] **Step 2: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java
git commit -m "feat: add video search service with LIKE query"
```

---

### Task 2: 实现搜索接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`

**Interfaces:**
- Consumes: `VideoService`, `Result<T>`
- Produces: `GET /api/videos/search?keyword=xxx&pageNum=1&pageSize=20` 返回 `Result<Page<VideoListResponse>>`

- [ ] **Step 1: 添加搜索接口**

```java
@GetMapping("/search")
public Result<Page<VideoListResponse>> search(
    @RequestParam String keyword,
    @RequestParam(defaultValue = "1") int pageNum,
    @RequestParam(defaultValue = "20") int pageSize
) {
    // 去除首尾空格，长度限制 100
    // 调用 videoService.searchVideos
}
```

- [ ] **Step 2: 验证搜索接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
curl "http://localhost:8080/api/videos/search?keyword=测试&pageNum=1&pageSize=10"
```
Expected: 返回包含匹配视频的列表

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/VideoController.java
git commit -m "feat: add video search endpoint"
```

---

### Task 3: 前端搜索页面

**Files:**
- Create: `frontend/src/views/Search.vue`
- Modify: `frontend/src/router/index.js`

**Interfaces:**
- Consumes: Chapter 1 的 `request` axios 实例
- Consumes: Chapter 6 的 `GET /api/videos/search` 接口
- Produces: 搜索页面，搜索框 + 结果列表

- [ ] **Step 1: 创建搜索页面**

在 `frontend/src/views/Search.vue` 创建：
- 使用 Element Plus `el-input` 搜索框，回车或点击搜索
- 从路由 query 参数读取 keyword
- 调用 `GET /api/videos/search?keyword=xxx`
- 结果使用 `VideoCard` 组件（来自 Chapter 4）展示
- 空关键词时不发起搜索

- [ ] **Step 2: 添加路由**

在路由中添加 `/search` → Search.vue（免登录）

- [ ] **Step 3: 在首页添加搜索入口**

修改 `Home.vue`，在顶部添加搜索框，点击后跳转到 `/search?keyword=xxx`

- [ ] **Step 4: 验证搜索页面**

访问 `http://localhost:3000/search?keyword=测试`，页面应展示搜索结果

- [ ] **Step 5: Commit**

```bash
git add frontend/src/views/Search.vue frontend/src/router/index.js frontend/src/views/Home.vue
git commit -m "feat: add frontend search page"
```

---

## 自检

**Spec coverage:**
- ✅ 搜索服务（Task 1）
- ✅ 搜索接口（Task 2）
- ✅ 前端搜索页面（Task 3）

**类型一致性检查：**
- 接口路径 `/api/videos/search` 前后端一致
- 返回类型 `Page<VideoListResponse>` 与 Chapter 4 一致

**比例检查：**
- 3 个任务，每个聚焦一个可交付成果，长度适中
