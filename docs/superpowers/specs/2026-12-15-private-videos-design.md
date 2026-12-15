# 私密视频（仅自己可见）设计稿

> 状态：builder check 已完成（3 个问题均已裁决，见 §5.1），待用户批准。
> 会话已定案的决定标 ✅；builder check 后由设计者裁决的标 ⚖️。

## 1. 背景与意图

用户上传的视频目前只有一种公开形态：过审 + 未下架 = 全站可见。本设计给每个视频增加「仅自己可见」属性：私密视频不出现在任何公开位置（搜索、推荐、标签、合集、收藏夹、他人视角的主页），但作者本人随时可以在自己的主页看到并播放。

为什么值得做（简历视角）：可见性状态机与访问控制是 UGC 平台的真实设计点；浏览器 `<video>` 不带 Authorization 头导致的票据播放机制（ch23）在这里从「审核预览」升级为「一等公民功能」，是面试里讲得出深度的故事。

## 2. 目标 / 非目标 / 反目标

**目标**
- 上传时可选「公开 / 私密」，默认公开。
- 私密视频：作者本人可在自己主页的私密区看到、可播放；全站所有公开路径不可见（含收藏夹分组列表与标签云）。
- 已过审的私密视频一键转公开，即时生效；未过审/已下架不能转公开。
- 转公开/转私密不需要重新审核（审核只管内容，不管可见性）。

**非目标（本期不做）**
- 链接可见（unlisted）、分享密码、静态加密。
- 用户版「创作中心」管理页——入口就在自己主页。
- 私密合集。

**反目标（出现即失败）**
- 私密视频出现在任何公开路径（搜索/ai-search/推荐/标签/标签云/合集/收藏夹分组/他人主页/计数）。
- 非主人能探测到私密视频存在（详情响应与「不存在」完全一致，见 §7.3 的接口契约说明）。
- 私密视频仍可被评论/弹幕/点赞/收藏（防猜测 id 互动）。
- 把「用户私密」和「管理员下架」两种语义搅在一起。

## 3. 约束

- 审核流不变（✅ 用户拍板，B 站模式）：上传一律 PENDING → 人工审核；审核只管「能不能公开」，不管「自己能不能看」。
- 浏览器 `<video>` 带不了 JWT → 私密播放走 PreviewTicketService 票据（现成）。
- `videos.is_hidden`/`hidden_by` 是管理员下架/封禁语义，**不得复用**，新加 `visibility` 字段并行。
- 表结构变更必须 schema.sql + VideoSchemaMigration 同步改（AGENTS.md §3）。
- ch24「过审自动向量化」保持不变：私密视频照建向量、查询时按可见性过滤（与 is_hidden 下架不删向量的先例一致，AdminService:558 注释）。
- 接口错误契约沿仓库现状：业务错误 = HTTP 200 + Result.code（GlobalExceptionHandler 现状），不新造 HTTP 状态码体系（⚖️ 见 §5.1 Q1）。

## 4. 现状事实基础（已核实，含 builder check 补充）

**核心状态与视角**
- `Video.java:42-45` is_hidden/hideReason/hiddenBy（ADMIN/BAN）；`:47` reviewStatus；`:55` reviewHint。
- `getVideoDetail(id, viewerId)` `VideoService.java:271-318`：已有作者本人视角——`:278-282` visible = isPublic(reviewStatus) && !isHidden，非 visible 且非作者返回 null；`:285-288` 仅 visible 时计播放量。detail-null 映射在 `VideoController.java:128-135` → `Result.error("视频不存在")`（HTTP 200 + code 500，与不存在视频响应一致）。
- `getVideosByUploaderId(uploaderId, viewerId)` `VideoService.java:629-650`：作者本人看全部状态（`:635-637`），非本人只看 APPROVED+未下架（`:639-641`）。

**公开读路径（都要加 visibility 过滤）**
- `VideoMapper.java:32` 自定义 SQL `WHERE is_deleted=0 AND is_hidden=0 AND review_status='APPROVED'`。
- `getVideoList` `VideoService.java:198/:207`；`searchVideos` `:409`；`aiSearch` `:440`（语义候选过滤 `:482` 已有 isPublic 判断）；`getRecommendations` `:518`（`:524/:533`，**注意 @Cacheable("recommendations")，转可见性时要像 deleteVideo `:672` 一样驱逐缓存**）；非本人主页 `:639`。
- **合集**（builder check 发现的既有缺口）：`CollectionService.getCollectionVideos` `:203-244` 现在只过滤 isHidden——PENDING/REJECTED 视频今天就会出现在公开合集里；本次的「完整公开谓词」顺带修复。
- **收藏夹分组**（builder check 发现的泄露路径）：`CollectService.getGroupVideos` `:179-209` 目前只过滤 is_deleted，`CollectController.java:94-97` 无归属校验，`SecurityConfig` 对 `GET /api/collects/group/**` permitAll——收藏夹分组列表是匿名可访问的公开页。
- **标签云**（builder check 证伪了设计稿的原假设）：`VideoTagService.listDistinct` `:82-94` 直接从 video_tags 聚合、不 join videos、无任何状态过滤（`GET /api/tags` permitAll）；`countVideosByTag` `:97-100` 同样未过滤。

**播放与票据**
- `getVideoStreamResource` `VideoService.java:359`（`:365` 校验 isPublic）；票据路 `getVideoStreamResourceForPreview` `:384`；`PreviewTicketService` TTL 5 分钟（`:25`）、`issueForOwner` `:44`、`issueForAdmin` `:58`、`resolve` `:69`（getIfPresent，**无滑动续期**）。
- 票据端点：`POST /api/videos/{id}/preview-ticket`（作者）`VideoController.java:173-180`；管理端 `AdminController.java:174-180`；流接口解票 `VideoController.java:152`。
- 前端门控：`VideoPlayer.vue` 仅在 `owner && reviewStatus!=='APPROVED'` 时请求预览票据（`:592-594`），**票据过期自动重取已存在**（`:936-950`）——私密播放扩展这个条件即可。

**互动守卫**
- `CommentService.java:49`、`DanmakuService.java:53` 已校验 `ReviewStatus.isPublic`（扩展即可）。
- `LikeService.toggleLike` `:41-69`、`CollectService.toggleCollect` `:60-100` **完全没有**视频可见性校验（builder 核实）——本次新增守卫，顺带补上既有缺口。

**上传与审核**
- 上传暂存：`VideoUpload.java:44` collectionId、`:47` tags；init 存 `ChunkedUploadService.java:73-141`、merge 覆盖 `:197-247`（tags 模式 `:234-236`，visibility 照此）。
- `finalizeVideo` `VideoService.java:115`，`:146` 置 PENDING。
- 审核通过通知有**两处**：`AdminService.approveVideo` `:480-481` 与批量 `approveVideos` `:509-510`，都要加私密文案分支。
- 重提 `resubmitVideo` `VideoService.java:330`；撤下 `deleteVideo` `:663`。

**其他**
- 错误提示自动 toast：`request.js:32-38` 拦截器对 Result.code!==200 的响应自动弹 res.message——新端点用 body-code 时前端零成本。
- 主页视频计数不是独立聚合：`UserProfile.vue:33` 直接用分页 total（作者本人数值含私密，与列表一致，无需另做）。

## 5. 方案

### 5.1 builder check 三个问题的裁决（⚖️ 设计者裁决，用户可否决）

**Q1 「404/400」是什么意思 → 沿用仓库的 body-code 契约。**
仓库没有 HTTP 状态码业务错误体系（业务错误一律 HTTP 200 + Result.code）。裁决：新端点用 `Result.error(原因)`（body-code），理由前端自动 toast（request.js:32-38）；详情对非作者维持现有 null → `Result.error("视频不存在")`，与「不存在」响应完全一致——反目标（不可探测）在语义上满足，不引入新异常体系。§7.3 原「（即 404）」的说法按代码现实修正。

**Q2 收藏夹分组列表泄露 → 统一过滤，对收藏者本人也隐藏。**
`getGroupVideos` 加完整公开谓词（isDeleted=0 && isHidden=0 && APPROVED && visibility=PUBLIC），**不分「自己的收藏夹」和「别人的收藏夹」**。理由：隐私语义正确——作者设私密后，收藏过的人不该还能从收藏夹看；单一代码路径；顺带修复 PENDING/REJECTED 今天就在收藏夹列表泄露的既有问题。代价：收藏者看不到已转私密的视频、无法从列表取消收藏（可接受，B 站同行为）。

**Q3 标签云 → 明确加 join+filter，listDistinct 与 countVideosByTag 都加。**
原设计「过滤后自然成立」的假设错误（聚合直查 video_tags）。修复：两个方法都 join videos 并按完整公开谓词过滤；首页标签计数因非公开视频减少是**期望行为**。

### 5.2 主体方案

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

同步改：`VideoSchemaMigration`（幂等加列，照 hidden_by 写法）、`schema.sql`、`Video.java`、`VideoUpload.java`、`VideoListResponse`、`VideoDetailResponse`（加 `visibility`）。

## 7. 后端改动

1. **上传链路**：init/merge 接受 `visibility`（校验枚举，非法值/缺省回退 PUBLIC），`finalizeVideo` 加参数，落库 videos 与 video_uploads。
2. **转可见性端点** `POST /api/videos/{id}/visibility`，body `{visibility}`，仅作者（非作者/不存在 → `Result.error("视频不存在")`，与详情同契约）：
   - PUBLIC→PRIVATE：允许；**删除该视频在 video_collections 的全部关联**（防从合集泄露）；驱逐 recommendations 缓存。
   - PRIVATE→PUBLIC：要求 `reviewStatus=APPROVED && isHidden=0`，否则 `Result.error("审核通过后才能公开")` / `"已下架视频不能公开"`；同样驱逐缓存。
3. **详情** `getVideoDetail`：`visible` 增加 `"PUBLIC".equals(visibility)`；作者视角与播放量逻辑不变；响应加 `visibility`。非作者访问 PRIVATE → null → 现有 `Result.error("视频不存在")`（与不存在不可区分）。
4. **公开流** `getVideoStreamResource`：visible 校验加 visibility=PUBLIC；票据路不变。
5. **公开读路径过滤**（§4 列出的每一处）加 `visibility='PUBLIC'`：VideoMapper:32 SQL、getVideoList 两个重载、searchVideos、aiSearch（语义候选 + 关键词回退）、getRecommendations、非本人主页分支。
6. **合集**：`getCollectionVideos`（`:203-244`）从「只滤 isHidden」升级为完整公开谓词（顺带修复待审/驳回视频出现在公开合集的既有问题）。
7. **收藏夹分组**：`getGroupVideos`（`:179-209`）加完整公开谓词，对所有人一致（§5.1 Q2）。
8. **互动守卫**：CommentService:49、DanmakuService:53 扩展为完整公开谓词；LikeService.toggleLike、CollectService.toggleCollect **新增**同样守卫（既有缺口，一并补上并在汇报注明）。
9. **标签云**：`VideoTagService.listDistinct` 与 `countVideosByTag` join videos 按完整公开谓词过滤（§5.1 Q3）。
10. **通知文案**：approveVideo 与批量 approveVideos **两处**（`:480-481`、`:509-510`）——私密视频通知「审核通过，视频当前仅自己可见」，公开维持现有文案。
11. **缓存**：转可见性驱逐 recommendations（照 deleteVideo `:672` 的写法）。

> 「完整公开谓词」= `isDeleted=0 && isHidden=0 && reviewStatus=APPROVED && visibility='PUBLIC'`（各读路径按现状补齐缺失项）。

## 8. 前端改动

- **Upload.vue**：公开/私密单选（共享表单区，与简介/标签/合集同级），默认公开；init 提交、merge 覆盖（照 tags 模式）。
- **UserProfile.vue**：本人视角已有全部状态列表——加「私密」徽标与筛选；私密卡片带「转公开」按钮（未过审时置灰并提示原因）。
- **VideoPlayer.vue**：私密徽标 + 「公开/私密」开关（仅作者）；票据请求条件从 `owner && reviewStatus!=='APPROVED'`（`:592-594`）扩展为「非完整公开且是作者」，过期自动重取（`:936-950`）已存在，直接受益。
- **VideoCard.vue**：statusTag（`:65-72`）加私密徽标。
- **AdminVideos.vue**：列表加「私密」徽标（管理员功能不变）。
- **api/video.js**：转可见性接口 + 上传参数。

## 9. 边界情况

| 状态 | 作者 | 其他人 |
|---|---|---|
| PRIVATE + PENDING | 可看（票据），横幅「审核中·仅自己可见」，不能转公开 | 与不存在一致 |
| PRIVATE + REJECTED | 可看，显示驳回原因，可重提（保持 PRIVATE），不能转公开 | 与不存在一致 |
| PRIVATE + APPROVED + is_hidden=1 | 横幅「已下架」，不能转公开 | 与不存在一致 |
| PRIVATE + APPROVED | 可看可转公开 | 与不存在一致 |
| PUBLIC（现状不变） | — | 正常 |

- 作者票据播放不计播放量（现有预览行为，保持）。
- 转私密自动移出合集 + 收藏夹列表不再显示（§5.1 Q2），不发通知。
- 首页标签计数因非公开视频减少是期望行为（§5.1 Q3）。

## 10. 测试与验收

- 后端单测：转可见性规则（成功/未过审拒/下架拒/非作者）、详情不可区分响应、公开流过滤、搜索/ai-search/推荐/主页/合集/收藏夹分组/标签云排除、上传暂存 visibility、互动守卫（点赞/收藏为新守卫）、通知文案两处、缓存驱逐。全量 `mvn -gs settings.xml test`。
- 前端 `npm run verify`。
- curl 实测：转公开成功 + 失败路径（未过审、下架、越权）、非作者详情与不存在响应一致、搜索/标签云/收藏夹不含私密。
- 浏览器 E2E：传私密视频 → 自己主页私密区可见可播 → 转公开 → 搜索/首页出现；另一账号全程不可见；收藏过该视频的账号收藏夹里也不再显示。
- `pwsh scripts/verify.ps1` 全量验收。

## 11. 留给 builder 决定的事项

- 各读路径补过滤的具体写法（wrapper vs SQL 改写）由 builder 按现状选择。
- 票据滑动续期的实现方式（resolve 时重写缓存条目 or 前端过期重取为主、后端续期为辅）由 builder 权衡，前提是长视频不中途断流。
- 「完整公开谓词」是否抽成公共方法/常量类，由 builder 按重复度决定。
