# 架构总览

> VideoSite：仿 B 站/YouTube 的视频分享网站。前后端分离单体应用，Vue 3 + Vite 5 前端，Spring Boot 3.5 后端，MySQL 8 存储，Docker Compose 部署。
> 本文是 agent 的"项目地图"：改功能前先读这一篇，再按 §8 的改动清单模板定位文件。

## 1. 技术栈

| 层 | 选型 |
|---|---|
| 前端 | Vue 3.5（`<script setup>`）· Vite 5 · Vue Router · Pinia · Axios · Element Plus · Vitest + jsdom |
| 后端 | Spring Boot 3.5.9 · Spring Security + jjwt 0.12.6 · Spring WebSocket · MyBatis-Plus 3.5.17 · Caffeine 3.1.8 · JCodec 0.2.5 |
| 数据库 | MySQL 8（`video_site` 库，14 张表） |
| 部署 | Docker Compose（backend + nginx）· Nginx 反代 · 服务器 `192.168.1.101:8080` |

## 2. 目录结构

```
backend/src/main/java/com/videosite/
├── controller/    14 个 REST Controller（见 docs/api.md）
├── service/       16 个服务类（Auth/Video/Upload/Comment/Danmaku/Like/Collect/Follow/Message/Notification/Collection/User/Admin/BanStatus/PreviewTicket 等）
├── mapper/        14 个 MyBatis-Plus Mapper（接口 + @Select 自定义 SQL）
├── entity/        14 个实体（与 14 张表一一对应）
├── dto/           33 个请求/响应 DTO
├── common/        JwtUtil · Result 统一返回 · GlobalExceptionHandler · ReviewStatus 审核状态常量
├── config/        SecurityConfig · JwtAuthenticationFilter · WebSocketConfig · WebConfig（静态资源）·
│                  MybatisPlusConfig（分页/乐观锁）· CacheConfig（Caffeine）· AsyncConfig · VideoSchemaMigration
└── handler/       WsHandler（统一 WS 处理器）· WsHandshakeInterceptor（握手校验 userId）

backend/src/main/resources/
├── application.yml / application-prod.yml   端口、数据源、上传路径
├── schema.sql                               全量建表 DDL（新库导入）
└── static/                                  线上包内的前端 dist（构建时拷入）

frontend/src/
├── views/         11 个用户端页面 + views/admin/ 5 个管理端页面
├── components/    AppLayout · AppHeader · AppSidebar · AdminLayout · VideoCard · DanmakuLayer · danmakuUtils
├── api/           request.js（axios 实例 + 拦截器）+ 8 个业务模块（video/upload/social/collection/danmaku/notification/search/admin）
├── stores/        user · admin · ws
├── composables/   useDanmakuSettings · useVideoVolume · useSearchHistory
└── utils/         highlight.js（关键词高亮切分）等

deploy/            docker-compose.yml · docker-deploy.sh · nginx.conf / nginx-docker.conf · 备份脚本
scripts/           verify.ps1（前后端一键验收）· new-chapter-worktree.sh
dev-notes/         按章节的开发记录（ch01–ch23），历史决策与踩坑的原始出处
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

## 4. 五条关键链路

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
- 公开列表/搜索/推荐只取 `review_status=APPROVED AND is_hidden=0 AND is_deleted=0`；详情接口对非作者按同样规则过滤。
- 审核动作记录 `reviewer_id`/`reviewed_at`/`review_reason`，并给作者发 `video_approved`/`video_rejected`/`video_hidden` 通知。
- **预览播放**：管理员/作者调 `POST /api/admin/videos/{id}/preview-ticket` 或 `POST /api/videos/{id}/preview-ticket` 拿一次性 ticket（Caffeine 5 分钟），`GET /api/videos/{id}/stream?ticket=...` 才放行未审核视频。

### 4.5 封禁处置（封禁用户 → 内容怎么处理）

`AdminService.banUser`：

1. `users.is_banned = 1`，`BanStatusService.evict(userId)` 让 30s 缓存立即失效；
2. `hideUserContent`：该用户全部视频 `is_hidden=1, hidden_by='BAN'`；评论/弹幕 `hidden_by_ban=1`（只隐藏，不删除）；
3. `WsHandler.disconnectUser` 立即断开长连接；
4. 被封禁用户后续请求被 JWT 过滤器 403，登录也被拒（`UserService` 检查封禁）。

`unbanUser` 只恢复 `hidden_by='BAN'` 的视频与 `hidden_by_ban=1` 的评论/弹幕；管理员手动下架（`hidden_by='ADMIN'`）的不会被解封恢复，`unhideVideo` 也会拒绝 `BAN` 来源（提示"作者仍在封禁中"）。

## 5. 启动与数据库迁移

- 无 Flyway。**DDL 变更必须同时改 `schema.sql`（新库）和 `VideoSchemaMigration.run()`（已有库，启动时幂等执行）**。
- `VideoSchemaMigration`（`config/VideoSchemaMigration.java:32`）当前 run() 里有 **12 个加列/回填步骤 + 10 个索引创建**：videos 的 is_deleted / is_hidden / hide_reason / hidden_by / review_status / review_reason / reviewer_id / reviewed_at、comments/danmaku 的 hidden_by_ban、users 的 is_banned、video_uploads 的 collection_id（其中 review_status 含存量回填 APPROVED 与默认值修改）；索引含 danmaku、video_uploads、notifications 以及 videos 的 4 个排序索引 + idx_videos_review。
- 顺序：加列（ADD COLUMN）→ 存量回填（如 review_status 回填 APPROVED）→ 改默认值 → 加索引；每步独立 try/catch，失败只 warn 不阻断启动。
- 新库首次部署时手工 `mysql < schema.sql`；已有库靠启动迁移，**不要**在部署脚本里重复导 schema（会覆盖数据）。

## 6. 前端结构

- 路由：`frontend/src/router/index.js`。用户端路由在 `AppLayout` 内（首页/搜索/视频/投稿/私信/通知/收藏/个人主页/合集/登录/注册），管理端 5 页在 `AdminLayout` 内，`meta.requiresAuth` / `meta.requiresAdmin` 由全局前置守卫处理跳转。
- 状态：`stores/user.js`（token/用户信息/登录登出）、`stores/admin.js`、`stores/ws.js`（连接、消息分发、未读数）。
- 请求：`api/request.js` 统一 baseURL `/api`、注入 token、401 清理登录态并跳登录、错误统一 `ElMessage.error`。
- 组件：`AppLayout`（顶栏+侧边栏+`<router-view>`）、`AdminLayout`、`VideoCard`、`DanmakuLayer`（弹幕渲染）。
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

数据卷：`${VIDEO_DATA_DIR:-/srv/wd/data}/videos|chunks|avatars|db-data`。环境变量：`MYSQL_HOST/MYSQL_PASSWORD/VIDEO_UPLOADPATH/AVATAR_UPLOADPATH/JWT_SECRET`（见 `.env.example`）。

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