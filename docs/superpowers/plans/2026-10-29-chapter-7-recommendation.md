# Chapter 7: 推荐功能（简单版） Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现简单的视频推荐：热门推荐（按播放量）和最新推荐（按时间），前端首页展示推荐区域。

**Architecture:** 后端提供推荐接口，返回热门和最新视频列表。前端首页顶部展示推荐区域，使用缓存减少数据库压力。

**Tech Stack:** Spring Boot 3 + MyBatis Plus + Caffeine 缓存 / Vue 3 + Element Plus

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 推荐视频数量：每类 10 个
- 热门推荐按 `views DESC`，最新推荐按 `created_at DESC`
- 缓存使用 Caffeine，过期时间 5 分钟
- 推荐免登录
- 统一返回格式 `Result<T>`

## Review Focus

1. **缓存过期后失效** — 新上传的视频应在 5 分钟内出现在推荐中
2. **视频数量不足** — 少于 10 个视频时返回全部
3. **缓存击穿** — 高并发下缓存失效不应导致数据库雪崩

---

### Task 1: 添加 Caffeine 缓存依赖

**Files:**
- Modify: `backend/pom.xml`

**Interfaces:**
- Produces: 添加 `com.github.ben-manes.caffeine:caffeine` 依赖

- [ ] **Step 1: 添加依赖**

在 `backend/pom.xml` 添加 Caffeine 缓存依赖

- [ ] **Step 2: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 3: Commit**

```bash
git add backend/pom.xml
git commit -m "feat: add Caffeine cache dependency"
```

---

### Task 2: 实现推荐服务

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Create: `backend/src/main/java/com/videosite/dto/RecommendResponse.java`

**Interfaces:**
- Consumes: Chapter 3 的 `Video`、`VideoMapper`
- Produces: `getRecommendations() -> RecommendResponse`
- `RecommendResponse` 包含 `hotVideos`（热门，按播放量）、`latestVideos`（最新，按时间）

- [ ] **Step 1: 创建 RecommendResponse**

在 `backend/src/main/java/com/videosite/dto/RecommendResponse.java` 创建：
```java
@Data
public class RecommendResponse {
    private List<VideoListResponse> hotVideos;    // 热门推荐
    private List<VideoListResponse> latestVideos; // 最新推荐
}
```

- [ ] **Step 2: 实现推荐逻辑**

在 `VideoService` 添加 `getRecommendations()`：
- 热门推荐：`views DESC`，取前 10 个
- 最新推荐：`created_at DESC`，取前 10 个
- 使用 `@Cacheable(cacheNames = "recommendations", ttl = 5, timeUnit = MINUTES)` 注解缓存

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/dto/RecommendResponse.java
git commit -m "feat: add recommendation service with caching"
```

---

### Task 3: 实现推荐接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`
- Modify: `backend/src/main/java/com/videosite/config/CacheConfig.java`

**Interfaces:**
- Consumes: `VideoService`, `Result<T>`
- Produces: `GET /api/videos/recommendations` 返回 `Result<RecommendResponse>`

- [ ] **Step 1: 创建缓存配置**

在 `backend/src/main/java/com/videosite/config/CacheConfig.java` 创建：
```java
@Configuration
@EnableCaching
public class CacheConfig {
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCaffeine(Caffeine.newBuilder().expireAfterWrite(5, TimeUnit.MINUTES));
        return manager;
    }
}
```

- [ ] **Step 2: 添加推荐接口**

```java
@GetMapping("/recommendations")
public Result<RecommendResponse> recommendations() {
    return Result.success(videoService.getRecommendations());
}
```

- [ ] **Step 3: 验证推荐接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
curl http://localhost:8080/api/videos/recommendations
```
Expected: 返回 `{"hotVideos":[...], "latestVideos":[...]}`

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/VideoController.java backend/src/main/java/com/videosite/config/CacheConfig.java
git commit -m "feat: add recommendations endpoint with cache"
```

---

### Task 4: 前端首页添加推荐区域

**Files:**
- Modify: `frontend/src/views/Home.vue`

**Interfaces:**
- Consumes: Chapter 1 的 `request` axios 实例
- Consumes: Chapter 7 的 `GET /api/videos/recommendations` 接口
- Consumes: Chapter 4 的 `VideoCard` 组件

- [ ] **Step 1: 添加推荐区域**

修改 `Home.vue`：
- 页面加载时调用 `GET /api/videos/recommendations`
- 顶部展示"热门推荐"横向滚动卡片
- "最新推荐"区域展示网格
- 使用 Element Plus `el-carousel` 或横向滚动容器

- [ ] **Step 2: 验证推荐展示**

访问 `http://localhost:3000`，页面顶部应展示热门推荐和最新推荐

- [ ] **Step 3: Commit**

```bash
git add frontend/src/views/Home.vue
git commit -m "feat: add recommendations section to home page"
```

---

## 自检

**Spec coverage:**
- ✅ Caffeine 缓存依赖（Task 1）
- ✅ 推荐服务（Task 2）
- ✅ 推荐接口（Task 3）
- ✅ 前端推荐展示（Task 4）

**类型一致性检查：**
- `RecommendResponse` 定义清晰，包含 `hotVideos` 和 `latestVideos`
- 接口路径 `/api/videos/recommendations` 前后端一致

**比例检查：**
- 4 个任务，每个聚焦一个可交付成果，长度适中
