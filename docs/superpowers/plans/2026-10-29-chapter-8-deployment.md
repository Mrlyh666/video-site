# Chapter 8: 部署与优化 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将项目部署到 192.168.1.101（ARM 服务器），配置 Nginx 反向代理和静态资源服务，打包前端和后端，添加生产环境配置和部署脚本。

**Architecture:** 前端打包为静态文件，由 Nginx 提供。后端 Spring Boot 打包为 JAR，通过 Nginx 反向代理 `/api` 到后端。MySQL 运行在同一台服务器。后端进程由 systemd 管理。

**Tech Stack:** Nginx + Spring Boot JAR + MySQL 8 + systemd + SSH

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- 服务器：192.168.1.101（ARM 架构）
- Nginx 配置 `client_max_body_size 1G`（与后端 application.yml 一致）
- 视频文件存储路径：`/data/videos/`
- 缩略图存储路径：`/data/videos/thumbnails/`
- 头像存储路径：`/data/avatars/`
- 数据库：MySQL 8（同一台服务器）
- 前端静态文件：Nginx `root /usr/share/nginx/html`
- 后端 JAR：`/opt/video-site/`
- JWT 密钥通过环境变量注入，不硬编码
- 生产环境 `spring.sql.init.mode: never`（schema 手动执行）

## Review Focus

1. **Nginx 反代配置错误** — `/api` 路由配置错误会导致 404
2. **视频上传大小限制** — Nginx `client_max_body_size` 必须与后端一致（1G）
3. **静态资源路径** — `/videos/`、`/thumbnails/`、`/avatars/` 三个路径都要映射
4. **权限问题** — 视频上传目录权限不足会导致上传失败
5. **JWT 密钥安全** — 不能硬编码在代码中
6. **schema 初始化** — 生产环境不应每次启动都执行 schema.sql

---

### Task 1: 创建生产环境配置文件

**Files:**
- Create: `backend/src/main/resources/application-prod.yml`

**Interfaces:**
- Produces: 生产环境配置，JWT 密钥通过环境变量注入，schema 初始化关闭

- [ ] **Step 1: 创建 application-prod.yml**

```yaml
server:
  port: 8080

spring:
  datasource:
    url: jdbc:mysql://192.168.1.101:3306/video_site?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8&allowPublicKeyRetrieval=true
    username: ${MYSQL_USERNAME:root}
    password: ${MYSQL_PASSWORD}
    driver-class-name: com.mysql.cj.jdbc.Driver
  servlet:
    multipart:
      max-file-size: 1GB
      max-request-size: 1GB
  sql:
    init:
      mode: never  # 生产环境不自动执行 schema.sql

mybatis-plus:
  configuration:
    map-underscore-to-camel-case: true
  global-config:
    db-config:
      id-type: auto

jwt:
  secret: ${JWT_SECRET}  # 通过环境变量注入
  expiration: 86400000

video:
  upload-path: /data/videos/

avatar:
  upload-path: /data/avatars/

logging:
  level:
    com.videosite: info
```

**关键设计决策：**
- `password` 和 `JWT_SECRET` 通过环境变量注入，不硬编码
- `spring.sql.init.mode: never` — 生产环境不自动执行 schema.sql，避免表结构变更时出问题
- `upload-path` 改为 `/data/videos/` 和 `/data/avatars/`，与服务器目录一致
- `logging.level` 改为 `info`，减少日志量

- [ ] **Step 2: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/resources/application-prod.yml
git commit -m "chore: add production environment config with env vars"
```

---

### Task 2: 打包前端项目

**Files:**
- Modify: `frontend/vite.config.js`（如有必要）

**Interfaces:**
- Produces: 前端打包到 `frontend/dist` 目录

- [ ] **Step 1: 配置生产环境 baseURL**

检查 `frontend/vite.config.js`，确认 `base: '/'` 和 `build.outDir: 'dist'` 配置正确。生产环境前端由 Nginx 提供静态文件，不需要额外配置 baseURL。

- [ ] **Step 2: 打包前端**

Run: `cd frontend && npm run build`
Expected: `frontend/dist` 目录生成，包含 index.html 和 assets/

- [ ] **Step 3: Commit**

```bash
git add frontend/vite.config.js
git commit -m "chore: configure production build for frontend"
```

---

### Task 3: 打包后端项目

**Files:**
- Modify: `backend/pom.xml`（如有必要）

**Interfaces:**
- Produces: 后端打包为可执行 JAR：`backend/target/video-site-1.0.0.jar`

- [ ] **Step 1: 确认打包配置**

确认 `backend/pom.xml` 中 `spring-boot-maven-plugin` 配置存在，打包类型为 `jar`

- [ ] **Step 2: 打包后端**

Run: `cd backend && mvn clean package -DskipTests`
Expected: `backend/target/video-site-1.0.0.jar` 生成

- [ ] **Step 3: Commit**

```bash
git add backend/pom.xml
git commit -m "chore: configure production build for backend"
```

---

### Task 4: 创建服务器初始化脚本

**Files:**
- Create: `deploy/init.sh`

**Interfaces:**
- Produces: 服务器环境初始化脚本

- [ ] **Step 1: 创建初始化脚本**

```bash
#!/bin/bash
set -e

echo "=== 初始化视频站服务器环境 ==="

# 1. 创建目录结构
echo "创建目录..."
mkdir -p /data/videos/thumbnails
mkdir -p /data/avatars
mkdir -p /opt/video-site
mkdir -p /usr/share/nginx/html

# 2. 设置权限
echo "设置权限..."
chmod 755 /data/videos
chmod 755 /data/videos/thumbnails
chmod 755 /data/avatars
chmod 755 /opt/video-site
chmod 755 /usr/share/nginx/html

# 3. 检查 MySQL
echo "检查 MySQL..."
if ! command -v mysql &> /dev/null; then
    echo "MySQL 未安装，请先安装 MySQL 8"
    exit 1
fi

# 4. 创建数据库（如果不存在）
echo "创建数据库..."
mysql -u root -p"${MYSQL_PASSWORD}" -e "CREATE DATABASE IF NOT EXISTS video_site CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

# 5. 执行 schema.sql（如果表不存在）
echo "执行 schema..."
mysql -u root -p"${MYSQL_PASSWORD}" video_site < backend/src/main/resources/schema.sql

# 6. 安装 Nginx（如果未安装）
echo "检查 Nginx..."
if ! command -v nginx &> /dev/null; then
    echo "Nginx 未安装，正在安装..."
    # ARM 服务器根据系统选择安装命令
    # apt-get update && apt-get install -y nginx  # Debian/Ubuntu
    # yum install -y nginx  # CentOS/RHEL
    echo "请根据系统手动安装 Nginx"
fi

echo "=== 初始化完成 ==="
```

- [ ] **Step 2: Commit**

```bash
git add deploy/init.sh
git commit -m "chore: add server initialization script"
```

---

### Task 5: 配置 Nginx

**Files:**
- Create: `deploy/nginx.conf`

**Interfaces:**
- Produces: Nginx 配置文件，包含静态资源服务、反向代理、视频上传大小限制

- [ ] **Step 1: 创建 Nginx 配置**

```nginx
server {
    listen 80;
    server_name 192.168.1.101;

    # 前端静态文件
    location / {
        root /usr/share/nginx/html;
        index index.html;
        try_files $uri $uri/ /index.html;
    }

    # 视频文件
    location /videos/ {
        alias /data/videos/;
        autoindex on;
    }

    # 缩略图
    location /thumbnails/ {
        alias /data/videos/thumbnails/;
        autoindex on;
    }

    # 头像
    location /avatars/ {
        alias /data/avatars/;
        autoindex on;
    }

    # API 反向代理
    location /api/ {
        proxy_pass http://localhost:8080/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # 上传大小限制（与后端 application.yml 一致）
        client_max_body_size 1G;
    }

    # HTTPS 配置（TODO: 部署时启用）
    # 需要安装证书后取消以下注释：
    # listen 443 ssl;
    # ssl_certificate /etc/nginx/ssl/video-site.crt;
    # ssl_certificate_key /etc/nginx/ssl/video-site.key;
    # ssl_protocols TLSv1.2 TLSv1.3;
    # ssl_ciphers HIGH:!aNULL:!MD5;
}
```

**关键设计决策：**
- `client_max_body_size 1G` 与后端 `application.yml` 一致
- 三个静态资源路径 `/videos/`、`/thumbnails/`、`/avatars/` 都映射到服务器目录
- `/api/` 反向代理到后端 8080 端口
- HTTPS 配置作为 TODO 注释，部署时启用

- [ ] **Step 2: Commit**

```bash
git add deploy/nginx.conf
git commit -m "chore: add Nginx configuration for production"
```

---

### Task 6: 创建 systemd service 文件

**Files:**
- Create: `deploy/video-site.service`

**Interfaces:**
- Produces: systemd service 文件，管理后端进程

- [ ] **Step 1: 创建 systemd service 文件**

```ini
[Unit]
Description=Video Site Backend
After=network.target

[Service]
Type=simple
User=root
WorkingDirectory=/opt/video-site
ExecStart=/usr/bin/java -jar /opt/video-site/video-site-1.0.0.jar --spring.profiles.active=prod
Environment=MYSQL_PASSWORD=${MYSQL_PASSWORD}
Environment=JWT_SECRET=${JWT_SECRET}
Restart=always
RestartSec=10
StandardOutput=append:/opt/video-site/app.log
StandardError=append:/opt/video-site/app.log

[Install]
WantedBy=multi-user.target
```

**关键设计决策：**
- `Restart=always` — 后端崩溃后自动重启
- `--spring.profiles.active=prod` — 使用生产环境配置
- 环境变量 `MYSQL_PASSWORD` 和 `JWT_SECRET` 在 systemd 中配置
- 日志输出到 `/opt/video-site/app.log`

- [ ] **Step 2: Commit**

```bash
git add deploy/video-site.service
git commit -m "chore: add systemd service file for backend"
```

---

### Task 7: 创建部署脚本

**Files:**
- Create: `deploy/deploy.sh`

**Interfaces:**
- Produces: 一键部署脚本

- [ ] **Step 1: 创建部署脚本**

```bash
#!/bin/bash
set -e

echo "=== 开始部署视频站 ==="

# 配置
SERVER="root@192.168.1.101"
FRONTEND_DIST="frontend/dist"
BACKEND_JAR="backend/target/video-site-1.0.0.jar"

# 1. 上传前端静态文件
echo "上传前端静态文件..."
ssh $SERVER "rm -rf /usr/share/nginx/html/*"
scp -r $FRONTEND_DIST/* $SERVER:/usr/share/nginx/html/

# 2. 上传后端 JAR
echo "上传后端 JAR..."
scp $BACKEND_JAR $SERVER:/opt/video-site/

# 3. 上传配置文件
echo "上传配置文件..."
scp deploy/nginx.conf $SERVER:/etc/nginx/conf.d/video-site.conf
scp deploy/video-site.service $SERVER:/etc/systemd/system/video-site.service

# 4. 重载 systemd 配置
echo "重载 systemd..."
ssh $SERVER "systemctl daemon-reload"

# 5. 停止旧进程并重启
echo "重启后端..."
ssh $SERVER "systemctl stop video-site || true"
ssh $SERVER "systemctl start video-site"

# 6. 验证后端启动
echo "验证后端..."
sleep 5
ssh $SERVER "systemctl is-active video-site"

# 7. 重载 Nginx
echo "重载 Nginx..."
ssh $SERVER "nginx -t && nginx -s reload"

# 8. 验证部署
echo "验证部署..."
curl -s "http://192.168.1.101/api/health"

echo "=== 部署完成 ==="
```

- [ ] **Step 2: Commit**

```bash
git add deploy/deploy.sh
git commit -m "chore: add one-click deployment script"
```

---

### Task 8: 创建数据库备份脚本

**Files:**
- Create: `deploy/backup-db.sh`

**Interfaces:**
- Produces: 数据库备份脚本，每日执行

- [ ] **Step 1: 创建备份脚本**

```bash
#!/bin/bash
set -e

# 数据库备份脚本
# 建议通过 crontab 每日执行：0 2 * * * /opt/video-site/backup-db.sh

BACKUP_DIR="/data/backups"
DATE=$(date +%Y%m%d_%H%M%S)
BACKUP_FILE="$BACKUP_DIR/video_site_$DATE.sql.gz"

mkdir -p $BACKUP_DIR

echo "备份数据库到 $BACKUP_FILE..."
mysqldump -u root -p"${MYSQL_PASSWORD}" video_site | gzip > $BACKUP_FILE

echo "备份完成: $BACKUP_FILE"

# 保留最近 30 天的备份
echo "清理 30 天前的备份..."
find $BACKUP_DIR -name "video_site_*.sql.gz" -mtime +30 -delete

echo "备份清理完成"
```

- [ ] **Step 2: Commit**

```bash
git add deploy/backup-db.sh
git commit -m "chore: add database backup script"
```

---

### Task 9: 更新 README 和项目收尾

**Files:**
- Modify: `README.md`

- [ ] **Step 1: 更新 README**

在 README.md 中：
- 更新所有章节状态为完成
- 添加部署文档链接
- 添加部署步骤说明

- [ ] **Step 2: 最终提交**

```bash
git add README.md
git commit -m "docs: update README for project completion"
```

---

## 自检

**Spec coverage:**
- ✅ 生产环境配置（Task 1）
- ✅ 前端打包（Task 2）
- ✅ 后端打包（Task 3）
- ✅ 服务器环境准备（Task 4）
- ✅ Nginx 配置（Task 5）
- ✅ systemd 进程管理（Task 6）
- ✅ 一键部署脚本（Task 7）
- ✅ 数据库备份（Task 8）
- ✅ 项目收尾（Task 9）

**类型一致性检查：**
- `client_max_body_size 1G` 与后端 `max-file-size: 1GB` 一致
- 三个静态资源路径 `/videos/`、`/thumbnails/`、`/avatars/` 都映射到服务器目录
- `upload-path` 配置与 Nginx alias 路径一致
- `spring.profiles.active=prod` 使用 `application-prod.yml`
- JWT 密钥和数据库密码通过环境变量注入

**安全性检查：**
- ✅ JWT 密钥不硬编码
- ✅ 数据库密码通过环境变量注入
- ✅ `spring.sql.init.mode: never` 避免生产环境 schema 自动变更
- ✅ HTTPS 配置模板已提供（TODO: 部署时启用）
- ✅ 数据库备份脚本（保留 30 天）

**进程管理检查：**
- ✅ systemd service 管理后端进程
- ✅ `Restart=always` 自动重启
- ✅ 日志输出到文件

**比例检查：**
- 9 个任务，每个聚焦一个可交付成果，长度适中
