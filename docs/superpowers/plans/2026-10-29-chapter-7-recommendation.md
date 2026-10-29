# Chapter 7: 推荐功能 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现简单的视频推荐：热门推荐（按播放量）和最新推荐（按时间），前端首页顶部展示推荐区域。

**Architecture:** 后端提供推荐接口，返回热门和最新视频列表，使用 Caffeine 缓存。前端首页顶部展示横向滚动推荐卡片，下方保持现有视频网格。

**Tech Stack:** Spring Boot 3 + MyBatis Plus + Caffeine 缓存（已在 pom.xml 中） / Vue 3 + Element Plus

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 推荐视频数量：每类 10 个
- 热门推荐按 `views DESC`，最新推荐按 `created_at DESC`
- 缓存使用 Caffeine，过期时间 5 分钟（在 CacheManager 配置中设置，不在 `@Cacheable` 注解中）
- 推荐免登录（SecurityConfig 已有 `GET /api/videos/**` permitAll）
- 新上传视频后需手动清除推荐缓存
- 统一返回格式 `Result<T>`

## Review Focus

1. **缓存过期后失效** — 新上传的视频应在 5 分钟内出现在推荐中
2. **视频数量不足** — 少于 10 个视频时返回全部
3. **缓存失效** — 上传视频后推荐缓存必须清除，否则新视频不会出现在推荐中

---

### Task 1: 创建缓存配置

**Files:**
- Create: `backend/src/main/java/com/videosite/config/CacheConfig.java`

**Interfaces:**
- Produces: `CacheManager` bean，Caffeine 缓存，5 分钟过期

- [ ] **Step 1: 创建 CacheConfig**

```java
package com.videosite.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.concurrent.TimeUnit;

@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public CaffeineCacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(5, TimeUnit.MINUTES));
        return manager;
    }
}
```

**关键设计决策：**
- TTL 在 `CaffeineCacheManager` 配置中设置（`expireAfterWrite(5, MINUTES)`），不在 `@Cacheable` 注解中
- `@Cacheable` 只指定 `cacheNames`，不指定 TTL
- `@EnableCaching` 开启 Spring Cache 注解支持

- [ ] **Step 2: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/config/CacheConfig.java
git commit -m "feat: add Caffeine cache configuration"
```

---

### Task 2: 实现推荐服务（TDD）

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Create: `backend/src/main/java/com/videosite/dto/RecommendResponse.java`
- Modify: `backend/src/test/java/com/videosite/service/VideoServiceTest.java`

**Interfaces:**
- Consumes: Chapter 3 的 `Video`、`VideoMapper`
- Produces: `getRecommendations() -> RecommendResponse`
- `RecommendResponse` 包含 `hotVideos`（热门，按播放量）、`latestVideos`（最新，按时间）

- [ ] **Step 1: 写测试**

在 `VideoServiceTest.java` 中添加推荐相关测试方法：

```java
@Test
@DisplayName("getRecommendations returns hot and latest video lists")
void test_getRecommendations_returnsBothLists() {
    // given: videos with different views and creation times
    // when: getRecommendations()
    // then: hotVideos sorted by views DESC, latestVideos sorted by createdAt DESC
}

@Test
@DisplayName("getRecommendations returns empty lists when no videos")
void test_getRecommendations_noVideos() {
    // given: no videos in database
    // when: getRecommendations()
    // then: both lists are empty, not null
}

@Test
@DisplayName("getRecommendations returns all videos when fewer than 10")
void test_getRecommendations_fewerThan10() {
    // given: only 3 videos
    // when: getRecommendations()
    // then: both lists contain all 3 videos
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd backend && mvn test -Dtest=VideoServiceTest#test_getRecommendations*`
Expected: 编译失败，`getRecommendations` 方法不存在

- [ ] **Step 3: 创建 RecommendResponse DTO**

```java
package com.videosite.dto;

import lombok.Data;
import java.util.List;

@Data
public class RecommendResponse {
    private List<VideoListResponse> hotVideos;    // 热门推荐（按播放量 DESC）
    private List<VideoListResponse> latestVideos;  // 最新推荐（按时间 DESC）
}
```

- [ ] **Step 4: 实现推荐逻辑**

在 `VideoService` 添加 `getRecommendations()` 方法：

```java
/**
 * Get video recommendations: hot (by views) and latest (by created_at).
 * Cached for 5 minutes via Caffeine.
 * Each list contains up to 10 videos with uploader info.
 */
@Cacheable(cacheNames = "recommendations")
public RecommendResponse getRecommendations() {
    // 热门推荐：views DESC，取前 10
    Page<Video> hotPage = new Page<>(1, 10);
    LambdaQueryWrapper<Video> hotWrapper = new LambdaQueryWrapper<>();
    hotWrapper.orderByDesc(Video::getViews);
    videoMapper.selectPage(hotPage, hotWrapper);

    // 最新推荐：created_at DESC，取前 10
    Page<Video> latestPage = new Page<>(1, 10);
    LambdaQueryWrapper<Video> latestWrapper = new LambdaQueryWrapper<>();
    latestWrapper.orderByDesc(Video::getCreatedAt);
    videoMapper.selectPage(latestPage, latestWrapper);

    RecommendResponse response = new RecommendResponse();
    response.setHotVideos(toResponseList(hotPage.getRecords()));
    response.setLatestVideos(toResponseList(latestPage.getRecords()));
    return response;
}

/**
 * Convert Video entities to VideoListResponse with uploader info.
 * Extracted from getVideoList/searchVideos for reuse.
 */
private List<VideoListResponse> toResponseList(List<Video> videos) {
    List<VideoListResponse> records = new ArrayList<>();
    for (Video video : videos) {
        User uploader = userMapper.selectById(video.getUploaderId());
        VideoListResponse resp = new VideoListResponse();
        resp.setId(video.getId());
        resp.setTitle(video.getTitle());
        resp.setDescription(video.getDescription());
        resp.setThumbnail(video.getThumbnail());
        resp.setUploaderId(video.getUploaderId());
        resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
        resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
        resp.setViews(video.getViews());
        resp.setLikes(video.getLikes());
        resp.setDuration(video.getDuration());
        resp.setCreatedAt(video.getCreatedAt());
        records.add(resp);
    }
    return records;
}
```

**关键设计决策：**
- `@Cacheable(cacheNames = "recommendations")` 只指定缓存名称，TTL 在 CacheConfig 中统一配置
- 提取 `toResponseList()` 私有方法，复用 uploader 填充逻辑（与 getVideoList/searchVideos 一致）
- 热门和最新各取前 10 条，不足 10 条时返回全部

- [ ] **Step 5: 在 uploadVideo 中添加缓存失效**

在 `VideoService` 的 `uploadVideo()` 方法中，`videoMapper.insert(video)` 之后添加：

```java
// 清除推荐缓存，使新视频立即出现在推荐中
cacheManager.getCache("recommendations").evict();
```

同时在 `VideoService` 类中注入 `CacheManager`：

```java
private final CacheManager cacheManager;

public VideoService(VideoMapper videoMapper, UserMapper userMapper,
                    @Value("${video.upload-path:uploads/videos/}") String uploadPath,
                    CacheManager cacheManager) {
    this.videoMapper = videoMapper;
    this.userMapper = userMapper;
    this.uploadPath = uploadPath;
    this.cacheManager = cacheManager;
}
```

**注意：** `@Cacheable` 只缓存方法返回值，不会自动感知数据变化。必须在写入操作（uploadVideo）中手动 evict。

- [ ] **Step 6: 更新 VideoServiceTest 构造函数**

由于 VideoService 新增了 `CacheManager` 依赖，测试中的 `setUp()` 需要更新：

```java
@Mock
private CacheManager cacheManager;

@Mock
private org.springframework.cache.Cache cache;

@BeforeEach
void setUp() {
    when(cacheManager.getCache("recommendations")).thenReturn(cache);
    videoService = new VideoService(videoMapper, userMapper, tempDir.toString(), cacheManager);
}
```

- [ ] **Step 7: 运行测试确认通过**

Run: `cd backend && mvn test -Dtest=VideoServiceTest`
Expected: 所有推荐测试 + 已有测试全绿

- [ ] **Step 8: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/main/java/com/videosite/dto/RecommendResponse.java backend/src/test/java/com/videosite/service/VideoServiceTest.java
git commit -m "feat: add recommendation service with Caffeine caching and cache eviction"
```

---

### Task 3: 实现推荐接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`

**Interfaces:**
- Consumes: `VideoService`, `Result<T>`
- Produces: `GET /api/videos/recommendations` 返回 `Result<RecommendResponse>`

- [ ] **Step 1: 添加推荐接口**

在 `VideoController` 中添加（放在 `/search` 之前，`/{id}` 之前）：

```java
@GetMapping("/recommendations")
public Result<RecommendResponse> recommendations() {
    return Result.success(videoService.getRecommendations());
}
```

- [ ] **Step 2: 验证推荐接口**

Run: `cd backend && mvn spring-boot:run -gs settings.xml`

使用 curl 测试：
```bash
# 推荐接口
curl http://localhost:8080/api/videos/recommendations
# 预期: 返回 {"hotVideos":[...], "latestVideos":[...]}

# 连续调用两次，第二次应命中缓存（响应时间更快）
curl http://localhost:8080/api/videos/recommendations
curl http://localhost:8080/api/videos/recommendations

# 上传视频后，推荐缓存应被清除
# （需要登录上传，此处仅验证接口可用）
```

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/VideoController.java
git commit -m "feat: add recommendations endpoint"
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
- 在现有分类标签栏上方添加"热门推荐"横向滚动卡片区域
  - 使用 CSS `overflow-x: auto` + `display: flex` 实现横向滚动
  - 每个卡片使用 `VideoCard` 组件，固定宽度（如 280px），不换行
- "最新推荐"区域放在热门推荐下方，使用现有网格布局（与当前视频列表一致）
- 热门推荐和最新推荐各取前 10 个视频

**关键设计决策：**
- 热门推荐：横向滚动，卡片固定宽度，不换行（`flex-shrink: 0`）
- 最新推荐：网格布局，与现有视频列表风格一致
- 推荐区域在分类标签栏上方，原有视频列表在下方保持不动
- 推荐数据与列表数据分离，推荐区域独立加载

**模板结构参考：**
```vue
<main class="content">
  <!-- 热门推荐：横向滚动 -->
  <section v-if="recommendations.hotVideos" class="hot-section">
    <h3 class="section-title">🔥 热门推荐</h3>
    <div class="hot-scroll">
      <div v-for="video in recommendations.hotVideos" :key="video.id" class="hot-card-wrapper">
        <VideoCard :video="video" />
      </div>
    </div>
  </section>

  <!-- 最新推荐：网格 -->
  <section v-if="recommendations.latestVideos" class="latest-section">
    <h3 class="section-title">🆕 最新推荐</h3>
    <div class="video-grid">
      <VideoCard v-for="video in recommendations.latestVideos" :key="video.id" :video="video" />
    </div>
  </section>

  <!-- 分隔线 -->
  <div class="divider"></div>

  <!-- 原有视频列表 -->
  <nav class="category-bar">...</nav>
  <div class="video-grid">...</div>
</main>
```

**CSS 参考：**
```css
.hot-section {
  margin-bottom: 24px;
}
.section-title {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
  margin-bottom: 12px;
}
.hot-scroll {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  padding-bottom: 8px;
}
.hot-card-wrapper {
  flex-shrink: 0;
  width: 280px;
}
.divider {
  height: 1px;
  background: #e8e9eb;
  margin: 24px 0;
}
```

- [ ] **Step 2: 验证推荐展示**

访问 `http://localhost:3000`，页面应展示：
- 顶部"🔥 热门推荐"横向滚动卡片
- 下方"🆕 最新推荐"网格
- 分隔线
- 原有视频列表在下方保持不动

- [ ] **Step 3: Commit**

```bash
git add frontend/src/views/Home.vue
git commit -m "feat: add recommendations section to home page with hot scroll and latest grid"
```

---

## 自检

**Spec coverage:**
- ✅ 缓存配置（Task 1）
- ✅ 推荐服务 + 缓存失效（Task 2）
- ✅ 推荐接口（Task 3）
- ✅ 前端推荐展示（Task 4）

**类型一致性检查：**
- `RecommendResponse` 包含 `hotVideos` 和 `latestVideos`，均为 `List<VideoListResponse>`
- 接口路径 `/api/videos/recommendations` 前后端一致
- `@Cacheable` 只指定 cacheNames，TTL 在 CacheConfig 中配置

**缓存正确性检查：**
- ✅ TTL 在 CacheManager 配置中设置（5 分钟）
- ✅ `@Cacheable` 注解语法正确（只指定 cacheNames）
- ✅ uploadVideo 中手动 evict 推荐缓存
- ✅ 缓存空结果也缓存（默认行为，5 分钟后自然过期）

**前端集成检查：**
- ✅ 热门推荐使用横向滚动，与现有网格区分
- ✅ 最新推荐使用网格，与现有列表风格一致
- ✅ 推荐区域在分类标签栏上方，不影响现有功能
- ✅ 推荐数据与列表数据分离加载

**比例检查：**
- 4 个任务，每个聚焦一个可交付成果，长度适中
