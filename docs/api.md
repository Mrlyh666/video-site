# 接口清单（API）

> 全部接口前缀 `/api`。统一返回 `Result<T> { code, message, data }`，成功 `code=200`。
> 权限列：**匿名** = SecurityConfig permitAll；**登录** = 需要 `Authorization: Bearer <userToken>`；**管理员** = 需要 `Bearer <adminToken>`（JWT 里 role=ADMIN）。
> 注意：部分 GET 匿名接口带 token 时返回个性化数据（如详情里的 `liked/collected/followed`）。
> 参数名以代码为准：分页是 **`pageNum` / `pageSize`**（不是 page/size）。

## 认证 `AuthController` `/api/auth`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/auth/register` | 匿名 | 注册（username/password，BCrypt 存储） |
| POST | `/api/auth/login` | 匿名 | 登录，返回 `{token, user}`；被封禁账号拒绝登录 |

## 视频 `VideoController` `/api/videos`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/videos` | 匿名 | 视频列表分页 `pageNum/pageSize`；可选 `tag=<标签名>` 按标签筛选（ch27，参数化子查询 `id IN (SELECT video_id FROM video_tags WHERE name = ?)`）；返回项含 `tags[]` |
| GET | `/api/videos/search` | 匿名 | 关键词搜索 `keyword`（必填，>100 字符返回 400）/ `sortBy=relevance\|latest\|views`（白名单，非法值 400）/ 分页；LIKE 已转义；关键词高亮由前端做 |
| GET | `/api/videos/recommendations` | 匿名 | 推荐列表（Caffeine 缓存，按热度/时间混合） |
| GET | `/api/videos/{id}` | 匿名 | 详情；作者本人可看到自己未通过审核的（带 `reviewStatus/reviewReason/isHidden/hideReason`）；非作者看不到未审核/已隐藏；ch29 起响应带 `visibility`，非作者访问 PRIVATE 视频同样返回「视频不存在」 |
| GET | `/api/videos/{id}/stream` | 匿名 | 视频流（支持 Range 206）；未审核/已下架视频仅凭 `?ticket=` 放行（作者/管理员预览用）；PRIVATE 视频不走裸流入口，预览一律凭 ticket（ch29） |
| POST | `/api/videos/{id}/preview-ticket` | 登录 | 作者为自己的未审核/已下架视频申请预览 ticket（5 分钟，一次性） |
| POST | `/api/videos/{id}/resubmit` | 登录 | 作者对已驳回视频重新提交审核 → PENDING |
| POST | `/api/videos/{id}/visibility` | 登录（**仅视频作者**） | 切换可见性 PUBLIC ↔ PRIVATE（ch29）。body `{"visibility":"PUBLIC"\|"PRIVATE"}`。转公开要求 `review_status=APPROVED` 且未下架，否则报「审核通过后才能公开」/「已下架视频不能公开」；转私密会自动移出所在合集；两个方向都清推荐缓存。非作者与不存在的视频同回「视频不存在」（防探测） |
| POST | `/api/videos/ai-suggest` | 登录 | 上传页 AI 建议：body `{title(必填≤100), description(≤2000)}` → `{suggestedTags[], suggestedDescription, available}`；AI 未配置/超时/限流时 `available=false` 走降级，不阻断上传；只建议不落库（ch25） |
| DELETE | `/api/videos/{id}` | 登录 | 作者删除自己的视频（软删 `is_deleted=1`） |
| GET | `/api/videos/tags/{videoId}` | 匿名 | 某视频的标签名列表 `["前端","算法"]`（ch27） |
| POST | `/api/videos/tags/{videoId}` | 登录 | **仅视频作者**；body `{tags:["前端","算法"]}`，覆盖式保存（空数组=清空）；上限 10 个、名字 ≤20 字，超限返回错误消息；失败时**不改动**已有标签（先校验后删写） |

## 标签栏 `TagController` `/api/tags`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/tags` | 匿名 | 首页标签栏：默认标签（`sortBy=latest\|views`）+ 全站视频标签名（去重、按首次出现顺序）；**没有全局标签字典表，所以不提供增删改**（ch27） |

## 上传 `UploadController` `/api/upload`（全部登录）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/upload/init` | 初始化上传（fileMD5+fileName+fileSize+title+description，可选 collectionId、可选 `visibility`（ch29，非法/缺省回落 PUBLIC））；命中秒传直接返回 videoId |
| GET | `/api/upload/verify?uploadId=` | 返回已传分片/缺失分片 |
| POST | `/api/upload/chunk` | 上传单个分片（multipart：uploadId/chunkIndex/chunk） |
| POST | `/api/upload/merge` | 合并分片，创建视频（PENDING），异步生成缩略图/时长；可选 `visibility`（ch29，取上传任务里的值，非法/缺省回落 PUBLIC） |

## 评论 `CommentController` `/api/comments`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/comments` | 登录 | 发表评论（videoId/content）；视频未通过审核或已下架拒绝 |
| GET | `/api/comments/video/{videoId}` | 匿名 | 某视频的评论列表 |

## 弹幕 `DanmakuController` `/api/danmaku`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/danmaku` | 登录 | 发送弹幕（videoId/content/timeOffset/type/color）；未审核/下架拒绝 |
| GET | `/api/danmaku/video/{videoId}` | 匿名 | 某视频的弹幕列表（按 timeOffset 排序） |
| GET | `/api/danmaku/online-stats` | 匿名 | 在线人数统计 |

## 点赞 `LikeController` `/api/likes`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/likes/{videoId}/toggle` | 登录 | 点赞/取消，返回新状态与计数；触发通知 |
| GET | `/api/likes/{videoId}` | 登录 | 当前用户是否已赞 + 总赞数 |

## 收藏 `CollectController` `/api/collects`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/collects/{videoId}/toggle` | 登录 | 收藏/取消（默认收藏夹） |
| GET | `/api/collects/{videoId}` | 登录 | 是否已收藏 |
| GET | `/api/collects/groups` | 登录 | 我的收藏夹列表 |
| GET | `/api/collects/groups/for-video/{videoId}` | 登录 | 某视频在我哪些收藏夹里 |
| POST | `/api/collects/groups` | 登录 | 新建收藏夹 |
| DELETE | `/api/collects/groups/{groupId}` | 登录 | 删除收藏夹 |
| GET | `/api/collects/group/{groupId}/videos` | 匿名 | 收藏夹内容 |
| GET | `/api/collects/users/{userId}/groups` | 匿名 | 某用户的收藏夹 |

## 关注 `FollowController` `/api/follows`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/follows/{userId}/toggle` | 登录 | 关注/取关；触发通知 |
| GET | `/api/follows/{userId}` | 匿名 | 是否已关注 + 粉丝数 |
| GET | `/api/follows/{userId}/followers` | 匿名 | 粉丝列表 |
| GET | `/api/follows/{userId}/following` | 匿名 | 关注列表 |

## 私信 `MessageController` `/api/messages`（全部登录）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/messages` | 发送私信（receiverId/content），落库 + WS `chat` 推送 |
| GET | `/api/messages/{userId}` | 与某人的会话记录 |
| GET | `/api/messages/conversations` | 会话列表（含最后一条/未读数） |
| GET | `/api/messages/unread` | 全部未读数（`unread_{userId}` WS 推送同值） |
| PUT | `/api/messages/read/{userId}` | 标记与某人的消息已读 |
| DELETE | `/api/messages/{messageId}` | 删除单条（接收者删除即已读） |
| DELETE | `/api/messages/conversation/{userId}` | 删除整个会话 |
| GET | `/api/messages/online/{userId}` | 对方是否在线 |

## 通知 `NotificationController` `/api/notifications`（全部登录）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/notifications` | 通知列表（分页） |
| GET | `/api/notifications/unread` | 未读数 |
| POST | `/api/notifications/{id}/read` | 单条已读 |
| POST | `/api/notifications/read-all` | 全部已读 |

## 合集 `CollectionController` `/api/collections`（全部登录）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/collections` | 新建合集 |
| PUT | `/api/collections/{collectionId}` | 编辑自己的合集（名称 ≤100，简介 ≤2000，可为空=不改） |
| DELETE | `/api/collections/{collectionId}` | 删除自己的合集 |
| GET | `/api/collections/mine` | 我的合集 |
| GET | `/api/collections/users/{userId}` | 某用户的公开合集 |
| GET | `/api/collections/{collectionId}` | 合集详情 |
| GET | `/api/collections/{collectionId}/videos` | 合集内视频（按加入顺序） |
| GET | `/api/collections/video/{videoId}` | 视频所属合集 |
| POST | `/api/collections/videos/{videoId}` | 加入合集（单归属，会从原合集移出） |
| POST | `/api/collections/videos/{videoId}/move` | 在合集间移动 |

## 用户 `UserController` `/api/users`

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/users/{id}` | 匿名 | 用户主页信息（isBanned 时附带 `banLeft` 剩余秒数） |
| GET | `/api/users/search?keyword=` | 匿名 | 用户搜索（keyword 必填，>100 字符 400） |
| GET | `/api/users/{id}/videos?pageNum&pageSize&visibility=` | 匿名 | 某用户投稿；作者本人可见自己的待审核/已驳回（带状态字段）；作者传 `visibility=PRIVATE` 只返回私密视频（主页「私密」标签页），非作者传该参数被忽略（防探测） |
| PUT | `/api/users/profile` | 登录 | 改昵称/简介 |
| POST | `/api/users/avatar` | 登录 | 上传头像（multipart） |
| DELETE | `/api/users/{id}` | 登录 | 删除账号（仅本人或管理员） |

## 管理端 `AdminController` `/api/admin`（除 login 外全部管理员）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/admin/login` | 匿名；管理员登录（admins 表），返回 `adminToken` |
| GET | `/api/admin/stats` | 平台统计 |
| GET | `/api/admin/users` | 用户列表（分页 + keyword） |
| PUT | `/api/admin/users/{id}/ban` | 封禁：隐藏其全部视频/评论/弹幕（hidden_by=BAN），断开 WS |
| PUT | `/api/admin/users/{id}/unban` | 解封：只恢复 BAN 来源的内容 |
| DELETE | `/api/admin/users/{id}` | 删除用户（硬删，级联清理） |
| GET | `/api/admin/videos` | 视频列表（reviewStatus 过滤 ← 待审核队列数据源）；返回 `Video` 实体，含 `reviewHint`（AI 提示 JSON 字符串，可能为 null） |
| GET | `/api/admin/videos/{id}` | 视频详情（含审核痕迹/审核人、`reviewHint`） |
| POST | `/api/admin/videos/{id}/ai-audit` | **重新分析 AI 审核提示**：在请求线程内同步跑一次分析、落 `videos.review_hint` 并返回最新 hint（`riskLevel/suggestion/reasons/ruleRefs/contentHash/rulesVersion/model/at/elapsedMs/degraded/degradedReason`）。单次耗时数秒~十几秒（前端单独 60s 超时）；AI 未配置/超时/返回不可解析时**不报错**，返回 `degraded=true` 的提示；视频不存在 → `{"code":500,"message":"视频不存在"}`；同视频已有分析在跑 → 返回已存提示或 `degradedReason="in-flight"`。权限：管理员 |
| GET | `/api/admin/audit-rules` | 审核规则库全量（**含停用**，按 id 升序）；权限：管理员 |
| POST | `/api/admin/audit-rules` | 新增规则，body `{title(必填 ≤100 字), content(必填 ≤2000 字), category(≤32 字，默认 general)}`；默认启用。启用规则上限 30 条，超限 `{"code":500,"message":"启用规则不能超过 30 条，请先停用其它规则"}` |
| PUT | `/api/admin/audit-rules/{id}` | 编辑规则标题/正文/分类（**不改启用状态**）；不存在 → `{"code":500,"message":"规则不存在"}` |
| PUT | `/api/admin/audit-rules/{id}/enabled?enabled=true\|false` | 启用/停用规则；缺 `enabled` 参数 → `{"code":500,"message":"enabled 不能为空"}`；启用方向同样校验 30 条上限 |
| DELETE | `/api/admin/audit-rules/{id}` | 删除规则 |
| POST | `/api/admin/videos/{id}/preview-ticket` | 管理员预览任意视频的 ticket |
| PUT | `/api/admin/videos/{id}/approve` | 审核通过 → APPROVED + 通知作者 |
| PUT | `/api/admin/videos/approve-batch` | 批量通过（body: videoIds） |
| PUT | `/api/admin/videos/{id}/reject` | 驳回（body: reason 必填）→ REJECTED + 通知作者带原因 |
| PUT | `/api/admin/videos/{id}/hide` | 下架（hidden_by=ADMIN，body: reason）→ 通知作者 |
| PUT | `/api/admin/videos/{id}/unhide` | 上架；`hidden_by=BAN` 时拒绝 |
| DELETE | `/api/admin/videos/{id}` | 硬删除视频（连文件） |
| GET | `/api/admin/comments` | 评论列表（分页） |
| DELETE | `/api/admin/comments/{id}` | 删除评论 |

## AI 设置 `AiSettingsController` `/api/admin/ai-settings`（全部管理员，ch28）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/admin/ai-settings` | 三路能力 + 全局参数：`chat/embed/rerank` 各含 `available/enabled/baseUrl/model/apiKeyMasked`（chat 另有 `maxTokens`，embed 另有 `dim`）；`global` 含 `connectTimeoutSeconds/readTimeoutSeconds/suggestTags[]/suggestCacheMinutes`。**api-key 只回掩码**（≥8 位 `前3****后4`，否则 `****`），任何情况下不回全文 |
| PUT | `/api/admin/ai-settings/{group}` | 分组保存，`group ∈ chat/embed/rerank/global`；body 传该组要改的字段（能力组：`enabled/baseUrl/model/apiKey` + chat 的 `maxTokens`；全局组：`connectTimeoutSeconds/readTimeoutSeconds/suggestTags/suggestCacheMinutes`）。**校验全部通过才写库**（一条失败整体不写）。apiKey 语义：`null/""`=保持不变、`"-"`=清除（库里写空串，粘滞：不回落 env、重启补种也不恢复）、其它=新密钥（AES-GCM 加密入库）。成功返回最新视图；校验失败 → `{"code":500,"message":"..."}`（如 `未知的配置分组：bad`、`baseUrl 必须以 http:// 或 https:// 开头`、`maxTokens 必须在 64–4096 之间`） |
| POST | `/api/admin/ai-settings/test` | 测试连接：body `{capability, baseUrl, model, apiKey}`（apiKey 空 = 用已存值，页面只有掩码拿不到明文）；发一次最小真实请求（chat 补全 maxTokens=8 / embed 单文本 / rerank 两文档，固定 10s 超时），返回 `{ok, latencyMs, message}`；失败如 `{"ok":false,"message":"AI 请求失败：…","latencyMs":268}`；**不落库**，临时客户端用完即弃 |

> 保存即生效：PUT 成功后客户端按版本号惰性重建，下一次 AI 请求就用新配置，**无需重启**（链路见 architecture.md §4.7）。

## 健康检查

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/health` | 匿名 | 健康检查（部署后验收用） |

## 错误约定

| 场景 | HTTP | body |
|---|---|---|
| 未登录 / token 过期 | 401 | `{"code":401,"message":"未登录或登录已过期"}` |
| 无权限（非管理员访问 /api/admin/**） | 403 | `{"code":403,"message":"无权限访问"}` |
| 被封禁用户调受保护接口 | 403 | `{"code":403,"message":"账号已被封禁"}` |
| 资源不存在 | 404 | `{"code":404,"message":"..."}` |
| 业务参数错误（IllegalArgumentException） | 200 | `{"code":500,"message":"..."}`（GlobalExceptionHandler 统一兜底，注意 code 仍是 500） |
| 服务器异常 | 500 | `{"code":500,"message":"服务器内部错误"}` |

> 已知坑：`GET /api/users/me` 这类路径会被 `/api/users/{id}` 匹配，`id="me"` 类型转换失败 → 500。没有 `/me` 接口，用登录返回的 user 或 `/api/users/{id}`。

## WebSocket

| 端点 | 说明 |
|---|---|
| `ws://host/ws?userId=<id>` | 握手校验 userId（存在且未封禁）；消息 `{type, data}`：`danmaku` / `chat` / `notification`；下行还有 `unread_{userId}`（私信未读数） |
