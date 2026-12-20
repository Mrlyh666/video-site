# 架构总览

> VideoSite：仿 B 站/YouTube 的视频分享网站。前后端分离单体应用，Vue 3 + Vite 5 前端，Spring Boot 3.5 后端，MySQL 8 存储，Docker Compose 部署。
> 本文是 agent 的"项目地图"：改功能前先读这一篇，再按 §8 的改动清单模板定位文件。

## 1. 技术栈

| 层 | 选型 |
|---|---|
| 前端 | Vue 3.5（`<script setup>`）· Vite 5 · Vue Router · Pinia · Axios · Element Plus · Vitest + jsdom |
| 后端 | Spring Boot 3.5.9 · Spring Security + jjwt 0.12.6 · Spring WebSocket · MyBatis-Plus 3.5.17 · Caffeine 3.1.8 · JCodec 0.2.5 |
| 数据库 | MySQL 8（`video_site` 库，18 张表） |
| 部署 | Docker Compose（backend + nginx）· Nginx 反代 · 服务器 `192.168.1.101:8080` |

## 2. 目录结构

```
backend/src/main/java/com/videosite/
├── controller/    17 个 REST Controller（含 ch28 AiSettingsController；见 docs/api.md）
├── service/       18 个领域服务类（Video/ChunkedUpload/VideoMetadata/Admin/AuditRule/User/
│                  Comment/Danmaku/Like/Collect/Collection/Follow/Message/Notification/BanStatus/PreviewTicket/UploadCleanup/VideoTag）
│   └── ai/        AI 组件与异常类（ChatClient · EmbeddingClient · AiTransport/JdkHttpTransport · RerankClient ·
│                  HybridRanker · VideoEmbeddingService · AiSuggestService · AiAuditService · AiUnavailableException ·
│                  AiSettingsService · SecretCipher）
├── mapper/        18 个 MyBatis-Plus Mapper（接口 + @Select 自定义 SQL）
├── entity/        18 个实体（与 18 张表一一对应）
├── dto/           41 个请求/响应 DTO
├── common/        JwtUtil · Result 统一返回 · GlobalExceptionHandler · ReviewStatus 审核状态常量
├── config/        SecurityConfig · JwtAuthenticationFilter · WebSocketConfig · WebConfig（静态资源）·
│                  MybatisPlusConfig（分页/乐观锁）· CacheConfig（Caffeine）· AsyncConfig · VideoSchemaMigration
└── handler/       WsHandler（统一 WS 处理器）· WsHandshakeInterceptor（握手校验 userId）

backend/src/main/resources/
├── application.yml / application-prod.yml   端口、数据源、上传路径
├── schema.sql                               全量建表 DDL（新库导入）
└── static/                                  线上包内的前端 dist（构建时拷入）

frontend/src/
├── views/         11 个用户端页面（含 ch29 的 Settings 设置页）+ views/admin/ 7 个管理端页面（dashboard/users/videos/comments/audit-rules/ai-settings/login）
├── components/    AppLayout · AppHeader · AppSidebar · AdminLayout · VideoCard · DanmakuLayer · AppBackground（ch29 背景层）· danmakuUtils
├── api/           request.js（axios 实例 + 拦截器）+ 9 个业务模块（video/upload/social/collection/danmaku/notification/search/tag/admin；ch28 的 AI 设置接口在 admin.js）
├── stores/        user · admin · ws
├── composables/   useAppearance（ch29 外观单例）· useDanmakuSettings · useVideoVolume · useSearchHistory
└── utils/         appearanceAttrs.js / appearanceBg.js（ch29 外观模型与背景图存储）· highlight.js（关键词高亮切分）· reviewHint.js（AI 审核提示解析与文案）· visibility.js（ch29 私密视频徽标）

deploy/            docker-compose.yml · docker-deploy.sh · nginx.conf / nginx-docker.conf · 备份脚本
scripts/           verify.ps1（前后端一键验收）· new-chapter-worktree.sh
dev-notes/         按章节的开发记录（ch01–ch29），历史决策与踩坑的原始出处
```

## 3. 分层与依赖方向

```
Controller (HTTP/JSON) ──→ Service (业务 + 事务) ──→ Mapper (MyBatis-Plus) ──→ MySQL
        │                        │
        │                        └──→ WsHandler（推送）/ NotificationService（存库+推送）
        └── common.Result 统一返回；异常 → GlobalExceptionHandler
```

约束：

- Controller **不写业务**，只做参数校验、取当前用户（`Authentication.getPrincipal()` 是 `Long userId`）、调用 Service、包 `Result`。
- Service 之间可互相调用，但**不要形成环**（`CommentService` → `NotificationService` → `WsHandler` 是单向的）。
- 跨模块读数据优先走各自的 Service 方法（如 `VideoService.getVideoDetail`），不要直接注入别人的 Mapper。

## 4. 关键链路

### 4.1 认证（JWT）

- 用户登录 `POST /api/auth/login` → `AuthController` → `UserService.login` → BCrypt 校验 → `JwtUtil.generateToken(userId, "USER")`；前端把 token 存 `localStorage.token`（管理端存 `admin_token`）。
- 每次请求 `frontend/src/api/request.js` 注入 `Authorization: Bearer <token>`。
- `JwtAuthenticationFilter`（`backend/.../config/JwtAuthenticationFilter.java:40-58`）：解析 token → principal 是 `Long userId`，角色 `ADMIN` 追加 `ROLE_ADMIN`；**非管理员每次请求查 `BanStatusService.isBanned`，被封禁直接 403 `账号已被封禁`**。
- 授权规则集中在 `SecurityConfig.java:38-56`：`/api/admin/**` 需 `ROLE_ADMIN`（`/api/admin/login` 除外）；一组 GET 接口 permitAll（见 docs/api.md 的"匿名"列）；其余 `anyRequest().authenticated()`；未登录 401、无权限 403（JSON 格式）。
- 管理端是独立账号体系（`admins` 表 + `admin_token`），与用户 token 互不通用。

### 4.2 分片上传（`ChunkedUploadService.java`）

五步，状态持久化在 `video_uploads` 表（重启不丢，参考项目是内存 HashMap）：

1. `init(UploadInitRequest, userId)`（:72）：生成本次 `uploadId`；先查 `fileMD5 + userId` 是否已有 `status=MERGED` 记录 → 秒传直接返回已有 videoId。
2. `uploadChunk(uploadId, chunkIndex, chunk, userId)`（:170）：按有序序号落盘到 `uploads/chunks/{uploadId}/`。
3. `verify(uploadId, userId)`（:148）：扫描已上传分片，返回缺失列表。
4. `merge(UploadMergeRequest, userId)`（:195）：**按 chunkIndex 有序合并**（:242 `mergeChunksInOrder`），生成缩略图/时长（JCodec 异步），插入 `videos`（`review_status=PENDING`），回写 `status=MERGED + video_id`。
5. 秒传：后续同 MD5 的 init 直接命中。

限制：单文件 10GB、分片 1–50MB、扩展名白名单（`validateExtension`）。

### 4.3 WebSocket（`/ws`）

- `WebSocketConfig.java:28-30` 注册 `WsHandler` 到 `/ws`，允许任意 Origin，挂 `WsHandshakeInterceptor`。
- 前端连接 `/ws?userId=2`（userId 已在登录态里），握手拦截器校验用户存在/未封禁（失败拒绝握手）。
- `WsHandler`（`handler/WsHandler.java:52-58`）三张并发 Map：`userSessions`（userId→全部会话，支持多标签页/多设备）、`videoRooms`（videoId→在线用户）、`sessionToUserId`。
- 消息信封 `{type, data}`，type：`danmaku`（弹幕房间广播）、`chat`（实时私信）、`notification`（通知推送）。前端 `stores/ws.js` 统一分发。
- 封禁/删除用户时 `WsHandler.disconnectUser(userId)` 主动断连。

### 4.4 视频审核状态机

| 状态 | 入口 | 谁可见 | 播放 |
|---|---|---|---|
| `PENDING` 待审核 | 上传完成即进入 | 作者本人 + 管理员 | 作者凭 preview-ticket；普通用户 404 |
| `APPROVED` 已通过 | 管理员通过 / 历史回填 | 所有人 | 正常，计播放量 |
| `REJECTED` 已驳回 | 管理员驳回（必须填原因） | 作者（看到原因）+ 管理员 | 作者凭 preview-ticket；普通用户 404 |
| `is_hidden=1` 已下架 | 管理员下架 / 作者被封禁 | 作者 + 管理员 | 作者凭 ticket；普通用户 404 |

- 上传 → `PENDING`（`VideoService.finalizeVideo`）；通过 `PUT /api/admin/videos/{id}/approve`；驳回 `PUT /api/admin/videos/{id}/reject`（body 带 `reason`）；作者 `POST /api/videos/{id}/resubmit` → 回到 `PENDING`。
- 公开列表/搜索/推荐只取 `review_status=APPROVED AND is_hidden=0 AND is_deleted=0`；详情接口对非作者按同样规则过滤。ch29 起完整公开谓词再叠加 `visibility='PUBLIC'`（私密视频只对作者可见，与审核/下架同一路径拦截，见 §4.8）。
- 审核动作记录 `reviewer_id`/`reviewed_at`/`review_reason`，并给作者发 `video_approved`/`video_rejected`/`video_hidden` 通知。
- **预览播放**：管理员/作者调 `POST /api/admin/videos/{id}/preview-ticket` 或 `POST /api/videos/{id}/preview-ticket` 拿一次性 ticket（Caffeine 5 分钟），`GET /api/videos/{id}/stream?ticket=...` 才放行未审核视频。
- **AI 审核提示（ch26，旁挂）**：视频进入 `PENDING` 时会异步写一列 `videos.review_hint`（JSON 文本），管理端展示"风险等级/理由/疑似命中规则/建议动作"。它**不参与状态流转**，也不出现在公开接口里；链路见 §4.6。

### 4.5 封禁处置（封禁用户 → 内容怎么处理）

`AdminService.banUser`：

1. `users.is_banned = 1`，`BanStatusService.evict(userId)` 让 30s 缓存立即失效；
2. `hideUserContent`：该用户全部视频 `is_hidden=1, hidden_by='BAN'`；评论/弹幕 `hidden_by_ban=1`（只隐藏，不删除）；
3. `WsHandler.disconnectUser` 立即断开长连接；
4. 被封禁用户后续请求被 JWT 过滤器 403，登录也被拒（`UserService` 检查封禁）。

`unbanUser` 只恢复 `hidden_by='BAN'` 的视频与 `hidden_by_ban=1` 的评论/弹幕；管理员手动下架（`hidden_by='ADMIN'`）的不会被解封恢复，`unhideVideo` 也会拒绝 `BAN` 来源（提示"作者仍在封禁中"）。

### 4.6 AI 审核辅助（`service/ai/AiAuditService.java`，ch26）

**只提示、不自动判**：AI 结果写进 `videos.review_hint`（旁挂列），审核状态机一行不动。三个入口：

1. **自动**：`VideoService.finalizeVideo`（上传完成）与 `resubmitVideo`（作者重新提交）把视频置 `PENDING` 后，**最后一步**（缩略图/时长回填、合集校验之后）调 `aiAuditService.schedule(videoId)`；有事务则 `afterCommit` 再排。线程池是独立的 `aiAuditExecutor`（core 2 / max 4 / queue 100 / CallerRunsPolicy），不与缩略图/时长回填的元数据任务池抢线程。
2. **手动**：`POST /api/admin/videos/{id}/ai-audit`（管理员）在请求线程里同步跑完一次、落库并返回最新 hint；前端对该请求单独放宽到 60s 超时。
3. **规则库**：`/api/admin/audit-rules` 增删改查 + 启用开关，**启用上限 30 条**；每次变更清规则向量缓存。

一次分析的顺序：读启用规则（`ORDER BY id LIMIT 30`）→ 算 `rulesVersion = 启用数:最大id:最大updatedAt` → **内容 hash + 版本双去重**（都相同直接复用已存提示，不调模型）→ 同视频 in-flight 去重（`ConcurrentHashMap`，撞车返回已存值或 `in-flight` 降级）→ 标题+简介走 `EmbeddingClient`（bge-m3）与规则向量算余弦（阈值 `0.30`，取 top3）→ `ChatClient` 强 JSON 三值判定 → 白名单化解析（`riskLevel` 三值、`suggestion` 二值、`reasons` ≤3 条每条 ≤60 字、`ruleRefs` 只接受本轮实际命中的 id）→ 只写 `review_hint` 一列（`LambdaUpdateWrapper.set(...)`）。

降级：模型未配置/超时/返回不可解析，一律写 `degraded=true` + `degradedReason`（`ai-unavailable`／`bad-json`／`unexpected`／`in-flight`），`riskLevel=null`、建议固定「人工重点看」，**上传与审核流程零影响**。模型超时由 `ai.connect-timeout-seconds=5` / `ai.read-timeout-seconds=30` 控制。

### 4.7 AI 设置管理（`service/ai/AiSettingsService.java`，ch28）

**管理页是事实上的配置源**：`app_config` 表（18 个键）存 AI 三路能力（chat/embed/rerank）+ 全局参数，api-key 用 AES-GCM 加密（`SecretCipher`；密钥来自环境变量 `AI_CONFIG_ENC_KEY`，本地未设时自动生成到 `data/ai-config.key`）。生效语义 **DB 行存在即生效（含空串），无行才回落 env/yml 默认**；启动时 `AiSettingsInitializer` 只补种缺失键、绝不改写已有行——所以「清除 api-key」写下的粘滞空串在重启后依然生效。

链路：管理页 PUT `/api/admin/ai-settings/{group}` → `AiSettingsService.updateGroup`（校验全部通过才写库）→ 读缓存 `invalidateAll()` + 客户端版本号 +1 → `ChatClient/EmbeddingClient/RerankClient/JdkHttpTransport` 按版本号**惰性重建**（双重检查 + volatile，客户端类零改动）→ 下一次 AI 请求（ai-search/ai-suggest/ai-audit/向量化）即用新配置，**无需重启**。读取带 60s Caffeine 缓存；`available = enabled && baseUrl 非空 && apiKey 非空`；api-key 对外只回掩码（≥8 位 `前3****后4`，否则 `****`）。

测试连接（`POST /api/admin/ai-settings/test`）用表单值构建**临时**客户端发一次最小请求（固定 10s 超时、chat maxTokens=8），不落库、不打印 key。§4.6 的 `ai.connect-timeout-seconds` / `ai.read-timeout-seconds` 现由全局分组在线管理，env/yml 值只作补种默认。

### 4.8 私密视频（ch29）

**可见性是与审核状态正交的第二根轴**：`videos.visibility`（`PUBLIC`/`PRIVATE`，DB 默认 PUBLIC）。上传 init/merge 可带 `visibility`（非法/缺省回落 PUBLIC，存 `video_uploads.visibility` 于 merge 时写入）。

- **完整公开谓词** = `is_deleted=0 AND is_hidden=0 AND review_status 公开 AND visibility='PUBLIC'`。详情（`VideoService.getVideoDetail`）、作者主页他人视角、公开列表、搜索、推荐、标签云、合集、点赞/收藏校验、裸流入口全部叠加该谓词——PRIVATE 只对作者本人可见，且点赞/收藏对作者本人也拒绝。
- **切换**：`POST /api/videos/{id}/visibility`（`VideoService.flipVisibility`，仅作者）。非作者与不存在的视频同回「视频不存在」（防探测，与详情同契约）；参数非法回「visibility 非法」。**PUBLIC → PRIVATE** 删除 `video_collections` 全部关联（防从合集页泄露）后落库；**PRIVATE → PUBLIC** 要求 `review_status=APPROVED` 且未下架（否则「审核通过后才能公开」/「已下架视频不能公开」），不动合集关联。两个方向都清 `recommendations` 缓存（变隐蔽立刻从推荐消失，转公开立刻回推荐池）。
- **通知文案**：审核通过时按可见性区分（`AdminService.approveNotificationContent`）——公开视频「审核通过，已公开」，私密视频「已设为私密，可在我的主页管理」。
- **前端**：`Upload.vue` 可见性单选（默认公开）；`UserProfile.vue` 私密徽标 + 转公开/设私密（仅自己主页可见）；`VideoPlayer.vue` 私密徽标 + 切换按钮（作者预览票据条件扩为 owner && (未过审 || PRIVATE)）；`VideoCard.vue`/`AdminVideos.vue` 私密徽标。徽标/置灰逻辑集中在 `utils/visibility.js`（`cardStatusTags` / `flipToPublicDisabledReason` / `uploadSuccessMessage`）。

### 4.9 主题与外观（ch29）

**纯前端、零后端**：偏好存 localStorage `appearance-settings`，背景图存 IndexedDB `appearance-bg`（无表结构变更）。链路：

```
index.html 预置脚本（head 内联 IIFE，早于 Vue 挂载，防首屏白闪；与 computeHtmlAttrs 必须逐条一致）
  → main.js initAppearance()（读档 + 挂 prefers-color-scheme / prefers-reduced-motion 监听）
  → useAppearance.apply() 写 <html> 的 data-theme / dark / data-accent / data-motion / data-density
  → theme.css 变量（:root 只增不改；html[data-theme="dark"]；5 个 accent 块；html[data-motion="reduce"]）
  → 组件引用 var(--yt-*)
```

- `utils/appearanceAttrs.js` 是外观模型与校验（纯函数）；`composables/useAppearance.js` 是模块级单例——`update(path, value)` 非法值不写入、不持久化、不生效并返回 false。
- **播放偏好不在外观模型里**：弹幕/音量仍归 `useDanmakuSettings` / `useVideoVolume` 的 `danmaku-settings` / `video-volume` 两个 key，设置页「播放」分组直接调它们，不做副本（否则播放器里改了、设置页显示旧值）。
- 深色区域（页头/后台/播放器控制条）用 `:root` 里**不参与切换**的 `--yt-dark-*` 变量；Element 深色覆盖靠 `html[data-accent="x"], html.dark[data-accent="x"]` 两段选择器压过 `html.dark`（0,1,1）的特异度。
- 两道闸门：`themeGuard`（全部 .vue 禁裸 hex，`CONVERTED_FILES` 必须等于 `collectVueFiles()`）+ `themeContract`（theme.css 变量登记/一致性校验）；减少动效对弹幕豁免用 `:not(.danmaku-layer):not(.danmaku-layer *)` 排除（弹幕时长是内联样式，无法从样式表恢复）。
- 背景层 `components/AppBackground.vue` 挂在 `App.vue`（非 AppLayout，登录/注册也有背景），`/admin/*` 不渲染；IndexedDB 不可用时降级不渲染。
- 设置页 `/settings`（`meta.requiresAuth:false`，改坏外观可自救）；侧边栏形态优先级：`<768` 完整栏 > `768–1023` 迷你栏 > 会话级 `sidebarOverride ?? layout.sidebar`（auto 时首页迷你），约束优先于偏好。
- 决策与踩坑详见 `dev-notes/ch29-appearance-settings.md`。

## 5. 启动与数据库迁移

- 无 Flyway。**DDL 变更必须同时改 `schema.sql`（新库）和 `VideoSchemaMigration.run()`（已有库，启动时幂等执行）**。
- `VideoSchemaMigration`（`config/VideoSchemaMigration.java:32`）当前 run() 里有 **12 个加列/回填步骤 + 10 个索引创建**：videos 的 is_deleted / is_hidden / hide_reason / hidden_by / review_status / review_reason / reviewer_id / reviewed_at、comments/danmaku 的 hidden_by_ban、users 的 is_banned、video_uploads 的 collection_id（其中 review_status 含存量回填 APPROVED 与默认值修改）；索引含 danmaku、video_uploads、notifications 以及 videos 的 4 个排序索引 + idx_videos_review。ch29 追加 videos / video_uploads 的 `visibility` 列（`addVisibilityColumnIfNotExists`，存量回填 PUBLIC，见 `backfillVisibility`）。
- ch24 起还有「建表」步骤：`video_embeddings`（AI 向量检索）、`audit_rules`（ch26 审核规则库，建表后灌 12 条种子规则，幂等）、`app_config`（ch28 AI 设置键值表）；ch26 另给 videos 加了旁挂列 `review_hint`。加列/建表都抽成了通用 `addColumnIfNotExists(table,column,ddl)` / `createTableIfNotExists(table,ddl)`——先查 `information_schema` 再决定是否执行 DDL。ch28 的启动补种不在迁移里，由独立的 `AiSettingsInitializer` 做（只插 `app_config` 缺失键，幂等）。
- 顺序：加列（ADD COLUMN）→ 存量回填（如 review_status 回填 APPROVED）→ 改默认值 → 加索引；每步独立 try/catch，失败只 warn 不阻断启动。
- 新库首次部署时手工 `mysql < schema.sql`；已有库靠启动迁移，**不要**在部署脚本里重复导 schema（会覆盖数据）。

## 6. 前端结构

- 路由：`frontend/src/router/index.js`。用户端路由在 `AppLayout` 内（首页/搜索/视频/投稿/私信/通知/收藏/个人主页/合集/登录/注册），管理端 7 页在 `AdminLayout` 内（`/admin/dashboard|users|videos|comments|audit-rules|ai-settings` + 登录页），`meta.requiresAuth` / `meta.requiresAdmin` 由全局前置守卫处理跳转。
- 状态：`stores/user.js`（token/用户信息/登录登出）、`stores/admin.js`、`stores/ws.js`（连接、消息分发、未读数）。
- 请求：`api/request.js` 统一 baseURL `/api`、注入 token、401 清理登录态并跳登录、错误统一 `ElMessage.error`（带 `silent: true` 的请求不弹，如 AI 重跑）。
- 组件：`AppLayout`（顶栏+侧边栏+`<router-view>`）、`AdminLayout`、`VideoCard`、`DanmakuLayer`（弹幕渲染）。
- 工具：`utils/reviewHint.js`（ch26，把 `review_hint` JSON 翻成 tag/文案，含「分析中／不可用」推断）；`utils/visibility.js`（ch29，卡片状态徽标 `cardStatusTags`、转公开置灰原因 `flipToPublicDisabledReason`、上传成功提示 `uploadSuccessMessage`）；`utils/appearanceAttrs.js`（ch29，外观模型/校验纯函数）+ `utils/appearanceBg.js`（ch29，背景图 IndexedDB 存取与压缩）。
- 外观与主题（ch29）：`composables/useAppearance.js`（模块级单例，读写 localStorage `appearance-settings`）、`components/AppBackground.vue`（背景层，挂 `App.vue`，`/admin/*` 不渲染）、`views/Settings.vue`（设置页）。链路与取舍见 §4.9 与 `dev-notes/ch29-appearance-settings.md`。
- 视频播放器 `views/VideoPlayer.vue` 是最大单文件（弹幕层、播放控制、音量/弹幕设置、作者预览态）。

## 7. 部署形态

```
浏览器 ──:8080──→ nginx
                   ├─ /            → /usr/share/nginx/html（前端 dist）
                   ├─ /api/        → backend:8080
                   ├─ /ws          → backend:8080（WebSocket Upgrade，注意必须是 /ws 而非 /ws/）
                   ├─ /videos/ /thumbnails/ /avatars/ → backend:8080（静态资源）
                   └─ /admin/      → 前端 dist（hash 路由不依赖）
backend 容器 ──→ MySQL 8.4（容器或 192.168.1.101:3306）
```

数据卷：`${VIDEO_DATA_DIR:-/srv/wd/data}/videos|chunks|avatars|db-data`。环境变量：`MYSQL_HOST/MYSQL_PASSWORD/JWT_SECRET/VIDEO_UPLOADPATH/AVATAR_UPLOADPATH/AI_CONFIG_ENC_KEY`（其余 `AI_*` 见 `.env.example` 与 docs/deployment.md 的环境变量表）。

## 8. 改动清单模板（agent 照着填，防漏改）

> 示例需求：**给视频加 `category_id`，首页按分类筛选**。

| 层 | 文件 | 改什么 |
|---|---|---|
| DDL | `backend/src/main/resources/schema.sql` | `videos` 加 `category_id BIGINT`、索引 `idx_videos_category` |
| 迁移 | `config/VideoSchemaMigration.java` | 加 `addCategoryColumnIfNotExists()` + `createIndexIfNotExists("idx_videos_category","videos","category_id")` |
| 实体 | `entity/Video.java` | 加字段 + `@TableField("category_id")` |
| DTO | `dto/VideoListResponse`、`VideoDetailResponse`、`UploadInitRequest` 等 | 透出/接收 categoryId |
| Service | `VideoService`（`getVideoList`/`buildSearchWrapper`/`finalizeVideo`） | 查询条件 + 落库 |
| Controller | `VideoController`（`GET /api/videos?categoryId=`）、`UploadController` | 参数透传（注意 MyBatis-Plus 分页参数名是 pageNum/pageSize） |
| 前端 | `views/Home.vue`（分类条）、`api/video.js`、`views/Upload.vue`（选分类） | 展示与提交 |
| 测试 | `VideoServiceTest`、`VideoControllerTest`、前端 vitest | 新条件的分支 |
| 验收 | `pwsh scripts/verify.ps1` + 迁移日志确认 + `SHOW COLUMNS` 确认 | 全绿 |

## 9. 阅读顺序建议

1. 本文 + `docs/data-model.md`（先有数据面）
2. `docs/api.md`（接口面）
3. 目标模块的 Service（业务真身）+ 对应测试类（行为契约）
4. `dev-notes/ch<NN>.md`（该功能当初的决策与踩坑）
5. `docs/pitfalls.md`（动手前扫一眼）
