# ch27 视频标签体系（上传打标 + 首页按标签筛选）

> 目标：视频可以带最多 10 个标签，上传时可选可自定义，卡片上直接可见，首页标签栏点一下就按标签筛选。
> 定位：`docs/ai-features-porting-plan.md` 里「不依赖外部模型的内容发现」那条线——ch25 的 `#标签` 只活在描述文本里，本章把它变成真正的表。
> 一句话原则：**标签是视频的属性，不是全站字典**——所以没有标签管理后台，也没有 `tagId`。

## 1. 设计决定（和 spec 的偏差要写清楚）

| 项 | spec 原案 | 实际实现 | 为什么改 |
|---|---|---|---|
| 数据模型 | `video_tags(video_id, tag_id, sort_order)` + 全局 `tags` 表 | `video_tags(video_id, name, sort_order)`，无全局表 | 标签只有"用户给这个视频起的名字"，跨视频复用没有业务价值；省一张表、省一套增删改接口 |
| 首页筛选 | `GET /api/videos?tagId=3` | `GET /api/videos?tag=前端`（按名） | 没有 tagId 可用；按名筛选也符合用户看到的东西 |
| 标签字典接口 | CRUD | 只读 `GET /api/tags` | 没有字典就没有写语义；默认标签（最新/最多播放）由后端固定返回，带 `sortBy` 区分是排序还是筛选 |
| 标签来源 | 固定池 + 自定义 | 后端全站标签名 + 前端本地自定义排序标签 | 首页标签栏复用了 ch1x 的"自定义排序标签"能力，不另造一套 |

## 2. 改动清单（8 层，这就是 AGENTS.md §8 模板的实战版）

| 层 | 文件 | 改了什么 |
|---|---|---|
| DDL | `backend/src/main/resources/schema.sql` | `video_tags` 建表 + `uk_video_tags_video_name` + `idx_video_tags_name`；`video_uploads.tags`（TEXT，暂存 init 的标签） |
| 迁移 | `backend/src/main/java/com/videosite/config/VideoSchemaMigration.java` | `createVideoTagTableIfNotExists()`、`addVideoUploadTagsColumnIfNotExists()`，都在 `run()` 里注册（幂等） |
| 实体 | `entity/VideoTag.java`、`mapper/VideoTagMapper.java` | `@TableName("video_tags")`、`@TableId(type = IdType.AUTO)` |
| DTO | `dto/Tag.java`（`name` + `sortBy`）、`dto/VideoListResponse.java`（+`tags`）、`dto/UploadInitRequest.java`（+`tags`）、`dto/UploadMergeRequest.java`（+`tags`） | `UploadMergeRequest` 才能把 init 时选的标签带进 finalize |
| Service | `service/VideoTagService.java`（新）、`service/VideoService.java`（列表 `tag` 筛选 + `toResponseList` 批量补标签）、`service/ChunkedUploadService.java`（init 存 tags / merge 传 tags） | 列表补标签用 `mapTagNames(videoIds)` 一次查完，禁止 N+1 |
| Controller | `controller/TagController.java`（新）、`controller/VideoTagController.java`（新）、`controller/VideoController.java`（`tag` 参数） | 写接口先 `isVideoOwner`；顺手挡住已软删视频 |
| 安全 | `config/SecurityConfig.java` | `GET /api/tags` 匿名可读；写接口走默认"需登录" |
| 前端 | `api/tag.js`（新）、`components/VideoCard.vue`、`views/Home.vue`、`views/Upload.vue` | 卡片前 3 个标签胶囊、首页标签栏合并后端标签、上传页多选（上限 10、可自定义） |

## 3. 关键实现点

- **上传链路透传**：`init(uploadId, fileMd5, fileName, fileSize, userId, tags)` 把标签 JSON 存进 `video_uploads.tags`；`merge` 时读回来传给 `finalizeVideo(...)`，视频真正入库时一起写 `video_tags`。这样用户刷新页面、断点续传都不会丢标签。
- **校验在前、删除在后**：`replaceTags` 的顺序是「解析+校验 → 删旧 → 写新」。第一版写成「删旧 → saveTags」，一次 11 个标签的非法请求就把视频已有标签删光了（实测见第 5 节）。
- **列表筛选用子查询**：`wrapper.apply("id IN (SELECT video_id FROM video_tags WHERE name = {0})", tag.trim())`，`{0}` 由 MyBatis-Plus 参数化，配合分页/排序不打架。
- **批量补标签**：`toResponseList` 里 `tagMap = videoTagService.mapTagNames(ids)`，20 条视频只多一次查询。
- **上限与命名**：单视频 10 个、标签名 ≤20 字符、trim + 去重（保留首次出现顺序），`sort_order` 重排为 0..n-1。

## 4. 接口

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/tags` | 匿名 | 标签栏：默认标签（`sortBy` 非空）+ 全站视频标签名（去重） |
| GET | `/api/videos/tags/{videoId}` | 匿名 | 某视频的标签名列表 |
| POST | `/api/videos/tags/{videoId}` | 登录 + 本人 | body `{tags:[...]}`，覆盖式保存（空数组=清空） |
| GET | `/api/videos?tag=前端` | 匿名 | 按标签名筛选列表；`VideoListResponse.tags` 同时返回标签 |

失败语义：非本人/视频不存在/已删除 → `视频不存在或无权操作`；缺 `tags` 字段 → `缺少 tags 字段（传空数组表示清空标签）`；超限 → `单个视频最多 10 个标签，当前 N 个` / `标签名最多 20 个字符`（都是 HTTP 200 + `code:500`，与项目既有约定一致）。

## 5. 验证证据（2026-12-13）

- 后端：`Tests run: 311, Failures: 0, Errors: 0, Skipped: 1` + `BUILD SUCCESS`。
- 前端：`Test Files 6 passed` / `Tests 68 passed` / `built in 13.15s`。
- 全量门禁：`powershell -File scripts\verify.ps1` → `ALL CHECKS PASSED`（EXIT=0）。
- 接口实测（本地起后端 + 真实的 192.168.1.101 库）：匿名 `GET /api/tags` 200；`POST /api/videos/tags/9 {tags:["前端","算法"]}` 200 → 库里 2 行、HEX 为 `E5898DE7ABAF`/`E7AE97E6B395`；重复名去重；越权（video 6 属 user2）拒绝；11 个标签 → `当前 11 个`；名超 20 → 拒绝；缺字段 → 拒绝；`video 999999` / 已删除的 video 1 → 拒绝；`GET /api/videos?tag=前端` → `total=1, ids=9`。
- **踩坑（我自己写坏的）**：`replaceTags` 先删后校验，失败请求清空了视频 9 的标签（`COUNT(*)=0`、`tag=前端` 查出 0 条）。改成"先校验、后删写"并加 `@Transactional`，补了回归单测 `test_replaceTags_invalidInput_keepsExistingTags`（断言 `delete`/`insert` 一次都没被调用），重测：非法请求后库里仍是 2 行。
- 浏览器实测（vite 3000 + 后端 8080）：首页标签栏出现 `最新 / 最多播放 / 前端 / 算法`；卡片显示 `前端算法` 胶囊；点「前端」后列表只剩该视频；上传页「标签」表单项存在，下拉选项为 `前端 / 算法`。测试标签已清空（`video_tags` 0 行）。

## 6. 已知限制

- 标签没有审核、没有热门统计（`countVideosByTag` 已实现但前端暂未展示）。
- 首页标签栏在标签很多时会很长——没有折叠/滚动分批（沿用既有 `category-scroll` 横向滚动）。
- 标签筛选和「换一换」共用 `tag` 参数，换一换时仍然是筛选结果内的随机（符合预期）。

## 7. 学到的

1. **"先删后写"这类覆盖式保存，校验必须前置**，否则一次非法请求就是一次数据丢失；单测要断言"失败时 mock 的 delete 没被调用"，而不只是断言抛异常。
2. 只有**单元测试**挡不住这类问题：mock 里 `delete` 永远返回 1，谁也不会去看库。必须走一遍真实接口 + 查库，这也是 AGENTS.md §4 要求"至少一条失败路径"的原因。
3. 计划里写 `tagId`、实现时发现"没有字典就没有 id"，这种偏差要当场写进 dev-note 表格，否则下次看文档的人以为是漏做。
