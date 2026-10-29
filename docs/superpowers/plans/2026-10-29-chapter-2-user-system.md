# Chapter 2: 用户系统 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现用户注册、登录（JWT）、获取和更新用户信息，前端配套登录/注册页面和个人主页。

**Architecture:** 后端使用 Spring Security + JWT，前端使用 Pinia 管理用户状态，路由守卫保护需登录页面。观看视频免登录，上传和私信需登录。

**Tech Stack:** Spring Boot 3 + Spring Security + JWT (jjwt 0.12.x) + MyBatis Plus + BCrypt / Vue 3 + Pinia + Vue Router 守卫

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- JWT 使用 jjwt 0.12.x，密钥存储在 application.yml 的 `jwt.secret` 配置项
- JWT 有效期 24 小时
- 密码使用 BCrypt 加密存储
- 观看视频、浏览首页免登录；上传、私信、个人主页需登录
- 统一返回格式 `Result<T>`（来自 Chapter 1 Task 2）

## Review Focus

1. **重复用户名注册** — 注册时用户名已存在应返回明确错误信息
2. **密码强度不足** — 弱密码应被拒绝，提示用户
3. **未登录访问受保护接口** — 返回 401 而非 500
4. **过期/伪造 JWT** — 应返回 401，而非服务器错误

---

### Task 1: 添加 JWT 和 Spring Security 依赖及配置

**Files:**
- Modify: `backend/pom.xml`
- Modify: `backend/src/main/resources/application.yml`
- Create: `backend/src/main/java/com/videosite/config/SecurityConfig.java`

**Interfaces:**
- Consumes: Chapter 1 的 `Result<T>` 和 `GlobalExceptionHandler`
- Produces: Spring Security 配置，允许 `/api/auth/**`、`/api/videos/**`（GET）、`/api/users/**`（GET）免登录，其余需 JWT

- [ ] **Step 1: 添加 Maven 依赖**

在 `backend/pom.xml` 添加：
- `spring-boot-starter-security`
- `io.jsonwebtoken:jjwt-api:0.12.x`, `jjwt-impl:0.12.x`, `jjwt-jackson:0.12.x`（runtime）

- [ ] **Step 2: 添加 JWT 配置到 application.yml**

```yaml
jwt:
  secret: myVideoSiteSecretKey123456789012345678901234567890
  expiration: 86400000  # 24小时
```

- [ ] **Step 3: 创建 SecurityConfig**

在 `backend/src/main/java/com/videosite/config/SecurityConfig.java` 创建：
- 禁用 CSRF
- 允许 GET `/api/videos/**`、GET `/api/users/**`、POST `/api/auth/**` 免认证
- 其余请求需要 JWT 认证
- 配置 `JwtAuthenticationFilter`（在 Task 2 中创建）
- 异常处理：认证失败返回 JSON `{ "code": 401, "message": "未登录或登录已过期" }`

- [ ] **Step 4: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 5: Commit**

```bash
git add backend/pom.xml backend/src/main/resources/application.yml backend/src/main/java/com/videosite/config/
git commit -m "feat: add Spring Security and JWT dependencies and config"
```

---

### Task 2: 创建 JWT 工具类和过滤器

**Files:**
- Create: `backend/src/main/java/com/videosite/common/JwtUtil.java`
- Create: `backend/src/main/java/com/videosite/config/JwtAuthenticationFilter.java`

**Interfaces:**
- Produces: `JwtUtil` 包含 `generateToken(Long userId, String username)` 和 `parseToken(String token) -> Long`（返回 userId）
- Produces: `JwtAuthenticationFilter` 从请求头 `Authorization: Bearer <token>` 解析用户并设置 SecurityContext

- [ ] **Step 1: 创建 JwtUtil**

在 `backend/src/main/java/com/videosite/common/JwtUtil.java` 创建 JWT 工具类：
- `@Component`，注入 `@Value("${jwt.secret}")` 和 `@Value("${jwt.expiration}")`
- 方法：`generateToken(Long userId, String username) -> String`，使用 HS256 签名
- 方法：`parseToken(String token) -> Long`，解析并返回 userId，失败抛出异常

- [ ] **Step 2: 创建 JwtAuthenticationFilter**

在 `backend/src/main/java/com/videosite/config/JwtAuthenticationFilter.java` 创建 `OncePerRequestFilter`：
- 从请求头获取 `Authorization` 字段
- 若以 `Bearer ` 开头，提取 token，调用 `JwtUtil.parseToken` 获取 userId
- 设置 `UsernamePasswordAuthenticationToken` 到 SecurityContext
- token 无效时静默跳过（由后续 Security 配置返回 401）

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/common/JwtUtil.java backend/src/main/java/com/videosite/config/JwtAuthenticationFilter.java
git commit -m "feat: add JWT utility and authentication filter"
```

---

### Task 3: 创建 User 实体和 Mapper

**Files:**
- Create: `backend/src/main/java/com/videosite/entity/User.java`
- Create: `backend/src/main/java/com/videosite/mapper/UserMapper.java`

**Interfaces:**
- Produces: `User` 实体类，字段与 users 表对应：`id`, `username`, `password`, `email`, `avatar`, `bio`, `createdAt`, `updatedAt`
- Produces: `UserMapper extends BaseMapper<User>`

- [ ] **Step 1: 创建 User 实体**

在 `backend/src/main/java/com/videosite/entity/User.java` 创建 `@TableName("users")` 实体：
- 字段与表结构对应，`@TableId(type = IdType.AUTO)` 标注 id
- 使用 Lombok `@Data`

- [ ] **Step 2: 创建 UserMapper**

在 `backend/src/main/java/com/videosite/mapper/UserMapper.java` 创建 `interface UserMapper extends BaseMapper<User>`

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/entity/User.java backend/src/main/java/com/videosite/mapper/UserMapper.java
git commit -m "feat: add User entity and mapper"
```

---

### Task 4: 实现用户注册接口

**Files:**
- Create: `backend/src/main/java/com/videosite/service/UserService.java`
- Create: `backend/src/main/java/com/videosite/controller/AuthController.java`
- Create: `backend/src/main/java/com/videosite/dto/RegisterRequest.java`

**Interfaces:**
- Consumes: `User`, `UserMapper`, `Result<T>`
- Produces: `POST /api/auth/register` 接收 `RegisterRequest`，返回 `Result<Void>`

- [ ] **Step 1: 创建 RegisterRequest DTO**

在 `backend/src/main/java/com/videosite/dto/RegisterRequest.java` 创建：
- `@NotBlank String username`（3-20 字符）
- `@NotBlank String password`（至少 6 字符）
- `@Email String email`（可选）

- [ ] **Step 2: 创建 UserService**

在 `backend/src/main/java/com/videosite/service/UserService.java` 创建：
- `register(RegisterRequest request)` 方法：
  - 检查用户名是否已存在（`userMapper.selectOne`），存在则抛出 `RuntimeException("用户名已存在")`
  - 使用 BCrypt 加密密码
  - 创建 User 并插入数据库

- [ ] **Step 3: 创建 AuthController**

在 `backend/src/main/java/com/videosite/controller/AuthController.java` 创建：
```java
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @PostMapping("/register")
    public Result<Void> register(@RequestBody @Valid RegisterRequest request) {
        // 调用 userService.register
    }
}
```

- [ ] **Step 4: 验证注册接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
curl -X POST http://localhost:8080/api/auth/register -H "Content-Type: application/json" -d '{"username":"testuser","password":"123456","email":"t**t@test.com"}'
```
Expected: 返回 `{"code":200,"message":"success","data":null}`

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/videosite/service/ backend/src/main/java/com/videosite/controller/AuthController.java backend/src/main/java/com/videosite/dto/RegisterRequest.java
git commit -m "feat: add user registration endpoint"
```

---

### Task 5: 实现用户登录接口

**Files:**
- Create: `backend/src/main/java/com/videosite/dto/LoginRequest.java`
- Modify: `backend/src/main/java/com/videosite/service/UserService.java`
- Modify: `backend/src/main/java/com/videosite/controller/AuthController.java`
- Create: `backend/src/main/java/com/videosite/dto/LoginResponse.java`

**Interfaces:**
- Produces: `POST /api/auth/login` 接收 `LoginRequest`，返回 `Result<LoginResponse>`
- `LoginResponse` 包含 `token`、`userId`、`username`

- [ ] **Step 1: 创建 LoginRequest DTO**

在 `backend/src/main/java/com/videosite/dto/LoginRequest.java` 创建：
- `@NotBlank String username`
- `@NotBlank String password`

- [ ] **Step 2: 创建 LoginResponse DTO**

在 `backend/src/main/java/com/videosite/dto/LoginResponse.java` 创建：
- `String token`
- `Long userId`
- `String username`

- [ ] **Step 3: 实现登录逻辑**

在 `UserService` 添加 `login(LoginRequest request) -> LoginResponse`：
- 根据用户名查询用户，不存在则抛出 `RuntimeException("用户不存在")`
- 使用 BCrypt 验证密码，不匹配则抛出 `RuntimeException("密码错误")`
- 调用 `JwtUtil.generateToken(userId, username)` 生成 token
- 返回 `LoginResponse`

- [ ] **Step 4: 添加登录接口到 AuthController**

```java
@PostMapping("/login")
public Result<LoginResponse> login(@RequestBody @Valid LoginRequest request) {
    return Result.success(userService.login(request));
}
```

- [ ] **Step 5: 验证登录接口**

使用 curl 测试：
```bash
curl -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{"username":"testuser","password":"123456"}'
```
Expected: 返回包含 JWT token 的 JSON

- [ ] **Step 6: Commit**

```bash
git add backend/src/main/java/com/videosite/service/UserService.java backend/src/main/java/com/videosite/controller/AuthController.java backend/src/main/java/com/videosite/dto/LoginRequest.java backend/src/main/java/com/videosite/dto/LoginResponse.java
git commit -m "feat: add user login endpoint with JWT"
```

---

### Task 6: 实现获取和更新用户信息接口

**Files:**
- Modify: `backend/src/main/java/com/videosite/controller/AuthController.java`（或新建 `UserController.java`）
- Create: `backend/src/main/java/com/videosite/dto/UserProfileRequest.java`

**Interfaces:**
- Produces: `GET /api/users/{id}` 返回 `Result<User>`（不含 password 字段）
- Produces: `PUT /api/users/profile` 接收 `UserProfileRequest`，返回 `Result<Void>`

- [ ] **Step 1: 实现获取用户信息**

创建 `UserController` 或扩展 `AuthController`：
```java
@GetMapping("/api/users/{id}")
public Result<User> getUserById(@PathVariable Long id) {
    User user = userService.getUserById(id);
    if (user == null) return Result.error("用户不存在");
    user.setPassword(null); // 不返回密码
    return Result.success(user);
}
```

- [ ] **Step 2: 实现更新用户资料**

在 `UserService` 添加 `updateProfile(Long userId, UserProfileRequest request)`：
- `UserProfileRequest` 包含 `email`、`avatar`、`bio`（均可选）
- 根据 userId 更新数据库

- [ ] **Step 3: 验证接口**

使用 curl 测试获取和更新：
```bash
curl http://localhost:8080/api/users/1
curl -X PUT http://localhost:8080/api/users/profile -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d '{"bio":"Hello"}'
```
Expected: 获取返回用户信息（无 password），更新返回 success

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/ backend/src/main/java/com/videosite/service/UserService.java backend/src/main/java/com/videosite/dto/UserProfileRequest.java
git commit -m "feat: add get and update user profile endpoints"
```

---

### Task 7: 前端登录/注册页面

**Files:**
- Create: `frontend/src/views/Login.vue`
- Create: `frontend/src/views/Register.vue`
- Create: `frontend/src/stores/user.js`

**Interfaces:**
- Consumes: Chapter 1 的 `request` axios 实例
- Produces: `useUserStore` Pinia store，包含 `token`、`userId`、`username`、`login()`、`register()`、`logout()`、`isLoggedIn` getter

- [ ] **Step 1: 创建用户 store**

在 `frontend/src/stores/user.js` 创建 Pinia store：
- state: `token`, `userId`, `username`（从 localStorage 恢复）
- actions: `login(credentials)` 调用 `POST /api/auth/login`，存储 token；`register(data)` 调用 `POST /api/auth/register`；`logout()` 清除 token

- [ ] **Step 2: 创建登录页面**

在 `frontend/src/views/Login.vue` 创建：
- 使用 Element Plus 表单组件
- 字段：用户名、密码
- 提交时调用 `userStore.login()`，成功后跳转到首页

- [ ] **Step 3: 创建注册页面**

在 `frontend/src/views/Register.vue` 创建：
- 字段：用户名、密码、确认密码、邮箱（可选）
- 提交时调用 `userStore.register()`，成功后跳转到登录页

- [ ] **Step 4: 更新路由**

在 `frontend/src/router/index.js` 添加：
- `/login` → Login.vue
- `/register` → Register.vue
- 路由守卫：未登录访问需登录页面时跳转到 `/login`

- [ ] **Step 5: 验证页面**

Run: `cd frontend && npm run dev`
访问 `http://localhost:3000/login` 和 `http://localhost:3000/register`，页面正常显示，可以注册和登录

- [ ] **Step 6: Commit**

```bash
git add frontend/src/views/Login.vue frontend/src/views/Register.vue frontend/src/stores/user.js frontend/src/router/index.js
git commit -m "feat: add frontend login and register pages with user store"
```

---

### Task 8: 前端用户主页

**Files:**
- Create: `frontend/src/views/UserProfile.vue`
- Modify: `frontend/src/router/index.js`

**Interfaces:**
- Consumes: `GET /api/users/{id}`、`PUT /api/users/profile`
- Produces: 用户主页展示用户信息，可编辑个人资料

- [ ] **Step 1: 创建用户主页**

在 `frontend/src/views/UserProfile.vue` 创建：
- 从路由参数获取用户 id
- 调用 `GET /api/users/{id}` 获取用户信息并展示
- 已登录用户可编辑 avatar、bio 字段，调用 `PUT /api/users/profile`

- [ ] **Step 2: 添加路由**

在路由中添加 `/user/:id` → UserProfile.vue（需登录守卫）

- [ ] **Step 3: 验证页面**

访问 `http://localhost:3000/user/1`，页面展示用户信息

- [ ] **Step 4: Commit**

```bash
git add frontend/src/views/UserProfile.vue frontend/src/router/index.js
git commit -m "feat: add frontend user profile page"
```

---

## 自检

**Spec coverage:**
- ✅ 注册功能（Task 4）
- ✅ 登录功能（Task 5）
- ✅ 获取用户信息（Task 6）
- ✅ 更新用户资料（Task 6）
- ✅ 前端登录/注册页面（Task 7）
- ✅ 前端用户主页（Task 8）

**类型一致性检查：**
- `Result<T>` 使用一致
- `LoginResponse` 在 Task 5 定义，前端 store 使用一致
- 路由路径 `/api/auth/*` 前后端一致

**比例检查：**
- 8 个任务，每个聚焦一个可交付成果，长度适中
