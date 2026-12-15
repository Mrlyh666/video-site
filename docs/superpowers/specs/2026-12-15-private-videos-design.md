# 私密视频（仅自己可见）设计稿

> 状态：待 builder check → 待用户批准。会话已定案的决定标 ✅。

## 1. 背景与意图

用户上传的视频目前只有一种公开形态：过审 + 未下架 = 全站可见。本设计给每个视频增加「仅自己可见」属性：私密视频不出现在任何公开位置（搜索、推荐、标签、合集、他人视角的主页），但作者本人随时可以在自己的主页看到并播放。

为什么值得做（简历视角）：可见性状态机与访问控制是 UGC 平台的真实设计点；浏览器 `<video>` 不带 Authorization 头导致的票据播放机制（ch23）在这里从「审核预览」升级为「一等公民功能」，是面试里讲得出深度的故事。

## 2. 目标 / 非目标 / 反目标

**目标**
- 上传时可选「公开 / 私密」，默认公开。
- 私密视频：作者本人可在自己主页的私密区看到、可播放；全站所有公开路径不可见。
- 已过审的私密视频一键转公开，即时生效；未过审/已下架不能转公开。
- 转公开/转私密不需要重新审核（审核只管内容，不管可见性）。

**非目标（本期不做）**
- 链接可见（unlisted）、分享密码、静态加密。
- 用户版「创作中心」管理页——入口就在自己主页。
- 私密合集。

**反目标（出现即失败）**
- 私密视频出现在任何公开路径（搜索/ai-search/推荐/标签/合集/他人主页/计数）。
- 非主人能探测到私密视频存在（详情必须 404，不是 403）。
- 私密视频仍可被评论/弹幕/点赞（防猜测 id 互动）。
- 把「用户私密」和「管理员下架」两种语义搅在一起。

## 3. 约束

- 审核流不变（✅ 用户拍板，B 站模式）：上传一律 PENDING → 人工审核；审核只管「能不能公开」，不管「自己能不能看」。
- 浏览器 `<video>` 带不了 JWT → 私密播放走 PreviewTicketService 票据（现成）。
- `videos.is_hidden`/`hidden_by` 是管理员下架/封禁语义，**不得复用**，新加 `visibility` 字段并行。
- 表结构变更必须 schema.sql + VideoSchemaMigration 同步改（AGENTS.md §3）。
- ch24「过审自动向量化」保持不变：私密视频照建向量、查询时按可见性过滤（与 is_hidden 下架不删向量的先例一致，AdminService:558 注释）。

## 4. 现状事实基础（已核实）

- `Video.java:42-45` is_hidden/hideReason/hiddenBy（ADMIN/BAN）；`:47` reviewStatus；`:55` reviewHint。
- `VideoService.finalizeVideo(...)` `VideoService.java:115`，参数 title/description/uploaderId/collectionId/tags，`:146` 置 PENDING。
- `getVideoDetail(id, viewerId)` `VideoService.java:271-318`：**已有作者本人视角**——`:278-282` visible = isPublic(reviewStatus) && !isHidden，非 visible 且非作者返回 null；作者可看自己的待审/驳回/下架视频，且 `:285-288` 仅 visible 时计播放量。
- `getVideosByUploaderId(uploaderId, viewerId)` `VideoService.java:629-650`：作者本人看全部状态（`:635-637`），非本人只看 APPROVED+未下架（`:639-641`）。
- 公开路径（都要加 visibility 过滤）：`VideoMapper.java:32` 自定义 SQL `WHERE is_deleted=0 AND is_hidden=0 AND review_status='APPROVED'`；`getVideoList` `VideoService.java:198/:207`；`searchVideos` `:409`；`aiSearch` `:440`（语义候选过滤在 `:482` 已有 isPublic 判断）；`getRecommendations` `:518`（`:524/:533`）；非本人主页 `:639`。
- 播放：`getVideoStreamResource` `VideoService.java:359`（`:365` 校验 isPublic）；票据路 `getVideoStreamResourceForPreview` `:384`；`PreviewTicketService` TTL 5 分钟（`:25`）、`issueForOwner` `:44`、`issueForAdmin` `:58`、`resolve` `:69`（getIfPresent，**无滑动续期**）。
- 票据端点：`POST /api/videos/{id}/preview-ticket`（作者）`VideoController.java:173-180`；管理端 `AdminController.java:174-180`；流接口解票 `VideoController.java:152`。
- 互动守卫：`CommentService.java:49`、`DanmakuService.java:53` 已校验 `ReviewStatus.isPublic`（可扩展）；LikeService/CollectService 是否校验待 builder 核实。
- 上传暂存：`VideoUpload.java:44` collectionId、`:47` tags（visibility 照此模式暂存，支持断点续传恢复）。
- 审核通过：`AdminService.java:476-504`（通知 + afterCommit 向量化）；重提 `resubmitVideo` `VideoService.java:330`；撤下 `deleteVideo` `:663`。

## 5. 方案

**选定**：`videos` 新加 `visibility VARCHAR(16)`（PUBLIC/PRIVATE），所有公开读路径加过滤，播放复用票据。

**被拒**：
- 复用 `is_hidden` + `hidden_by=SELF`：省一列，但管理端下架列表会把私密视频误显示为「已下架」，解封/上架逻辑与用户隐私互相污染。
- 单独私密视频表：上传/审核/播放/搜索全链路复制一遍，不可维护。

## 6. 数据模型

```sql
-- videos
ALTER TABLE videos ADD COLUMN visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC'
  COMMENT '可见性：PUBLIC 公开 / PRIVATE 仅自己可见';
-- video_uploads（上传暂存，断点续传恢复用）
ALTER TABLE video_uploads ADD COLUMN visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC';
```

同步改：`VideoSchemaMigration`（幂等加列步骤，照 hidden_by 的写法）、`schema.sql`、`Video.java`、`VideoUpload.java`、`VideoListResponse`、`VideoDetailResponse`（加 `visibility` 字段）。

## 7. 后端改动

1. **上传链路**：init/merge 接受 `visibility`（校验枚举，非法值/缺省回退 PUBLIC），`finalizeVideo` 加参数，落库到 videos 与 video_uploads。
2. **转可见性端点** `POST /api/videos/{id}/visibility`，body `{visibility}`，仅作者：
   - PUBLIC→PRIVATE：允许；同时**删除该视频在 video_collections 的全部关联**（防从合集泄露）。
   - PRIVATE→PUBLIC：要求 `reviewStatus=APPROVED && isHidden=0`，否则 400 并说明原因（「审核通过后才能公开」/「已下架视频不能公开」）。
   - 非作者 → 404；视频不存在 → 404。
3. **详情** `getVideoDetail`：`visible` 增加 `"PUBLIC".equals(visibility)`；作者视角与播放量逻辑不变；响应加 `visibility`。非作者访问 PRIVATE → null（控制器对 null 的现有映射即 404，builder 核实）。
4. **公开流** `getVideoStreamResource`：`visible` 校验加 visibility=PUBLIC；票据路不变。
5. **公开读路径过滤**（§4 列出的每一处）加 `visibility='PUBLIC'`；aiSearch 的语义候选加载（`:482` 一带）与关键词回退都要过滤。
6. **合集**：合集详情/列表只含 PUBLIC 视频；转私密时删关联（见 7.2）。
7. **互动守卫**：CommentService:49、DanmakuService:53 的校验扩展为「公开可见」（isPublic && PUBLIC）；LikeService/CollectService 补同样的守卫（若现状没有 reviewStatus 校验，属既有缺口，一并补上并在汇报里注明）。
8. **通知文案**：审核通过时，私密视频通知「审核通过，视频当前仅自己可见」，公开视频维持现有文案。

## 8. 前端改动

- **Upload.vue**：公开/私密单选，默认公开；随上传参数提交。
- **UserProfile.vue**：本人视角已有全部状态列表——加「私密」徽标与筛选；私密卡片带「转公开」按钮（未过审时置灰并提示原因）。
- **VideoPlayer.vue**：私密徽标 + 「公开/私密」开关（仅作者可见）；PRIVATE+APPROVED 作者播放走 `POST /api/videos/{id}/preview-ticket` 票据（端点已有）；PENDING/REJECTED 维持现有提示横幅行为（builder 核实现状）。
- **VideoCard.vue**：私密徽标。
- **AdminVideos.vue**：列表加「私密」徽标（管理员功能不变）。
- **api/video.js**：转可见性接口 + 上传参数。

## 9. 边界情况

| 状态 | 作者 | 其他人 |
|---|---|---|
| PRIVATE + PENDING | 可看（票据），横幅「审核中·仅自己可见」，不能转公开 | 404 |
| PRIVATE + REJECTED | 可看，显示驳回原因，可重提（保持 PRIVATE），不能转公开 | 404 |
| PRIVATE + APPROVED + is_hidden=1 | 横幅「已下架」，不能转公开 | 404 |
| PRIVATE + APPROVED | 可看可转公开 | 404 |
| PUBLIC（现状不变） | — | 正常 |

- 作者票据播放不计播放量（现有预览行为，保持）。
- 转私密自动移出合集，属作者主动行为，不发通知。
- PRIVATE 视频的标签不进标签云（标签云从公开列表聚合，过滤后自然成立，builder 核实聚合来源）。

## 10. 测试与验收

- 后端单测：转可见性规则（成功/未过审 400/下架 400/非作者 404）、详情 404、公开流过滤、搜索/ai-search/推荐/主页/合集排除、上传暂存 visibility、互动守卫、通知文案。全量 `mvn -gs settings.xml test`。
- 前端 `npm run verify`。
- curl 实测：转公开成功 + 失败路径（未过审、下架、越权）、非作者详情 404、搜索不含私密。
- 浏览器 E2E：传私密视频 → 自己主页私密区可见可播 → 转公开 → 搜索/首页出现；另一账号全程不可见。
- `pwsh scripts/verify.ps1` 全量验收。

## 11. 留给 builder 核实/决定

- LikeService/CollectService 现状是否校验视频可见性（§7.7）。
- CollectionService 合集列表/详情的过滤锚点。
- VideoController 对 getVideoDetail 返回 null 时的状态码映射。
- VideoPlayer.vue 当前对非公开视频的播放门控方式（横幅 or 票据预览）。
- 主页视频计数、标签云聚合的代码位置。
