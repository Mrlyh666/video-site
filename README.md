# VideoSite — B站/YouTube 风格视频分享网站

基于 Vue 3 + Spring Boot + MyBatis-Plus + MySQL 的视频分享平台，支持视频上传、弹幕、评论、收藏、关注、私信、通知、搜索、合集、管理后台等功能。仿 B站/YouTube 交互体验，支持 Docker 一键部署。

## ✨ 功能特性

### 用户端
- **视频上传** — 支持分片上传 + 断点续传，自动生成缩略图，记录视频时长
- **视频播放** — HTML5 播放器，弹幕系统（实时 WebSocket 广播），播放进度记录
- **评论系统** — 视频评论、楼中楼回复、点赞
- **社交互动** — 点赞、收藏、关注用户、粉丝列表
- **私信系统** — 实时 WebSocket 私信，在线状态，未读消息计数
- **通知系统** — 实时推送（点赞、关注、评论、回复），通知分类
- **搜索功能** — 视频搜索（关键词高亮）、用户搜索
- **合集功能** — 创建合集，添加/排序/删除视频，合集播放页
- **换一换** — 首页随机打乱视频顺序（B站风格浮动按钮）
- **个人主页** — 用户资料编辑、头像上传、视频列表、关注/粉丝列表
- **移动端适配** — 响应式布局，侧边栏抽屉，2列视频网格

### 管理后台
- **数据看板** — 视频数、用户数、评论数统计
- **用户管理** — 封禁/解封、删除用户
- **视频管理** — 下架（含原因）、删除、筛选排序、视频详情
- **评论管理** — 查看、删除评论
- **独立登录** — 管理员账号与用户账号分离

## 技术栈

| 层次 | 技术 |
|---|---|
| 前端 | Vue 3 + Vite + Vue Router + Pinia + Axios + Element Plus |
| 后端 | Spring Boot 3.5 + MyBatis-Plus + Spring Security + JWT + WebSocket |
| 数据库 | MySQL 8.x |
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

### 环境变量说明

以下环境变量在部署/运行时需要配置：

| 变量 | 说明 | 默认值 |
|---|---|---|
| `MYSQL_HOST` | MySQL 主机地址 | `192.168.1.101` |
| `MYSQL_USERNAME` | MySQL 用户名 | `root` |
| `MYSQL_PASSWORD` | MySQL 密码 | 无（必须设置） |
| `JWT_SECRET` | JWT 签名密钥（至少32字符） | 开发环境默认值 |
| `VIDEO_DATA_DIR` | 媒体数据目录（挂载到容器 `/data`，放视频/缩略图/头像/分片） | `/srv/wd/data` |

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
# 编辑 .env，填入实际密码和密钥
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
│   │   ├── common/             # 通用工具（JwtUtil, Result, 全局异常处理）
│   │   ├── config/             # 配置（安全、WebSocket、MyBatis-Plus、缓存）
│   │   ├── controller/         # 控制器（14个，含Admin/Auth/Upload/Video等）
│   │   ├── dto/                # 数据传输对象（30个）
│   │   ├── entity/             # 数据库实体（14个）
│   │   ├── handler/            # WebSocket 处理器
│   │   ├── mapper/             # MyBatis-Plus Mapper
│   │   └── service/            # 业务服务（15个）
│   ├── src/main/resources/
│   │   ├── application.yml     # 开发环境配置
│   │   ├── application-prod.yml # 生产环境配置
│   │   └── schema.sql          # 数据库初始化脚本
│   └── src/test/               # 单元测试
├── frontend/                   # Vue 3 前端
│   ├── src/
│   │   ├── views/              # 页面（Home/VideoPlayer/Upload/Messages等）
│   │   │   └── admin/          # 管理后台页面
│   │   ├── components/         # 组件（AppLayout/VideoCard/DanmakuLayer等）
│   │   ├── api/                # API 请求封装
│   │   ├── stores/             # Pinia 状态管理
│   │   ├── composables/        # 组合式函数
│   │   ├── router/             # 路由配置
│   │   └── styles/             # 全局样式
│   └── dist/                   # 构建产物
├── deploy/                     # 部署文件
│   ├── docker-compose.yml      # Docker 编排
│   ├── Dockerfile.backend      # 后端镜像构建
│   ├── nginx-docker.conf       # Nginx 配置
│   ├── docker-deploy.sh        # 一键部署脚本
│   ├── .env.example            # 环境变量模板
│   └── ...
├── dev-notes/                  # 开发日志（按章节记录）
└── docs/                       # 设计文档
```

## API 概览

| 模块 | 接口前缀 | 说明 |
|---|---|---|
| 认证 | `/api/auth/` | 注册、登录、用户信息 |
| 视频 | `/api/videos/` | 列表、详情、上传、分片、合并、评论 |
| 弹幕 | `/api/danmaku/` | 弹幕发送、查询 |
| 社交 | `/api/` | 点赞、收藏、关注、粉丝 |
| 私信 | `/api/messages/` | 私信、会话列表 |
| 通知 | `/api/notifications/` | 通知列表、已读 |
| 合集 | `/api/collections/` | 合集 CRUD |
| 管理 | `/api/admin/` | 管理后台接口 |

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

## License

MIT
