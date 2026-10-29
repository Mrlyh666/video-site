# Chapter 5: 私信功能 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现用户间私信发送与接收，前端私信页面，轮询检查未读消息。

**Architecture:** 后端提供发送消息、获取聊天记录、获取未读消息数 API。前端私信页面展示对话列表和聊天窗口，每 5 秒轮询未读消息数。

**Tech Stack:** Spring Boot 3 + MyBatis Plus / Vue 3 + Element Plus + 轮询（setInterval）

**Spec:** docs/superpowers/specs/2026-10-29-video-site-design.md

## Global Constraints

- Java 17, Spring Boot 3.x, MySQL 8.x
- 私信需登录（JWT）
- 轮询间隔：5 秒
- 消息内容最大长度：1000 字符
- 统一返回格式 `Result<T>`

## Review Focus

1. **发送给自己** — 不允许给自己发私信
2. **消息内容为空** — 应返回错误
3. **未登录发送** — 应返回 401
4. **消息长度超限** — 超过 1000 字符应被拒绝

---

### Task 1: 创建 Message 实体和 Mapper

**Files:**
- Create: `backend/src/main/java/com/videosite/entity/Message.java`
- Create: `backend/src/main/java/com/videosite/mapper/MessageMapper.java`

**Interfaces:**
- Consumes: Chapter 2 的 `User` 实体
- Produces: `Message` 实体类，字段与 messages 表对应：`id`, `senderId`, `receiverId`, `content`, `isRead`, `createdAt`
- Produces: `MessageMapper extends BaseMapper<Message>`

- [ ] **Step 1: 创建 Message 实体**

在 `backend/src/main/java/com/videosite/entity/Message.java` 创建 `@TableName("messages")` 实体：
- 字段与表结构对应，`@TableId(type = IdType.AUTO)`
- 使用 Lombok `@Data`
- `@TableField(exist = false)` 标注 `senderName`、`receiverName`（关联查询用）

- [ ] **Step 2: 创建 MessageMapper**

在 `backend/src/main/java/com/videosite/mapper/MessageMapper.java` 创建 `interface MessageMapper extends BaseMapper<Message>`

- [ ] **Step 3: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 4: Commit**

```bash
git add backend/src/main/java/com/videosite/entity/Message.java backend/src/main/java/com/videosite/mapper/MessageMapper.java
git commit -m "feat: add Message entity and mapper"
```

---

### Task 2: 实现私信服务

**Files:**
- Create: `backend/src/main/java/com/videosite/service/MessageService.java`
- Create: `backend/src/main/java/com/videosite/dto/MessageRequest.java`
- Create: `backend/src/main/java/com/videosite/dto/ConversationResponse.java`

**Interfaces:**
- Consumes: `Message`, `MessageMapper`, `User`, `UserMapper`
- Produces: `sendMessage(Long senderId, MessageRequest request) -> Message`
- Produces: `getConversation(Long userId, Long otherUserId, int pageNum, int pageSize) -> Page<Message>`
- Produces: `getUnreadCount(Long userId) -> int`
- `MessageRequest` 包含 `@NotNull Long receiverId`、`@NotBlank @Size(max=1000) String content`

- [ ] **Step 1: 实现发送消息**

在 `MessageService` 创建：
```java
public Message sendMessage(Long senderId, MessageRequest request) {
    // 1. 验证 receiverId != senderId
    // 2. 验证接收者存在
    // 3. 创建 Message，isRead = 0
    // 4. 插入数据库
}
```

- [ ] **Step 2: 实现获取聊天记录**

在 `MessageService` 创建：
```java
public Page<Message> getConversation(Long userId, Long otherUserId, int pageNum, int pageSize) {
    // 查询 userId 和 otherUserId 之间的双向消息
    // 按时间正序排列
    // 分页返回
}
```

- [ ] **Step 3: 实现未读消息数**

在 `MessageService` 创建：
```java
public int getUnreadCount(Long userId) {
    // 查询 is_read = 0 且 receiver_id = userId 的消息数
}
```

- [ ] **Step 4: 验证编译**

Run: `cd backend && mvn compile`
Expected: 编译成功

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/videosite/service/MessageService.java backend/src/main/java/com/videosite/dto/MessageRequest.java backend/src/main/java/com/videosite/dto/ConversationResponse.java
git commit -m "feat: add message service with send, conversation, unread count"
```

---

### Task 3: 实现私信接口

**Files:**
- Create: `backend/src/main/java/com/videosite/controller/MessageController.java`

**Interfaces:**
- Consumes: `MessageService`, `Result<T>`
- Produces: `POST /api/messages` 发送私信，返回 `Result<Message>`
- Produces: `GET /api/messages/{userId}?pageNum=1&pageSize=20` 获取与某用户的聊天记录
- Produces: `GET /api/messages/unread` 获取未读消息数

- [ ] **Step 1: 创建 MessageController**

```java
@RestController
@RequestMapping("/api/messages")
public class MessageController {
    @PostMapping
    public Result<Message> send(@RequestBody @Valid MessageRequest request) {
        // 从 SecurityContext 获取当前用户 id
    }

    @GetMapping("/{userId}")
    public Result<Page<Message>> conversation(@PathVariable Long userId, ...) { ... }

    @GetMapping("/unread")
    public Result<Integer> unreadCount() {
        // 从 SecurityContext 获取当前用户 id
    }
}
```

- [ ] **Step 2: 验证接口**

Run: `cd backend && mvn spring-boot:run`
使用 curl 测试：
```bash
# 发送消息
curl -X POST http://localhost:8080/api/messages \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"receiverId":2,"content":"你好"}'

# 获取聊天记录
curl http://localhost:8080/api/messages/2 -H "Authorization: Bearer <token>"

# 获取未读数
curl http://localhost:8080/api/messages/unread -H "Authorization: Bearer <token>"
```
Expected: 三个接口均返回正确结果

- [ ] **Step 3: Commit**

```bash
git add backend/src/main/java/com/videosite/controller/MessageController.java
git commit -m "feat: add message endpoints"
```

---

### Task 4: 前端私信页面

**Files:**
- Create: `frontend/src/views/Messages.vue`
- Modify: `frontend/src/router/index.js`

**Interfaces:**
- Consumes: Chapter 2 的 `useUserStore`
- Consumes: Chapter 1 的 `request` axios 实例
- Produces: 私信页面，左侧对话列表，右侧聊天窗口

- [ ] **Step 1: 创建私信页面**

在 `frontend/src/views/Messages.vue` 创建：
- 布局：左侧对话列表，右侧聊天窗口（Element Plus 布局）
- 对话列表：展示与当前用户有消息往来的其他用户
- 聊天窗口：展示消息记录，支持发送新消息
- 轮询：`setInterval` 每 5 秒调用 `GET /api/messages/unread` 检查未读

- [ ] **Step 2: 添加路由**

在路由中添加 `/messages` → Messages.vue（需登录守卫）

- [ ] **Step 3: 验证私信页面**

访问 `http://localhost:3000/messages`，页面展示对话列表和聊天窗口，可以发送和接收消息

- [ ] **Step 4: Commit**

```bash
git add frontend/src/views/Messages.vue frontend/src/router/index.js
git commit -m "feat: add frontend messages page with polling"
```

---

## 自检

**Spec coverage:**
- ✅ Message 实体和 Mapper（Task 1）
- ✅ 私信服务（Task 2）
- ✅ 私信接口（Task 3）
- ✅ 前端私信页面（Task 4）

**类型一致性检查：**
- `MessageRequest`、`ConversationResponse` 定义清晰
- 接口路径 `/api/messages` 前后端一致
- 轮询间隔 5 秒一致

**比例检查：**
- 4 个任务，每个聚焦一个可交付成果，长度适中
