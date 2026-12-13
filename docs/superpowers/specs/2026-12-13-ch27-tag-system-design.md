# ch27 视频标签体系（内容发现）设计

> 目标：把 ch25 的"描述级 `#标签`"补成一个**真正的视频标签体系**，让标签可查询、可保存、可展示、可按标签筛选视频。

## 1. 需求（用户明确）

- **表**：新增 `video_tags` 表（视频与标签多对多）。
- **迁移**：`schema.sql` + `VideoSchemaMigration` 同步加表与索引（无 Flyway，幂等）。
- **上传表单**：投稿时能选标签，上传完成把标签落库。
- **卡片展示**：视频卡片展示标签。
- **首页按标签筛选**：首页点击标签能按该标签筛出对应视频。
- 兼容既有：ch25 的"填入描述、追加 `#标签`"保留（作为描述级补充，不冲突）。

## 2. 设计决定（明确边界，避免实现歧义）

| 项 | 决定 | 理由 |
|---|---|---|
| 标签来源 | 固定标签池（`ai.suggest.tags` 配置，默认 12 个）+ 首页可增删的自定义标签 | 与 ch25 白名单复用，不引入新词库管理；自定义标签经标签接口后端落库，避免 localStorage 与视频数据脱节 |
| 落库结构 | `video_tags(video_id, name, sort_order)`，唯一约束 `(video_id, name)` | 多对多真关系，而不是往 videos 塞 JSON；查询和筛选都走 join，可讲"数据模型 → 查询链路" |
| 单个视频标签上限 | 10 个 | 防滥用；超出抛 `IllegalArgumentException`，不静默截断 |
| 标签命名 | 2~20 字，去首尾空格，重复名视为非法 | 与首页标签弹窗校验一致 |
| 标签排序 | `sort_order` 决定展示顺序，按创建顺序递增 | 简单稳定，不用"编辑排序"复杂逻辑 |
| 上传流程 | 标签在 merge 阶段（文件元数据齐全）写入 `video_tags` | 与分片上传合并时机一致，不依赖异步线程；最终由 `finalizeVideo` 落库 |
| 标签接口权限 | 全部登录（创建/编辑/删除标签；列表公开可看） | 与现有接口权限风格一致（标签是内容元数据，但避免未登录访问） |
| 失败行为 | 标签保存失败不影响视频上传（best-effort 在 merge 之外，不阻塞 merge） | 标签是增强项，上传主流程不能因此失败；与 ch26 审核提示的降级思路一致 |
| 首页筛选 | 后端 `/api/videos` 增加 `tagId` 参数，前端点标签即传该标签 id 拉列表 | 复用现有分页查询，筛选条件不污染排序参数 |
| 既有 Home 标签 UI | 保留增删改弹窗与 localStorage 恢复逻辑，但数据源改为后端标签接口，标签点击改为真实筛选 | 用户已存在 UI，避免重写；让"标签"从"本地排序快捷方式"变成"可筛选内容"。默认标签（最新/最多播放）保留，不冲突 |

## 3. 范围（明确不做）

- 不做标签审核/上下架（治理类不在这章）。
- 不做标签推荐算法（只用固定池 + 可选 AI 建议，不重写分类器）。
- 不做跨用户标签共享（标签属内容，按视频归属，不按账号）。
- 不改动 `VideoCard` 之外的页面（只加标签展示）。

## 4. 验收标准

- 后端：新增 `VideoTagService` 单测（去重/上限/重复名/已有标签跳过/列表/移除/按标签计数）+ 标签接口单测；`mvn test` 通过。
- 迁移：`VideoSchemaMigration` 启动日志走新表；`SHOW TABLES LIKE 'video_tags'` 存在；已有库（无该表）启动后自动建表。
- 上传：`UploadMergeRequest` 带 tags → merge 成功 → 库里 `video_tags` 有该视频的标签行。
- 前端：`npm run verify` 绿（前端 build 通过）；Home 点标签能筛出对应标签的视频；卡片显示标签。
- 接口：标签新增/编辑/删除（登录）、视频标签保存（登录）、视频标签列表（登录）实测成功 + 越权/超长/空名失败路径。
- 全量 `scripts/verify.ps1` EXIT=0。
- 造的数据清理：上传实测标签后删除测试标签，DB 回原状。

## 5. 关键文件（改动清单）

- 后端：`entity/VideoTag.java`（新建）、`mapper/VideoTagMapper.java`（新建）、`service/VideoTagService.java`（新建）、`dto/TagCreateRequest.java`（新建）、`dto/TagUpdateRequest.java`（新建）、`controller/TagController.java`（新建）、`controller/VideoTagController.java`（新建）、`VideoController.java`（加视频标签相关接口）、`UploadMergeRequest.java`（加 tags）、`VideoService.java`（finalizeVideo 收 tags）、`ChunkedUploadService.java`（merge 透传 tags）、`resources/schema.sql`、`config/VideoSchemaMigration.java`
- 前端：`api/video.js`（加标签接口）、`api/tag.js`（新建）、`components/VideoCard.vue`（展示标签）、`views/Home.vue`（真实筛选）、`frontend/vitest`（如新增前端测试）
- 测试：`backend/src/test/java/com/videosite/service/VideoTagServiceTest.java`（新建）

## 6. 设计约束（Global Constraints）

- 表结构变更必须同时写 `schema.sql` 与 `VideoSchemaMigration`（无 Flyway）。
- 所有接口需登录（标签相关），权限用 SecurityContext 取 userId。
- 单测不连真库、不调真模型；标签保存只测 service 逻辑（mock mapper）。
- 验收门禁 `scripts/verify.ps1` 必须 EXIT=0；报告贴真实汇总行。
- 实测造的标签数据必须清理并写进汇报。
