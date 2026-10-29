# Chapter 8: 部署与优化 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将项目部署到 192.168.1.101（ARM 服务器），配置 Nginx 反向代理和静态资源服务，打包前端和后端。

**Architecture:** 前端打包为静态文件，由 Nginx 提供。后端 Spring Boot 打包为 JAR，通过 Nginx 反向代理 `/api` 到后端。MySQL 运行在同一台服务器。

**Tech Stack:** Nginx + Spring Boot JAR + MySQL 8 + SSH

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- 服务器：192.168.1.101（ARM 架构）
- Nginx 配置 `client_max_body_size 500M`
- 视频文件存储路径：`/data/videos/`
- 数据库：MySQL 8（同一台服务器）
- 前端静态文件：Nginx `root /usr/share/nginx/html`

## Review Focus

1. **Nginx 反代配置错误** — `/api` 路由配置错误会导致 404
2. **视频上传大小限制** — Nginx `client_max_body_size` 未配置会导致 413
3. **静态资源路径** — 前端打包后的路径与 Nginx root 不匹配
4. **权限问题** — 视频上传目录权限不足会导致上传失败

---

### Task 1: 打包前端项目

**Files:**
- Modify: `frontend/vite.config.js`

**Interfaces:**
- Produces: 前端打包到 `frontend/dist` 目录，baseURL 适配生产环境

- [ ] **Step 1: 配置生产环境 baseURL**

修改 `frontend/vite.config.js`，添加生产环境配置：
```js
export default defineConfig({
  plugins: [vue()],
  base: '/',
  build: {
    outDir: 'dist',
  },
  server: { ... }
})
```

- [ ] **Step 2: 打包前端**

Run: `cd frontend && npm run build`
Expected: `frontend/dist` 目录生成，包含 index.html 和 assets/

- [ ] **Step 3: Commit**

```bash
git add frontend/vite.config.js
git commit -m "chore: configure production build for frontend"
```

---

### Task 2: 打包后端项目

**Files:**
- Modify: `backend/pom.xml`

**Interfaces:**
- Produces: 后端打包为可执行 JAR：`backend/target/video-site-1.0.0.jar`

- [ ] **Step 1: 配置打包**

在 `backend/pom.xml` 确认 `spring-boot-maven-plugin` 配置存在，打包类型为 `jar`

- [ ] **Step 2: 打包后端**

Run: `cd backend && mvn clean package -DskipTests`
Expected: `backend/target/video-site-1.0.0.jar` 生成

- [ ] **Step 3: Commit**

```bash
git add backend/pom.xml
git commit -m "chore: configure production build for backend"
```

---

### Task 3: 在服务器上准备环境

**Files:**
- Create: `deploy/nginx.conf`
- Create: `deploy/init.sh`

**Interfaces:**
- Produces: 服务器环境初始化脚本，包含创建目录、安装依赖、配置数据库

- [ ] **Step 1: 创建初始化脚本**

在 `deploy/init.sh` 创建服务器初始化脚本：
```bash
#!/bin/bash
# 1. 创建视频存储目录
mkdir -p /data/videos

# 2. 创建上传目录权限
chmod 755 /data/videos

# 3. 安装 MySQL（如果未安装）
# 4. 创建数据库 video_site
# 5. 执行 schema.sql

# 6. 安装 Nginx
```

- [ ] **Step 2: 在服务器上执行**

Run: `ssh root@192.168.1.101 "bash -s" < deploy/init.sh`
Expected: 服务器环境准备完成

- [ ] **Step 3: Commit**

```bash
git add deploy/init.sh
git commit -m "chore: add server initialization script"
```

---

### Task 4: 配置 Nginx

**Files:**
- Create: `deploy/nginx.conf`

**Interfaces:**
- Produces: Nginx 配置文件，包含静态资源服务、反向代理、视频上传大小限制

- [ ] **Step 1: 创建 Nginx 配置**

在 `deploy/nginx.conf` 创建：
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

    # API 反向代理
    location /api/ {
        proxy_pass http://localhost:8080/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;

        # 上传大小限制
        client_max_body_size 500M;
    }
}
```

- [ ] **Step 2: 部署 Nginx 配置**

Run: `scp deploy/nginx.conf root@192.168.1.101:/etc/nginx/conf.d/video-site.conf`
Run: `ssh root@192.168.1.101 "nginx -t && nginx -s reload"`
Expected: Nginx 配置验证通过，服务重载成功

- [ ] **Step 3: Commit**

```bash
git add deploy/nginx.conf
git commit -m "chore: add Nginx configuration for production"
```

---

### Task 5: 部署前后端到服务器

**Files:**
- Create: `deploy/deploy.sh`

**Interfaces:**
- Produces: 部署脚本，包含上传前端文件、上传后端 JAR、启动后端

- [ ] **Step 1: 创建部署脚本**

在 `deploy/deploy.sh` 创建：
```bash
#!/bin/bash

# 1. 上传前端静态文件
ssh root@192.168.1.101 "rm -rf /usr/share/nginx/html/*"
scp -r frontend/dist/* root@192.168.1.101:/usr/share/nginx/html/

# 2. 上传后端 JAR
scp backend/target/video-site-1.0.0.jar root@192.168.1.101:/opt/video-site/

# 3. 停止旧进程
ssh root@192.168.1.101 "pkill -f video-site" || true

# 4. 启动后端
ssh root@192.168.1.101 "cd /opt/video-site && nohup java -jar video-site-1.0.0.jar > app.log 2>&1 &"

# 5. 重载 Nginx
ssh root@192.168.1.101 "nginx -s reload"
```

- [ ] **Step 2: 执行部署**

Run: `bash deploy/deploy.sh`
Expected: 部署完成，无错误

- [ ] **Step 3: 验证部署**

Run: `curl http://192.168.1.101/api/health`
Expected: 返回 `{"code":200,"message":"success","data":"backend is running"}`

- [ ] **Step 4: Commit**

```bash
git add deploy/deploy.sh
git commit -m "chore: add deployment script and deploy to server"
```

---

### Task 6: 更新 README 和项目收尾

**Files:**
- Modify: `README.md`

- [ ] **Step 1: 更新 README**

在 README.md 中：
- 更新所有章节状态为完成
- 添加部署文档链接
- 添加项目截图或预览链接

- [ ] **Step 2: 最终提交**

```bash
git add README.md
git commit -m "docs: update README for project completion"
```

---

## 自检

**Spec coverage:**
- ✅ 前端打包（Task 1）
- ✅ 后端打包（Task 2）
- ✅ 服务器环境准备（Task 3）
- ✅ Nginx 配置（Task 4）
- ✅ 部署脚本（Task 5）
- ✅ 项目收尾（Task 6）

**类型一致性检查：**
- 路径配置一致：前端 `/usr/share/nginx/html`，后端 `/opt/video-site`，视频 `/data/videos/`
- Nginx `client_max_body_size 500M` 与后端配置一致

**比例检查：**
- 6 个任务，每个聚焦一个可交付成果，长度适中
