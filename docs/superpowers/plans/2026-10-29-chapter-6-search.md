# Chapter 6: 搜索功能 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现视频搜索功能（MVP 阶段使用 LIKE），前端搜索页面。

**Architecture:** 后端提供标题搜索 API，使用 MySQL LIKE 查询。前端搜索页面提供搜索框，展示搜索结果。

**Tech Stack:** Spring Boot 3 + MyBatis Plus Lambda Query / Vue 3 + Element Plus Search + 搜索结果列表

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- MVP 阶段使用 LIKE 搜索（后续迭代升级为全文索引）
- 搜索免登录（SecurityConfig 已有 `GET /api/videos/**` permitAll，无需额外配置）
- 统一返回格式 `Result<T>`
- 关键词长度限制 100 字符
- LIKE 通配符 `%` 和 `_` 必须转义

## Review Focus

1. **空搜索关键词** — 空字符串或纯空格应返回空列表而非全表
2. **特殊字符注入** — LIKE 通配符 `%`、`_` 应被转义
3. **搜索无结果** — 应返回空列表而非错误
4. **超长关键词** — 关键词长度超过 100 字符应返回错误

---

### Task 1: 实现视频搜索服务（TDD）

**Files:**
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`
- Create: `backend/src/test/java/com/videosite/service/VideoServiceTest.java`（新增搜索测试方法）

**Interfaces:**
- Consumes: Chapter 3 的 `Video`、`VideoMapper`
- Produces: `searchVideos(String keyword, int pageNum, int pageSize) -> Page<VideoListResponse>`

- [ ] **Step 1: 写测试 — 正常搜索**

在 `VideoServiceTest.java` 中添加搜索相关测试方法：

```java
@Test
void test_searchVideos_returnsMatchingResults() {
    // given: keyword matches a video title
    // when: searchVideos("测试", 1, 10)
    // then: returns page with matching videos
}

@Test
void test_searchVideos_escapesLikeWildcards() {
    // given: keyword contains LIKE special chars
    // when: searchVideos("100%done", 1, 10)
    // then: % is treated as literal, not wildcard
    // assert: wrapper.getTargetSql() contains ESCAPE clause
}

@Test
void test_searchVideos_emptyKeywordReturnsEmpty() {
    // given: keyword is null or blank
    // when: searchVideos(null, 1, 10)
    // then: returns empty page, does NOT query database
}

@Test
void test_searchVideos_noResultsReturnsEmptyList() {
    // given: keyword matches nothing
    // when: searchVideos("不存在的关键词xyz", 1, 10)
    // then: returns empty page with total=0
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd backend && mvn test -Dtest=VideoServiceTest#test_searchVideos*`
Expected: 编译失败，`searchVideos` 方法不存在

- [ ] **Step 3: 实现搜索逻辑**

在 `VideoService` 添加 `searchVideos(String keyword, int pageNum, int pageSize)`：

```java
/**
 * Search videos by title keyword using LIKE query.
 * Escapes LIKE wildcards (%, _) to prevent injection.
 * Returns empty page for blank keywords (no database query).
 */
public Page<VideoListResponse> searchVideos(String keyword, int pageNum, int pageSize) {
    // 空关键词直接返回空结果，不查数据库
    if (keyword == null || keyword.trim().isEmpty()) {
        return new Page<>(pageNum, pageSize, 0);
    }

    // 转义 LIKE 通配符
    String escaped = keyword.trim()
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_");

    Page<Video> page = new Page<>(pageNum, pageSize);
    LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
    wrapper.like(Video::getTitle, escaped)
           .last("ESCAPE '\\'")
           .orderByDesc(Video::getCreatedAt);
    videoMapper.selectPage(page, wrapper);

    // 复用 getVideoList 中的 uploader 填充逻辑
    List<VideoListResponse> records = new ArrayList<>();
    for (Video video : page.getRecords()) {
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

    Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
    result.setRecords(records);
    return result;
}
```

**关键设计决策：**
- 转义策略：先转义反斜杠 `\`（避免后续转义被误处理），再转义 `%` 和 `_`，配合 SQL `ESCAPE '\'` 子句
- 空关键词：在 Service 层提前返回空 Page，不执行数据库查询，避免全表扫描
- uploader 填充：与 `getVideoList` 保持一致，包含 `uploaderAvatar`

- [ ] **Step 4: 运行测试确认通过**

Run: `cd backend && mvn test -Dtest=VideoServiceTest`
Expected: 所有搜索测试 + 已有测试全绿

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/videosite/service/VideoService.java backend/src/test/java/com/videosite/service/VideoServiceTest.java
git commit -m "feat: add video search service with LIKE query and wildcard escaping"
```

---

### Task 2: 实现搜索接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`

**Interfaces:**
- Consumes: `VideoService`, `Result<T>`
- Produces: `GET /api/videos/search?keyword=xxx&pageNum=1&pageSize=20` 返回 `Result<Page<VideoListResponse>>`

- [ ] **Step 1: 添加搜索接口**

在 `VideoController` 中添加：

```java
@GetMapping("/search")
public Result<Page<VideoListResponse>> search(
    @RequestParam String keyword,
    @RequestParam(defaultValue = "1") int pageNum,
    @RequestParam(defaultValue = "20") int pageSize
) {
    // 关键词长度校验
    if (keyword.trim().length() > 100) {
        return Result.error("搜索关键词过长，最多100字符");
    }
    return Result.success(videoService.searchVideos(keyword, pageNum, pageSize));
}
```

**注意：** `/api/videos/search` 必须放在 `/api/videos/{id}` 之前，否则 `{id}` 会匹配到 "search" 字符串导致类型转换异常。Spring MVC 会优先匹配精确路径，但为安全起见，确保 `/search` 方法定义在 `/{id}` 之前。

- [ ] **Step 2: 验证搜索接口**

Run: `cd backend && mvn spring-boot:run -gs settings.xml`

使用 curl 测试：
```bash
# 正常搜索
curl "http://localhost:8080/api/videos/search?keyword=测试&pageNum=1&pageSize=10"
# 预期: 返回匹配视频列表

# 空关键词
curl "http://localhost:8080/api/videos/search?keyword=&pageNum=1&pageSize=10"
# 预期: 返回空列表，total=0

# 特殊字符
curl "http://localhost:8080/api/videos/search?keyword=%25&pageNum=1&pageSize=10"
# 预期: 返回空列表（%被转义为字面量，不匹配全表）

# 超长关键词
curl "http://localhost:8080/api/videos/search?keyword=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&pageNum=1&pageSize=10"
# 预期: 返回错误 "搜索关键词过长，最多100字符"
```

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/VideoController.java
git commit -m "feat: add video search endpoint with keyword validation"
```

---

### Task 3: 前端搜索页面 + 首页搜索框接入

**Files:**
- Create: `frontend/src/views/Search.vue`
- Modify: `frontend/src/router/index.js`
- Modify: `frontend/src/views/Home.vue`（修改已有搜索框，非新增）

**Interfaces:**
- Consumes: Chapter 1 的 `request` axios 实例
- Consumes: Chapter 6 的 `GET /api/videos/search` 接口
- Consumes: Chapter 4 的 `VideoCard` 组件
- Produces: 搜索页面，搜索框 + 结果列表

- [ ] **Step 1: 创建搜索页面**

在 `frontend/src/views/Search.vue` 创建：
- 使用 Element Plus `el-input` 搜索框，回车或点击搜索
- 从路由 query 参数读取 keyword（支持 `/search?keyword=xxx` 直达）
- 调用 `GET /api/videos/search?keyword=xxx`
- 结果使用 `VideoCard` 组件（来自 Chapter 4）展示
- 空关键词时不发起搜索，显示提示
- 搜索结果为空时显示"未找到相关视频"

**关键逻辑：**
```vue
<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import VideoCard from '../components/VideoCard.vue'

const route = useRoute()
const router = useRouter()
const keyword = ref(route.query.keyword || '')
const results = ref([])
const loading = ref(false)
const total = ref(0)
const pageNum = ref(1)
const pageSize = 20

async function doSearch() {
  const kw = keyword.value.trim()
  if (!kw) {
    ElMessage.warning('请输入搜索关键词')
    return
  }
  loading.value = true
  try {
    const res = await request.get('/videos/search', {
      params: { keyword: kw, pageNum: pageNum.value, pageSize: pageSize }
    })
    const data = res.data
    results.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error('搜索失败')
  } finally {
    loading.value = false
  }
}

function onSearchSubmit() {
  // 更新 URL query，支持分享/刷新
  router.push({ path: '/search', query: { keyword: keyword.value.trim() } })
}

watch(() => route.query.keyword, (newKw) => {
  if (newKw !== undefined) {
    keyword.value = newKw
    pageNum.value = 1
    doSearch()
  }
})

onMounted(() => {
  if (keyword.value.trim()) {
    doSearch()
  }
})
</script>
```

- [ ] **Step 2: 添加路由**

在 `router/index.js` 中添加 `/search` → Search.vue（免登录，不需要 requiresAuth）

- [ ] **Step 3: 修改 Home.vue 已有搜索框**

Home.vue 已有搜索框（`searchQuery` + `handleSearch`），当前 `handleSearch` 只弹提示。改为跳转到搜索页：

```js
function handleSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) return
  router.push({ path: '/search', query: { keyword: kw } })
}
```

同时移除 `ElMessage.info('搜索功能将在 Chapter 6 实现')` 这行占位代码。

- [ ] **Step 4: 验证搜索页面**

访问 `http://localhost:3000`，在首页搜索框输入关键词回车，应跳转到 `/search?keyword=xxx` 并展示结果。

直接访问 `http://localhost:3000/search?keyword=测试`，应展示搜索结果。

空关键词搜索应显示提示。

- [ ] **Step 5: Commit**

```bash
git add frontend/src/views/Search.vue frontend/src/router/index.js frontend/src/views/Home.vue
git commit -m "feat: add frontend search page and wire up home search bar"
```

---

## 自检

**Spec coverage:**
- ✅ 搜索服务（Task 1）
- ✅ 搜索接口（Task 2）
- ✅ 前端搜索页面（Task 3）

**类型一致性检查：**
- 接口路径 `/api/videos/search` 前后端一致
- 返回类型 `Page<VideoListResponse>` 与 Chapter 4 `getVideoList` 一致
- `VideoListResponse` 包含 `uploaderAvatar`（Chapter 5 已加）

**安全性检查：**
- ✅ LIKE 通配符 `%`、`_` 已转义
- ✅ 空关键词不查数据库
- ✅ 关键词长度限制 100 字符
- ✅ 搜索免登录（SecurityConfig 已有 GET /api/videos/** permitAll）

**路由顺序检查：**
- ✅ `/api/videos/search` 定义在 `/api/videos/{id}` 之前，避免 "search" 被当作 {id} 匹配

**比例检查：**
- 3 个任务，每个聚焦一个可交付成果，长度适中
