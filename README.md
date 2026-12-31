# VideoSite — B站/YouTube 风格视频分享网站

基于 Vue 3 + Spring Boot + MyBatis-Plus + MySQL 的视频分享平台，支持视频上传、弹幕、评论、收藏、关注、私信、通知、搜索、合集、标签、私密视频、管理后台，以及 AI 语义搜索 / 上传建议 / 审核辅助 / 在线配置等能力。仿 B站/YouTube 交互体验，支持 Docker 一键部署。

## ✨ 功能特性

### 用户端
- **视频上传** — 分片上传 + 断点续传 + 秒传，自动生成缩略图、记录视频时长；上传失败自愈与崩溃恢复（合并后 MD5 不匹配自动清空分片重传，重复 merge 幂等），可选可见性
- **视频播放** — HTML5 播放器（Range 流式），弹幕系统（实时 WebSocket 广播），播放进度记录；未审核/已下架/私密视频凭一次性预览 ticket 预览
- **AI 智能搜索** — "综合"排序走向量检索 + 关键词 RRF 融合（可选重排），AI 未配置/超时/限流时自动退回关键词搜索（`ch24`）
- **AI 上传建议** — 投稿时按标题/简介给出建议标签（白名单）与建议简介，30 分钟缓存，不落库，AI 不可用时静默降级不影响上传（`ch25`）
- **标签体系** — 视频最多 10 个标签，卡片展示，首页按标签筛选，作者可覆盖式编辑（`ch27`）
- **私密视频** — `PUBLIC` / `PRIVATE` 可见性，与审核状态正交；私密视频不参与任何公开路径，非作者与"视频不存在"同响应；作者可在审核通过后一键转公开（`ch29`）
- **评论系统** — 视频评论、楼中楼回复、点赞
- **社交互动** — 点赞、收藏（含收藏夹分组）、关注用户、粉丝列表
- **私信系统** — 实时 WebSocket 私信，在线状态，未读消息计数
- **通知系统** — 实时推送（点赞、关注、评论、回复、审核结果），通知分类
- **搜索功能** — 视频搜索（关键词高亮、综合/最新/最多播放排序）、用户搜索
- **推荐与发现** — 首页推荐（热度/时间混合缓存）、换一换（随机打乱）、标签栏
- **合集功能** — 创建合集，添加/排序/删除视频，合集播放页
- **设置中心** — 深色模式、5 种主题色、减少动效、背景层（纯色/渐变/本机图片 + 模糊 + 遮罩）、弹幕与音量播放偏好、网格密度、侧边栏形态；纯前端持久化（localStorage + IndexedDB），跨标签页同步（`ch29`）
- **个人主页** — 用户资料编辑、头像上传、视频列表、关注/粉丝列表、私密视频管理
- **外观与适配** — YouTube 风格界面 + 液态玻璃浮层（header/播放器控制条/弹幕面板，`backdrop-filter` 且 `@supports` 降级，`ch32`）；移动端响应式布局（侧边栏抽屉、2 列网格）、iOS 视口适配（`dvh/svh`、`safe-area`、软键盘跟随，`ch31`）

### 管理后台
- **数据看板** — 视频数、用户数、评论数统计
- **用户管理** — 封禁/解封（级联隐藏用户内容并断开 WS）、删除用户
- **视频管理** — 待审核队列、通过/驳回（带原因）/批量通过、下架（含原因）/上架、删除、筛选排序、视频详情、作者预览 ticket
- **AI 审核辅助** — 视频进入 `PENDING` 后异步分析：审核规则向量检索 top3 + LLM 判定，给出风险等级、可疑原因、疑似命中规则、建议动作；只作提示不改审核状态，失败/超时静默降级并支持手动重跑（`ch26`）
- **审核规则库** — 规则的增删改与启用开关（上限 30 条，内置 12 条种子规则）
- **AI 设置** — 在线配置 Chat/Embedding/Rerank 三路能力与全局参数，保存即生效（热更新，无需重启）；api-key 用 AES-GCM 加密入库、只回掩码，支持"测试连接"（`ch28`）
- **评论管理** — 查看、删除评论
- **独立登录** — 管理员账号与用户账号分离

## 技术栈

| 层次 | 技术 |
|---|---|
| 前端 | Vue 3 + Vite + Vue Router + Pinia + Axios + Element Plus；Vitest + jsdom 测试 |
| 后端 | Spring Boot 3.5 + MyBatis-Plus + Spring Security + JWT(jjwt) + WebSocket + Caffeine 缓存 + JCodec + `@Async` |
| AI | OpenAI 兼容协议的 Chat / Embedding / Rerank 客户端，可配置、可降级、支持在线热更新 |
| 数据库 | MySQL 8.x（`video_site` 库，18 张表） |
| 部署 | Docker + Nginx |

## 快速启动

### 前置条件
- JDK 17+
- Maven 3.8+
- Node.js 18+
- MySQL 8.x（运行在 `192.168.1.101:3306` 或修改配置）

### 开发环境

```bash
# 1. 启动后端
cd backend
# 设置数据库密码（或在 application.yml 中修改）
export MYSQL_PASSWORD=your_mysql_password
mvn spring-boot:run -gs settings.xml

# 2. 启动前端
cd ../frontend
npm install
npm run dev
```

前端开发服务器默认运行在 `http://localhost:3000`。

### 交付前验收

```powershell
# 仓库根目录：后端 mvn test + 前端 npm run test && npm run build
pwsh scripts/verify.ps1
```

### 环境变量说明

以下环境变量在部署/运行时需要配置：

| 变量 | 说明 | 默认值 |
|---|---|---|
| `MYSQL_HOST` | MySQL 主机地址 | `192.168.1.101` |
| `MYSQL_USERNAME` | MySQL 用户名 | `root` |
| `MYSQL_PASSWORD` | MySQL 密码 | 无（必须设置） |
| `JWT_SECRET` | JWT 签名密钥（至少32字符） | 开发环境默认值 |
| `VIDEO_DATA_DIR` | 媒体数据目录（挂载到容器 `/data`，放视频/缩略图/头像/分片） | `/srv/wd/data` |
| `AI_CONFIG_ENC_KEY` | 管理页保存的 AI api-key 的 AES-GCM 加密口令，**Docker 部署必须设置** | 无（未设时本地自动生成 `data/ai-config.key`） |

AI 能力为可选项：`AI_CHAT_*` / `AI_EMBED_*` / `AI_RERANK_*`（base-url / api-key / model）可在 env 中提供默认值，也可部署后在管理后台「AI 设置」页面在线配置并即时生效（配置存 `app_config` 表，数据库行存在即生效，无行才回落 env；`api-key` 加密入库）。未配置时所有 AI 功能静默降级，不影响主流程。

> ⚠️ **隐私提醒**：仓库中的配置文件已将敏感信息替换为占位符或环境变量引用。部署前请在 `deploy/.env` 或环境变量中设置实际值。

## Docker 部署

### 1. 构建项目

```bash
# 前端
cd frontend && npm run build

# 后端
cd ../backend && mvn clean package -DskipTests
```

### 2. 配置环境变量

```bash
cd deploy
cp .env.example .env
# 编辑 .env，填入实际密码、JWT 密钥与 AI_CONFIG_ENC_KEY
```

### 3. 部署到服务器

```bash
# 上传文件到服务器（需预先配置 SSH 免密登录）
bash docker-deploy.sh

# 或在服务器上直接操作
cd /opt/video-site
docker compose up -d
```

### 4. 验证

```bash
curl http://192.168.1.101:8080/api/health
```

## 项目结构

```
video-site/
├── backend/                    # Spring Boot 后端
│   ├── src/main/java/com/videosite/
│   │   ├── common/             # 通用工具（JwtUtil, Result, 全局异常处理, ReviewStatus/Visibility 常量）
│   │   ├── config/             # 配置（安全、WebSocket、MyBatis-Plus、缓存、异步、AI 客户端装配、启动迁移 VideoSchemaMigration）
│   │   ├── controller/         # 控制器（17个，含 Admin/Auth/Upload/Video/Tag/VideoTag/AiSettings 等）
│   │   ├── dto/                # 数据传输对象（41个）
│   │   ├── entity/             # 数据库实体（18个，与 18 张表对应）
│   │   ├── handler/            # WebSocket 处理器
│   │   ├── mapper/             # MyBatis-Plus Mapper（18个）
│   │   └── service/            # 业务服务（18个）
│   │       └── ai/             # AI 组件（ChatClient/EmbeddingClient/RerankClient/HybridRanker/
│   │                           #   AiSuggestService/AiAuditService/AiSettingsService/SecretCipher 等）
│   ├── src/main/resources/
│   │   ├── application.yml     # 开发环境配置
│   │   ├── application-prod.yml # 生产环境配置
│   │   └── schema.sql          # 数据库初始化脚本（18 张表）
│   └── src/test/               # 单元测试（31 个测试类）
├── frontend/                   # Vue 3 前端
│   ├── src/
│   │   ├── views/              # 页面（Home/VideoPlayer/Upload/Settings/Search/Messages 等 11 个）
│   │   │   └── admin/          # 管理后台页面（7 个：dashboard/users/videos/comments/audit-rules/ai-settings/login）
│   │   ├── components/         # 组件（AppLayout/AppHeader/AppSidebar/VideoCard/DanmakuLayer/AppBackground 等）
│   │   ├── api/                # API 请求封装（9 个业务模块）
│   │   ├── stores/             # Pinia 状态管理
│   │   ├── composables/        # 组合式函数（外观设置/弹幕设置/音量/搜索历史）
│   │   ├── utils/              # 工具（外观模型/关键词高亮/审核提示解析/可见性文案）
│   │   ├── router/             # 路由配置
│   │   └── styles/             # 全局样式与主题 token
│   └── dist/                   # 构建产物
├── deploy/                     # 部署文件
│   ├── docker-compose.yml      # Docker 编排
│   ├── Dockerfile.backend      # 后端镜像构建
│   ├── nginx-docker.conf       # Nginx 配置
│   ├── docker-deploy.sh        # 一键部署脚本
│   ├── .env.example            # 环境变量模板
│   └── ...
├── scripts/                    # 验收/部署/章节 worktree 脚本
├── tools/                      # 运维辅助工具（只读 MCP server 等）
├── dev-notes/                  # 开发日志（按章节记录）
└── docs/                       # 架构/接口/数据模型/踩坑/部署文档
```

## API 概览

| 模块 | 接口前缀 | 说明 |
|---|---|---|
| 认证 | `/api/auth/` | 注册、登录、用户信息 |
| 视频 | `/api/videos/` | 列表、详情、搜索、AI 搜索、推荐、AI 建议、标签、可见性切换、删除、重提审核 |
| 上传 | `/api/upload/` | 初始化、分片校验、分片上传、合并 |
| 标签 | `/api/tags/` | 标签栏（默认排序标签 + 全站标签名） |
| 弹幕 | `/api/danmaku/` | 弹幕发送、查询、在线人数 |
| 评论 | `/api/comments/` | 发表评论、评论列表 |
| 社交 | `/api/likes/` `/api/collects/` `/api/follows/` | 点赞、收藏（分组）、关注/粉丝 |
| 私信 | `/api/messages/` | 私信、会话列表、未读数、在线状态 |
| 通知 | `/api/notifications/` | 通知列表、已读 |
| 合集 | `/api/collections/` | 合集 CRUD、合集内视频管理 |
| 用户 | `/api/users/` | 用户主页、搜索、资料编辑、头像上传 |
| 管理 | `/api/admin/` | 数据看板、用户/视频/评论管理、审核规则库、AI 审核重跑 |
| AI 设置 | `/api/admin/ai-settings/` | 读取/分组保存 AI 配置、测试连接（管理员） |
| 健康检查 | `/api/health` | 部署验收 |

完整 API 文档参见 `docs/api.md`。

## 开发文档

开发过程按章节记录在 `dev-notes/` 目录：

- ch01 — 项目初始化与基础设施
- ch09 — 弹幕系统（MySQL + WebSocket）
- ch10 — 点赞/收藏/关注
- ch11 — 分片上传 + 断点续传
- ch12 — 搜索增强
- ch13 — WebSocket 实时私信
- ch14 — 管理后台系统
- ch15 — 视频管理增强
- ch16 — 视频时长记录
- ch17 — 弹幕增强 + 播放器控制
- ch18 — 视频合集 + 上传优化 + 搜索改进
- ch22 — 换一换 + Docker 部署 + 移动端适配
- ch23 — 视频预审核闭环（内容治理 · 第一部分）
- ch24 — AI 智能搜索（向量检索 + 关键词 RRF 融合，可降级）
- ch25 — 上传页 AI 建议标签/简介
- ch26 — AI 审核辅助（规则库向量检索 + LLM 判定，只提示不处置）
- ch27 — 视频标签体系（上传打标 + 首页按标签筛选）
- ch28 — AI 设置管理页（在线改配置 + 热生效 + api-key 加密）
- ch29 — 私密视频（`ch29-private-videos.md`）与外观偏好设置中心（`ch29-appearance-settings.md`）
- ch32 — 液态玻璃（header / 播放器控制条 / 弹幕面板，`ch32-liquid-glass.md`）

> 注：ch30（搜索页改造）、ch31（iOS 视口适配：dvh/svh + safe-area + 键盘跟随）与 ch33（上传失败自愈与崩溃恢复）没有单独的 dev-note，记录见 `docs/deployment.md` 的版本记录与 git 提交说明。

项目地图与开发规范见 `docs/architecture.md`、`docs/api.md`、`docs/data-model.md`、`docs/pitfalls.md`、`docs/deployment.md`、`AGENTS.md`。

iOS 自签 App（Capacitor 壳 + 云构建 + 免费 Apple ID 签名安装）见 `docs/ios-self-host.md`。

## License

MIT
