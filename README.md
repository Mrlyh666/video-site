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
├── deploy/            # 部署脚本和配置
├── uploads/           # 视频存储目录（开发环境）
└── README.md
```

## 开发章节

| 章节 | 名称 | 状态 |
|------|------|------|
| 第一章 | 项目基础设施搭建 | ✅ 完成 |
| 第二章 | 用户系统 | ✅ 完成 |
| 第三章 | 视频上传与存储 | ✅ 完成 |
| 第四章 | 视频播放与列表 | ✅ 完成 |
| 第五章 | 私信功能 | ✅ 完成 |
| 第六章 | 搜索功能 | ✅ 完成 |
| 第七章 | 推荐功能 | ✅ 完成 |
| 第八章 | 部署与优化 | ✅ 完成 |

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
mvn spring-boot:run -gs settings.xml
```

## 部署

### 服务器
- 地址：192.168.1.101 (ARM 架构)
- 操作系统：Linux
- Web 服务器：Nginx
- 进程管理：systemd

### 部署步骤

1. **初始化服务器环境**
```bash
ssh root@192.168.1.101
export MYSQL_PASSWORD=your_password
bash -s < init.sh
```

2. **打包前端和后端**
```bash
# 前端
cd frontend && npm run build

# 后端
cd backend && mvn clean package -DskipTests
```

3. **一键部署**
```bash
export MYSQL_PASSWORD=your_password
export JWT_SECRET=your_jwt_secret
bash deploy/deploy.sh
```

4. **验证部署**
```bash
curl http://192.168.1.101/api/health
```

### 部署文件说明

| 文件 | 说明 |
|------|------|
| `deploy/init.sh` | 服务器环境初始化脚本 |
| `deploy/nginx.conf` | Nginx 配置文件 |
| `deploy/video-site.service` | systemd service 文件 |
| `deploy/deploy.sh` | 一键部署脚本 |
| `deploy/backup-db.sh` | 数据库备份脚本 |

### 数据库备份

```bash
# 手动执行备份
bash deploy/backup-db.sh

# 配置 crontab 每日自动备份（凌晨 2 点）
crontab -e
# 添加：0 2 * * * /opt/video-site/backup-db.sh
```

### 生产环境配置

后端使用 `application-prod.yml`，通过环境变量注入敏感信息：
- `MYSQL_PASSWORD` — 数据库密码
- `JWT_SECRET` — JWT 签名密钥

启动命令：
```bash
java -jar video-site-1.0.0.jar --spring.profiles.active=prod
```

## 设计文档

详见 [docs/superpowers/specs/2026-10-29-video-site-design.md](docs/superpowers/specs/2026-10-29-video-site-design.md)

## License

MIT
