# API 接口文档

## 通用说明

- 所有接口前缀：`/api`
- 认证方式：JWT Token（`Authorization: Bearer <token>`）
- 响应格式：`{ code, message, data }`
- 分页参数：`pageNum`（页码，从1开始）、`pageSize`（每页数量）

---

## 健康检查

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| GET | `/api/health` | 健康检查 | 否 |

## 认证模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/auth/register` | 用户注册 | 否 |
| POST | `/api/auth/login` | 用户登录 | 否 |

## 视频模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| GET | `/api/videos` | 视频列表（支持 pageNum, pageSize, sortBy: latest/views/random） | 否 |
| GET | `/api/videos/search` | 搜索视频 | 否 |
| GET | `/api/videos/recommendations` | 推荐视频 | 否 |
| GET | `/api/videos/{id}` | 视频详情 | 否 |
| GET | `/api/videos/{id}/stream` | 视频流播放 | 否 |
| DELETE | `/api/videos/{id}` | 删除视频（自己的视频） | 是 |

## 用户模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| GET | `/api/users/{id}` | 用户详情 | 否 |
| GET | `/api/users/search` | 搜索用户 | 否 |
| GET | `/api/users/{id}/videos` | 用户上传的视频 | 否 |
| PUT | `/api/users/profile` | 更新个人资料 | 是 |
| POST | `/api/users/avatar` | 上传头像 | 是 |
| DELETE | `/api/users/{id}` | 注销账号 | 是 |

## 上传模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/upload/init` | 初始化分片上传 | 是 |
| GET | `/api/upload/verify` | 验证已上传分片 | 是 |
| POST | `/api/upload/chunk` | 上传分片 | 是 |
| POST | `/api/upload/merge` | 合并分片 | 是 |

## 弹幕模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/danmaku` | 发送弹幕 | 是 |
| GET | `/api/danmaku/video/{videoId}` | 获取视频弹幕列表 | 否 |
| GET | `/api/danmaku/online-stats` | 在线弹幕统计 | 否 |

## 评论模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/comments` | 发表评论 | 是 |
| GET | `/api/comments/video/{videoId}` | 获取视频评论 | 否 |

## 点赞模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/likes/{videoId}/toggle` | 切换点赞状态 | 是 |
| GET | `/api/likes/{videoId}` | 获取点赞状态 | 是 |

## 收藏模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/collects/{videoId}/toggle` | 切换收藏状态 | 是 |
| GET | `/api/collects/{videoId}` | 获取收藏状态 | 是 |
| GET | `/api/collects/groups` | 获取收藏分组列表 | 是 |
| GET | `/api/collects/groups/for-video/{videoId}` | 获取视频所在收藏分组 | 是 |
| POST | `/api/collects/groups` | 创建收藏分组 | 是 |
| DELETE | `/api/collects/groups/{groupId}` | 删除收藏分组 | 是 |
| GET | `/api/collects/group/{groupId}/videos` | 获取分组内视频 | 是 |
| GET | `/api/collects/users/{userId}/groups` | 获取用户收藏分组 | 否 |

## 关注模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/follows/{userId}/toggle` | 切换关注状态 | 是 |
| GET | `/api/follows/{userId}` | 获取关注状态 | 否 |
| GET | `/api/follows/{userId}/followers` | 获取粉丝列表 | 否 |
| GET | `/api/follows/{userId}/following` | 获取关注列表 | 否 |

## 合集模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/collections` | 创建合集 | 是 |
| DELETE | `/api/collections/{collectionId}` | 删除合集 | 是 |
| GET | `/api/collections/mine` | 我的合集列表 | 是 |
| GET | `/api/collections/users/{userId}` | 用户合集列表 | 否 |
| GET | `/api/collections/{collectionId}` | 合集详情 | 否 |
| GET | `/api/collections/{collectionId}/videos` | 合集内视频列表 | 否 |
| GET | `/api/collections/video/{videoId}` | 视频所在合集 | 否 |
| POST | `/api/collections/videos/{videoId}` | 添加视频到合集 | 是 |
| POST | `/api/collections/videos/{videoId}/move` | 移动视频到合集 | 是 |

## 私信模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/messages` | 发送私信 | 是 |
| GET | `/api/messages/{userId}` | 与某用户的聊天记录 | 是 |
| GET | `/api/messages/conversations` | 会话列表 | 是 |
| GET | `/api/messages/unread` | 未读私信计数 | 是 |
| PUT | `/api/messages/read/{userId}` | 标记会话已读 | 是 |
| DELETE | `/api/messages/{messageId}` | 删除单条私信 | 是 |
| DELETE | `/api/messages/conversation/{userId}` | 删除整个会话 | 是 |
| GET | `/api/messages/online/{userId}` | 用户在线状态 | 是 |

## 通知模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| GET | `/api/notifications` | 通知列表 | 是 |
| GET | `/api/notifications/unread` | 未读通知计数 | 是 |
| POST | `/api/notifications/{id}/read` | 标记通知已读 | 是 |
| POST | `/api/notifications/read-all` | 全部标记已读 | 是 |

## 管理后台模块

| 方法 | 路径 | 说明 | 认证 |
|---|---|---|---|
| POST | `/api/admin/login` | 管理员登录 | 否 |
| GET | `/api/admin/stats` | 统计数据 | 是 |
| GET | `/api/admin/users` | 用户列表（支持 keyword, isBanned, 分页） | 是 |
| PUT | `/api/admin/users/{id}/ban` | 封禁用户 | 是 |
| PUT | `/api/admin/users/{id}/unban` | 解封用户 | 是 |
| DELETE | `/api/admin/users/{id}` | 删除用户 | 是 |
| GET | `/api/admin/videos` | 视频列表（支持 keyword, uploaderKeyword, isHidden, sortBy, 分页） | 是 |
| GET | `/api/admin/videos/{id}` | 视频详情 | 是 |
| DELETE | `/api/admin/videos/{id}` | 删除视频 | 是 |
| PUT | `/api/admin/videos/{id}/hide` | 下架视频（含原因） | 是 |
| PUT | `/api/admin/videos/{id}/unhide` | 恢复视频 | 是 |
| GET | `/api/admin/comments` | 评论列表 | 是 |
| DELETE | `/api/admin/comments/{id}` | 删除评论 | 是 |

---

## WebSocket

| 路径 | 说明 |
|---|---|
| `/ws/chat` | 私信 WebSocket |
| `/ws/danmaku` | 弹幕 WebSocket |
| `/ws/notification` | 通知 WebSocket |
