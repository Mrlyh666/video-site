# 视频网站项目

一个基于 Vue 3 + Spring Boot 的视频分享网站，学习练手项目。

## 技术栈

### 前端
- Vue 3 + Vite
- Vue Router
- Pinia (状态管理)
- Axios (HTTP 客户端)
- Element Plus (UI 组件库)

### 后端
- Java Spring Boot
- MyBatis Plus (ORM)
- JWT (认证)
- Spring Security

### 数据库
- MySQL

## 项目结构

```
video-site/
├── frontend/          # Vue 3 前端
├── backend/           # Java Spring Boot 后端
├── docs/              # 文档
├── uploads/           # 视频存储目录
└── README.md
```

## 开发章节

| 章节 | 名称 | 状态 |
|------|------|------|
| 第一章 | 项目基础设施搭建 | ⏳ 进行中 |
| 第二章 | 用户系统 | ⏳ 待开始 |
| 第三章 | 视频上传与存储 | ⏳ 待开始 |
| 第四章 | 视频播放与列表 | ⏳ 待开始 |
| 第五章 | 私信功能 | ⏳ 待开始 |
| 第六章 | 搜索功能 | ⏳ 待开始 |
| 第七章 | 推荐功能 | ⏳ 待开始 |
| 第八章 | 部署与优化 | ⏳ 待开始 |

## 快速开始

### 前端
```bash
cd frontend
npm install
npm run dev
```

### 后端
```bash
cd backend
mvn spring-boot:run
```

## 部署

### 服务器
- 地址：192.168.1.101 (ARM 架构)
- 操作系统：Linux
- Web 服务器：Nginx

## 设计文档

详见 [docs/superpowers/specs/2026-10-29-video-site-design.md](docs/superpowers/specs/2026-10-29-video-site-design.md)

## License

MIT
