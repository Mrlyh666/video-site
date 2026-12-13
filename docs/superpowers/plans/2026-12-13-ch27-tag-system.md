# ch27 视频标签体系 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把 ch25 的描述级 `#标签` 补成真正的视频标签体系：`video_tags` 表 + 迁移、上传表单选标签并落库、视频卡片展示标签、首页按标签筛选。

**Architecture:** 新增 `video_tags` 多对多表（`(video_id, name)` 唯一，`sort_order` 决定顺序）；`VideoTagService` 负责去重/上限/归属校验与增删查；上传在 `merge`→`finalizeVideo` 阶段写入标签；首页标签点击走后端 `/api/videos?tagId=` 筛选，既有 Home 标签 UI 改为后端数据来源并变成真实筛选。

**Tech Stack:** Java 17 + Spring Boot 3.5 + MyBatis-Plus + Vue 3 + Element Plus。

**Spec:** `docs/superpowers/specs/2026-12-13-ch27-tag-system-design.md`

## Global Constraints

- 表结构变更必须同时写 `schema.sql` 与 `VideoSchemaMigration`（无 Flyway，幂等）。
- 标签相关接口全部需登录，权限用 `SecurityContextHolder` 取 userId。
- 单测不连真库、不调真模型；标签保存只测 service 逻辑（mock mapper）。
- 验收门禁 `scripts/verify.ps1` 必须 EXIT=0；报告贴真实汇总行（如 `Tests run: N, Failures: 0, Errors: 0`）。
- 实测造的标签数据必须清理并写进汇报（AGENTS.md §6）。

## Review Focus

1. **迁移幂等**：已有库（无 `video_tags`）启动后不能崩，`VideoSchemaMigration` 必须用 `CREATE TABLE IF NOT EXISTS` + `CREATE INDEX IF NOT EXISTS`；新库也必须能建表。
2. **归属校验先于写库**：非拥有者（或对不存在的视频）保存标签必须报 `视频不存在或无权操作`，不能写脏行。
3. **标签上限/去重**：单个视频超 10 个、重复名、重复标签必须被拒绝或跳过，不能静默越界写库。
4. **上传阻塞**：标签保存失败不能让 merge/上传报错（不阻塞主流程）；所以标签写入放在 `finalizeVideo` 中且在抛错路径之后、返回响应之前。
5. **首页筛选正确性**：`tagId` 参数拼接到列表查询必须与排序参数隔离，筛选结果与 URL 页码一致；既有"换一换/随机"行为不能被标签筛选破坏。
6. **既有 UI 兼容性**：Home 标签弹窗保留、localStorage 恢复逻辑保留，只改数据源；标签点击要能筛出对应视频。

---

### Task 1: 表结构、实体、Mapper 与迁移

**Files:**
- Create: `backend/src/main/java/com/videosite/entity/VideoTag.java`
- Create: `backend/src/main/java/com/videosite/mapper/VideoTagMapper.java`
- Modify: `backend/src/main/resources/schema.sql`
- Modify: `backend/src/main/java/com/videosite/config/VideoSchemaMigration.java`

**Interfaces:**
- Produces: `VideoTag`（id/videoId/name/sortOrder/createdAt/updatedAt，`@TableName("video_tags")`）；`VideoTagMapper extends BaseMapper<VideoTag>`；`VideoTag.getVideoId()/getName()/getSortOrder()`。

- [ ] **Step 1: schema.sql 追加**

```sql
CREATE TABLE IF NOT EXISTS video_tags (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  video_id BIGINT NOT NULL,
  name VARCHAR(50) NOT NULL,
  sort_order INT NOT NULL DEFAULT 0,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_video_tags_video_name (video_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX IF NOT EXISTS idx_video_tags_name ON video_tags (name);
```

- [ ] **Step 2: VideoTag 实体**（`@TableName("video_tags")`，字段如上，Lombok `@Data`）
- [ ] **Step 3: VideoTagMapper**（`public interface VideoTagMapper extends BaseMapper<VideoTag>`）
- [ ] **Step 4: VideoSchemaMigration 追加迁移**

```java
// 在 run() 末尾追加（幂等：IF NOT EXISTS）：
public static void run() {
    // ... 既有步骤 ...
    new VideoSchemaMigrationV3().run();   // 或直接：
    // SQL:
    // CREATE TABLE IF NOT EXISTS video_tags (... UNIQUE KEY uk_video_tags_video_name (video_id, name) ...);
    // CREATE INDEX IF NOT EXISTS idx_video_tags_name ON video_tags (name);
}
```

- [ ] **Step 5: 编译 + 确认迁移存在**

Run: `cd backend && $env:MYSQL_PASSWORD='1234'; mvn -q -gs settings.xml -DskipTests compile`
Expected: 编译成功；本地库执行 `SHOW TABLES LIKE 'video_tags';` 与 `SHOW INDEX FROM video_tags;` 能看到新表与唯一键/索引。

### Task 2: VideoTagService 与单测

**Files:**
- Create: `backend/src/main/java/com/videosite/service/VideoTagService.java`
- Create: `backend/src/test/java/com/videosite/service/VideoTagServiceTest.java`

**Interfaces:**
- Produces: `VideoTagService` 构造参数 `(VideoTagMapper videoTagMapper)`；
  - `List<VideoTag> listByVideo(Long videoId)`
  - `List<VideoTag> listDistinct()`（返回所有标签，供首页标签栏）
  - `List<String> saveTags(Long videoId, List<String> tags)`（去重、上限 10、跳过已有标签，返回新建标签；非法抛 `IllegalArgumentException`）
  - `void deleteByVideo(Long videoId)`
  - `boolean existsByName(Long videoId, String name)`

- [ ] **Step 1: 写单测**（`VideoTagServiceTest`，`@ExtendWith(MockitoExtension.class)`，`@Mock VideoTagMapper`，`@BeforeEach` 构造 service）

```java
class VideoTagServiceTest {
    @Mock private VideoTagMapper videoTagMapper;
    private VideoTagService service;
    @BeforeEach void setUp() { service = new VideoTagService(videoTagMapper); }
    // 用例：saveTags 去重且不越上限；saveTags 超 10 个抛异常；saveTags 重复名跳过已有；saveTags 非拥有者（不适用，服务层只按 videoId）不会误写；listByVideo 返回标签；deleteByVideo 删除；existsByName
}
```

- [ ] **Step 2: 实现 VideoTagService**（去重用 `LinkedHashSet`，顺序保留；`saveTags` 先 `selectList` 查已有，已存在的直接跳过，只插入新标签，`sortOrder` 按插入顺序从 0 递增；非空列表且为空标签列表直接返回；>10 抛 `IllegalArgumentException("单个视频最多10个标签")`）
- [ ] **Step 3: 跑单测**

Run: `cd backend && $env:MYSQL_PASSWORD='1234'; mvn -gs settings.xml test -Dtest=VideoTagServiceTest`
Expected: `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` + BUILD SUCCESS。

### Task 3: 标签接口（TagController + VideoTagController）与 VideoController 挂接

**Files:**
- Create: `backend/src/main/java/com/videosite/dto/TagCreateRequest.java`（`@Data`，`@NotBlank @Size(max=20) name`，`@Size(max=6) sortBy`）
- Create: `backend/src/main/java/com/videosite/dto/TagUpdateRequest.java`（`@Data`，`name`、`sortBy`，均可空）
- Create: `backend/src/main/java/com/videosite/controller/TagController.java`（`@RequestMapping("/api/tags")`，全部登录）
- Create: `backend/src/main/java/com/videosite/controller/VideoTagController.java`（`@RequestMapping("/api/videos/tags")`，全部登录）
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`（加视频标签相关接口，见下）
- Create: `backend/src/test/java/com/videosite/controller/TagControllerTest.java`（如环境允许，至少覆盖越权/空名失败）

**Interfaces:**
- 生产（Produces）：
  - `TagController`：`GET /api/tags` → `Result<List<Tag>>`（`listDistinct()` 映射）；`POST /api/tags` `(TagCreateRequest)` → `Result<Void>`；`PUT /api/tags/{id}` `(TagUpdateRequest)` → `Result<Void>`；`DELETE /api/tags/{id}` → `Result<Void>`
  - `VideoTagController`：`GET /api/videos/tags` → `Result<List<VideoTag>>`（当前用户视频的标签）；`POST /api/videos/tags` `{ videoId, tags: List<String> }` → `Result<List<String>>`（返回新建标签 id 列表）；`GET /api/videos/tags/{videoId}` → `Result<List<VideoTag>>`
  - `VideoController`：`GET /api/videos/tags/{videoId}` 与 `POST /api/videos/tags` 由 `VideoTagController` 承担，故 VideoController 只加（可选）一个便捷接口，若无直接合并，本任务不强制改 VideoController（避免重复定义冲突）。

- [ ] **Step 1: 写标签接口 + 单测**：按上面方法/路径实现；单测用 Mockito 测 controller 委托（可选，优先保证 service 单测已过）。
- [ ] **Step 2: 跑全量单测**（至少 `VideoTagServiceTest` + 新 controller 测试）

Run: `cd backend && $env:MYSQL_PASSWORD='1234'; mvn -gs settings.xml test -Dtest='VideoTagServiceTest,TagControllerTest'`
Expected: `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` + BUILD SUCCESS。

### Task 4: 上传流程持久化标签（merge → finalizeVideo）

**Files:**
- Modify: `backend/src/main/java/com/videosite/dto/UploadMergeRequest.java`（加 `List<String> tags`）
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`（finalizeVideo 增加 `List<String> tags` 参数，写入标签）
- Modify: `backend/src/main/java/com/videosite/service/ChunkedUploadService.java`（merge 透传 tags 到 finalizeVideo）
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`（注入 VideoTagService 字段，best-effort：非空且 service 非空时写入）
- Modify: `backend/src/test/java/com/videosite/service/ChunkedUploadServiceTest.java`（更新 finalizeVideo 参数匹配）

**Interfaces:**
- Produces: `finalizeVideo(Path, String, String, String, Long, Long, List<String> tags)`；`ChunkedUploadService.merge` 调用时传 `request.getTags()`。
- 关键约束：标签写入放在 `finalizeVideo` 的**返回响应之前**、不参与文件移动与 Video 插入的成功路径；service 为 null（如单测）时跳过，不影响既有行为。

- [ ] **Step 1: 改签名与透传**：按上面文件实现；`finalizeVideo` 在插入 Video 之后、返回响应前调用标签写入（`videoTagService == null` 则跳过）。
- [ ] **Step 2: 更新 ChunkedUploadServiceTest 的 finalizeVideo 匹配**：把 `eq(100L), isNull())` 改为带 `isNull()` 的 tags 匹配（`isNull()`）。
- [ ] **Step 3: 跑测试**

Run: `cd backend && $env:MYSQL_PASSWORD='1234'; mvn -gs settings.xml test -Dtest='ChunkedUploadServiceTest,VideoTagServiceTest'`
Expected: `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` + BUILD SUCCESS。

### Task 5: VideoCard 展示标签

**Files:**
- Modify: `frontend/src/components/VideoCard.vue`（在卡片信息区显示标签）

**Interfaces:**
- 前端：`VideoCard` 接收 `video` prop（已含标签字段 `tags`，由 `/api/videos` 列表响应携带，或由 VideoDetailResponse 携带）；模板加：

```vue
<div class="video-tags">
  <el-tag v-for="t in video.tags" :key="t" size="small" class="video-tag">{{ t }}</el-tag>
</div>
```

- [ ] **Step 1: 实现 VideoCard 标签展示**：`video.tags` 为数组时展示 `el-tag`，无标签时不显示该区块。
- [ ] **Step 2: 前端编译检查**

Run: `cd frontend && npm run build`
Expected: `✓ built in ...s`（构建成功）。

### Task 6: 首页真实标签筛选 + Home UI 数据源改造

**Files:**
- Modify: `frontend/src/api/video.js`（加 `getVideosByTag(tagId)`、`saveVideoTags(videoId, tags)`）
- Create: `frontend/src/api/tag.js`（`listTags()`、`createTag(name, sortBy)`、`updateTag(id, name, sortBy)`、`deleteTag(id)`）
- Modify: `frontend/src/views/Home.vue`（标签点击改为真实筛选；保留增删改弹窗；localStorage 恢复保留）

**Interfaces:**
- 前端 API：`getVideosByTag(tagId)` 调 `GET /videos?pageNum=&pageSize=&sortBy=&tagId=`；`saveVideoTags(videoId, tags)` 调 `POST /videos/tags`。
- Home 改造：`changeSort(tag)` 在选中自定义标签时，`activeTagId` 作为 `tagId` 传筛选；其余排序逻辑不变；`loadTags()` 改为从 `GET /api/tags` 拉取后端标签（含默认标签），保留 localStorage 覆盖的自定义标签逻辑（或直接以接口标签为准，需保证与后端一致）；标签点击后 `fetchVideos()` 传 `tagId`。

- [ ] **Step 1: 写前端 API 封装与 Home 筛选逻辑**：按上面接口实现；确保 `fetchVideos` 支持 `tagId` 参数。
- [ ] **Step 2: 前端验收**

Run: `cd frontend && npm run verify`
Expected: `Test Files ... passed / Tests ... passed` + `✓ built in ...s`，EXIT=0。

### Task 7: 全量验收、清理与提交

- [ ] **Step 1: 跑全量门禁**

Run: `pwsh -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`（仓库根目录）
Expected: 末行 `ALL CHECKS PASSED`，EXIT=0（后端 + 前端 test&build）。

- [ ] **Step 2: 接口实测**（成功 + 失败路径）：登录 → 标签增删改；`POST /api/videos/tags` 保存标签；`GET /api/videos/tags/{id}`；越权保存（401/无权）、空名、超长名失败路径；`GET /api/videos?tagId=xxx` 筛选成功与失败。造的测试标签删除，DB 回原状。
- [ ] **Step 3: 浏览器实测**：`/` 点标签筛出对应标签视频；视频卡片显示标签；`/upload` 上传后标签出现（真实上传测试，如环境允许；否则标注"未实测"）。
- [ ] **Step 4: 清理并提交**

删除实测造的标签；`git add -A`；提交（含后端/前端/文档），推送 master。
