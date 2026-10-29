# Chapter 1: 项目基础设施搭建 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 搭建前端 Vue 3 + Vite 和后端 Spring Boot 3 的项目框架，配置数据库连接和 CORS，使前后端可以独立启动并通过 HTTP 通信。

**Architecture:** 前端使用 Vite 开发服务器运行在 3000 端口，后端 Spring Boot 运行在 8080 端口，通过 Vite proxy 代理 /api 请求到后端。数据库 MySQL 8 运行在 192.168.1.101。

**Tech Stack:** Vue 3 + Vite + Vue Router + Pinia + Axios + Element Plus / Spring Boot 3 + MyBatis Plus + MySQL 8 + Maven

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 前端端口 3000，后端端口 8080
- Vite proxy 代理 `/api` 到 `http://localhost:8080`
- 统一返回格式：`{ code: 200, message: "success", data: ... }`
- 数据库名：`video_site`，字符集 `utf8mb4`

## Review Focus

1. **MySQL 连接失败** — 后端启动时数据库不可达应给出明确错误，而非静默失败
2. **CORS/代理配置错误** — 前端请求 `/api/*` 应正确代理到后端，而非 404
3. **端口冲突** — 3000 或 8080 被占用时应明确报错

---

### Task 1: 创建 Spring Boot 后端项目

**Files:**
- Create: `backend/pom.xml`
- Create: `backend/src/main/java/com/videosite/VideoSiteApplication.java`
- Create: `backend/src/main/resources/application.yml`

**Interfaces:**
- Produces: Spring Boot 应用可独立启动，监听 8080 端口，连接 MySQL `video_site` 数据库

- [ ] **Step 1: 创建 pom.xml**

在 `backend/pom.xml` 创建 Maven 配置，包含：
- parent: spring-boot-starter-parent 3.2.x
- groupId: com.videosite, artifactId: video-site
- Java 17
- 依赖：spring-boot-starter-web, spring-boot-starter-validation, mybatis-plus-spring-boot3-starter 3.5.x, mysql-connector-j, lombok, spring-boot-starter-test

- [ ] **Step 2: 创建应用主类**

在 `backend/src/main/java/com/videosite/VideoSiteApplication.java` 创建 `@SpringBootApplication` 主类，包路径 `com.videosite`

- [ ] **Step 3: 创建 application.yml**

在 `backend/src/main/resources/application.yml` 配置：
```yaml
server:
  port: 8080

spring:
  datasource:
    url: jdbc:mysql://192.168.1.101:3306/video_site?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8mb4
    username: root
    password: ${MYSQL_PASSWORD:root}
    driver-class-name: com.mysql.cj.jdbc.Driver

mybatis-plus:
  configuration:
    map-underscore-to-camel-case: true
  global-config:
    db-config:
      id-type: auto
```

- [ ] **Step 4: 验证后端启动**

Run: `cd backend && mvn spring-boot:run`
Expected: 应用启动成功，监听 8080 端口。如果 MySQL 连接失败，日志中应出现明确的连接错误。

- [ ] **Step 5: Commit**

```bash
git add backend/pom.xml backend/src/
git commit -m "feat: create Spring Boot backend project skeleton"
```

---

### Task 2: 创建通用返回类和异常处理

**Files:**
- Create: `backend/src/main/java/com/videosite/common/Result.java`
- Create: `backend/src/main/java/com/videosite/common/GlobalExceptionHandler.java`

**Interfaces:**
- Produces: `Result<T>` 统一返回类，包含 `code`、`message`、`data` 三个字段；静态方法 `Result.success(data)` 和 `Result.error(message)`
- Produces: `GlobalExceptionHandler` 使用 `@RestControllerAdvice` 捕获全局异常

- [ ] **Step 1: 创建 Result 类**

在 `backend/src/main/java/com/videosite/common/Result.java` 创建统一返回类：
- 字段：`Integer code`、`String message`、`T data`
- 静态方法：`Result.success(T data)` 返回 code=200；`Result.success()` 返回 code=200、data=null；`Result.error(String message)` 返回 code=500

- [ ] **Step 2: 创建全局异常处理器**

在 `backend/src/main/java/com/videosite/common/GlobalExceptionHandler.java` 创建 `@RestControllerAdvice`：
- 捕获 `Exception` 返回 `Result.error("服务器内部错误")`
- 捕获 `MethodArgumentNotValidException` 返回参数校验错误信息

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功，无错误

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/common/
git commit -m "feat: add common Result class and global exception handler"
```

---

### Task 3: 创建 Vue 3 前端项目

**Files:**
- Create: `frontend/package.json`
- Create: `frontend/vite.config.js`
- Create: `frontend/index.html`
- Create: `frontend/src/main.js`
- Create: `frontend/src/App.vue`

**Interfaces:**
- Produces: Vite 开发服务器运行在 3000 端口，配置 `/api` 代理到 `http://localhost:8080`

- [ ] **Step 1: 创建 package.json**

在 `frontend/package.json` 创建依赖配置：
- dependencies: vue 3.x, vue-router 4.x, pinia 2.x, axios, element-plus
- devDependencies: vite 5.x, @vitejs/plugin-vue
- scripts: `"dev": "vite"`, `"build": "vite build"`

- [ ] **Step 2: 创建 vite.config.js**

在 `frontend/vite.config.js` 配置：
```js
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 3000,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
```

- [ ] **Step 3: 创建 index.html 和入口文件**

`frontend/index.html` 包含 `<div id="app"></div>` 和 `<script type="module" src="/src/main.js">`

`frontend/src/main.js` 创建 Vue 应用，注册 Vue Router、Pinia、Element Plus

`frontend/src/App.vue` 创建基础模板 `<router-view />`

- [ ] **Step 4: 安装依赖并验证启动**

Run: `cd frontend && npm install && npm run dev`
Expected: Vite 开发服务器启动在 3000 端口，无错误

- [ ] **Step 5: Commit**

```bash
git add frontend/package.json frontend/vite.config.js frontend/index.html frontend/src/
git commit -m "feat: create Vue 3 frontend project skeleton"
```

---

### Task 4: 创建 Axios 封装和路由配置

**Files:**
- Create: `frontend/src/api/request.js`
- Create: `frontend/src/router/index.js`

**Interfaces:**
- Produces: `request` Axios 实例，baseURL 为 `/api`，响应拦截器检查 `code !== 200` 时 reject
- Produces: Vue Router 配置，初始路由 `/` 指向 Home 页面

- [ ] **Step 1: 创建 Axios 封装**

在 `frontend/src/api/request.js` 创建：
- 创建 axios 实例，baseURL 设为 `/api`
- 响应拦截器：检查响应数据 `code` 字段，若 `code === 200` 则 resolve `response.data`，否则 reject

- [ ] **Step 2: 创建路由配置**

在 `frontend/src/router/index.js` 创建路由：
- `/` → Home 页面（懒加载）
- 初始只需 Home 路由，后续章节添加更多

- [ ] **Step 3: 创建占位 Home 页面**

创建 `frontend/src/views/Home.vue`，内容为简单的 "视频网站首页" 占位文本

- [ ] **Step 4: 验证前端运行**

Run: `cd frontend && npm run dev`
Expected: 访问 `http://localhost:3000` 显示 "视频网站首页"

- [ ] **Step 5: Commit**

```bash
git add frontend/src/api/ frontend/src/router/ frontend/src/views/
git commit -m "feat: add axios wrapper and router configuration"
```

---

### Task 5: 创建数据库初始化脚本

**Files:**
- Create: `backend/src/main/resources/schema.sql`

**Interfaces:**
- Produces: 数据库初始化 SQL 脚本，包含创建数据库、users 表、videos 表、messages 表

- [ ] **Step 1: 创建 schema.sql**

在 `backend/src/main/resources/schema.sql` 创建 SQL 脚本，包含设计文档中定义的三张表结构（users、videos、messages）

- [ ] **Step 2: 在服务器上执行 SQL**

Run: `mysql -h 192.168.1.101 -u root -p < backend/src/main/resources/schema.sql`
Expected: 数据库 `video_site` 创建成功，三张表创建成功

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/resources/schema.sql
git commit -m "feat: add database schema initialization script"
```

---

### Task 6: 验证前后端通信

**Files:**
- Create: `backend/src/main/java/com/videosite/controller/HealthController.java`

**Interfaces:**
- Produces: `GET /api/health` 返回 `Result.success("backend is running")`

- [ ] **Step 1: 创建健康检查接口**

在 `backend/src/main/java/com/videosite/controller/HealthController.java` 创建：
```java
@RestController
@RequestMapping("/api")
public class HealthController {
    @GetMapping("/health")
    public Result<String> health() {
        return Result.success("backend is running");
    }
}
```

- [ ] **Step 2: 创建前端测试页面**

修改 `frontend/src/views/Home.vue`，添加按钮，点击后调用 `GET /api/health` 并在页面显示返回结果

- [ ] **Step 3: 验证通信**

同时启动前后端：
- 后端：`cd backend && mvn spring-boot:run`
- 前端：`cd frontend && npm run dev`

访问 `http://localhost:3000`，点击按钮，页面应显示 "backend is running"

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/HealthController.java frontend/src/views/Home.vue
git commit -m "feat: add health check endpoint and verify frontend-backend communication"
```

---

### Task 7: 更新 README 和里程碑提交

**Files:**
- Modify: `README.md`

- [ ] **Step 1: 更新 README**

在 README.md 中更新第一章状态为完成，添加快速开始命令

- [ ] **Step 2: Commit**

```bash
git add README.md
git commit -m "docs: update README for chapter 1 completion"
```

---

## 自检

**Spec coverage:**
- ✅ 前端项目创建（Task 3）
- ✅ 后端项目创建（Task 1）
- ✅ 数据库连接配置（Task 1）
- ✅ CORS/代理配置（Task 3, Task 4）
- ✅ 统一返回格式（Task 2）
- ✅ 数据库初始化（Task 5）
- ✅ 前后端通信验证（Task 6）

**类型一致性检查：**
- `Result<T>` 在 Task 2 定义，Task 6 使用一致
- 端口配置：前端 3000，后端 8080，proxy 一致

**比例检查：**
- 计划长度适中，每个任务聚焦一个可交付成果
