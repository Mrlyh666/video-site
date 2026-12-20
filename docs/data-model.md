# 数据模型

> 库 `video_site`，18 张表，DDL 以 `backend/src/main/resources/schema.sql` 为准。（ch27 加 `video_tags` 时计数漏更新为 17，ch28 一并修正）
> **改结构时必须同时改 `schema.sql` 和 `config/VideoSchemaMigration.java`**（无 Flyway，已有库靠启动迁移）。

## 关系总览

```
users 1───N videos         (videos.uploader_id, FK)
users 1───N messages       (sender_id / receiver_id)
users 1───N comments       (comments.user_id)
users 1───N danmaku        (danmaku.user_id)
users 1───N follows        (follower_id / followee_id, 唯一对)
users 1───N collect_groups 1───N video_collects
users 1───N collections    1───N video_collections (视频单归属)
users 1───N video_uploads  (upload_id 唯一；video_id 指回 videos)
videos 1───N comments / danmaku / video_likes / video_collects / video_collections / notifications
videos 1───N video_tags     (video_id, name, sort_order；唯一约束 video_id+name，ch27)
videos 1───1 video_embeddings  (视频向量，ch24；AI 搜索用)
audit_rules                   (独立表，无外键，AI 审核规则库，ch26)
app_config                    (独立表，无外键，AI 设置键值配置，ch28)
admins（独立表，无外键）
```

## 表与关键字段

### users
| 字段 | 说明 |
|---|---|
| id | 主键 |
| username | 唯一 |
| password | BCrypt 哈希 |
| email | 唯一 |
| avatar | 头像 URL（`/avatars/xxx`，可空） |
| bio | 个人简介 |
| is_banned | 0 正常 / 1 封禁（JWT 过滤器每个请求检查，Caffeine 30s 缓存） |
| created_at / updated_at | 自动时间戳 |

> "解封剩余时间" `banLeft` 不是库字段：`UserService` 按封禁时间窗计算后返回给前端。

### admins
`id / username / password / created_at / updated_at`。管理员独立账号体系，登录发 `admin_token`（JWT role=ADMIN）。

### videos
| 字段 | 说明 |
|---|---|
| title / description | 标题、简介 |
| filename / url | 存储文件名、可访问 URL（`/videos/{id}/xxx.mp4`） |
| thumbnail | 缩略图路径（JCodec 异步生成，可能为空） |
| uploader_id | FK → users |
| views / likes | 播放数 / 点赞数（冗余计数，点赞在 `video_likes`） |
| duration | 秒（JCodec 探测，可空） |
| file_size | 字节 |
| is_deleted | 0 / 1 软删（作者删除） |
| is_hidden | 0 可见 / 1 已下架（管理员下架或作者封禁） |
| hide_reason | 下架原因（上架/解封后清空） |
| hidden_by | `ADMIN` 手动下架 / `BAN` 因作者封禁；**解封只恢复 BAN 来源** |
| review_status | `PENDING` 待审核 / `APPROVED` 已通过 / `REJECTED` 已驳回（历史数据回填 APPROVED；NULL 视同公开） |
| review_reason | 驳回原因 |
| reviewer_id / reviewed_at | 审核人、审核时间（审核痕迹） |
| review_hint | **ch26 旁挂列**：AI 审核提示 JSON（TEXT，可空）。`riskLevel/suggestion/reasons/ruleRefs/contentHash/rulesVersion/model/at/elapsedMs/degraded/degradedReason`；`degraded=true` 时 `riskLevel=null`。**不参与审核状态流转**，只在管理端透出（公开接口不返回） |
| visibility | **ch29 可见性**：`PUBLIC` 公开 / `PRIVATE` 仅作者可见。`VARCHAR(16) NOT NULL DEFAULT 'PUBLIC'`；完整公开谓词 = 审核公开 AND 未下架 AND `visibility='PUBLIC'`。作者 `POST /api/videos/{id}/visibility` 切换；转私密时自动删除 `video_collections` 关联 |

索引：`created_at`、`views`、`likes`、`duration`（首页四种排序）、`review_status`（待审核队列）。

### messages
`id / sender_id / receiver_id / content / is_read / created_at`。会话未读在 `MessageService` 里实时统计；接收者删除消息视为已读。

### comments
`id / video_id (FK CASCADE) / user_id / content / hidden_by_ban / created_at`。
`hidden_by_ban=1` 表示因作者封禁而隐藏（不删除），解封后自动恢复。

### danmaku
`id / video_id (FK CASCADE) / user_id / content ≤500 / time_offset 毫秒 / type(scroll|top|bottom) / color / hidden_by_ban / created_at`。

### video_likes
`id / video_id / user_id / created_at`，`UNIQUE(video_id,user_id)` 防重复点赞。

### collect_groups / video_collects
- `collect_groups`：`id / user_id / name / created_at`（用户自建收藏夹）。
- `video_collects`：`id / video_id / user_id / collect_group_id / created_at`，`UNIQUE(video_id,user_id,collect_group_id)`。

### follows
`id / follower_id / followee_id / created_at`，`UNIQUE(follower_id,followee_id)`。

### notifications
`id / receiver_id / actor_id(可空) / type / video_id(可空) / content / is_read / created_at`。
`type`：`like / collect / follow / comment / video_hidden / video_approved / video_rejected`。
索引 `(receiver_id,is_read)`、`(receiver_id,created_at)`。在线时经 WS `notification` 推送，离线存库。
**字段名是 receiver_id，不是 user_id**（写 SQL 时最容易错）。

### collections / video_collections
- `collections`：`id / user_id / name / description / created_at`（UP 主自建合集）。
- `video_collections`：`id / video_id / collection_id`，`UNIQUE(video_id)` —— **视频单归属**，加入新合集会从旧合集移出。

### video_uploads（分片上传状态）
| 字段 | 说明 |
|---|---|
| upload_id | 唯一标识（init 生成） |
| user_id / file_md5 / file_name / file_size | 任务信息（秒传按 `user_id+file_md5+MERGED` 命中） |
| chunk_size / total_chunks | 分片参数（1–50MB / 总分片数） |
| title / description / collection_id | 视频元数据 |
| tags | init 时选的标签（JSON 数组字符串，TEXT 可空），merge 时一并写入 `video_tags`（ch27） |
| visibility | **ch29 可见性**：init 时选择（可空，非法/缺省由 Java 兜底为 PUBLIC），merge 时写入 videos.visibility。`VARCHAR(16) NOT NULL` 无 DB 默认值 |
| status | `UPLOADING` / `MERGED` |
| video_id | 合并成功后指向 videos.id |

索引 `(user_id,file_md5)`、`(status)`。

### video_tags（视频标签，ch27）
| 字段 | 说明 |
|---|---|
| id | 主键 |
| video_id | videos.id |
| name | 标签名（≤20 字，trim 后存；没有全局标签表，同名字符串即"同一个标签"） |
| sort_order | 展示顺序，保存时重排为 0..n-1（单视频上限 10 个） |
| created_at / updated_at | 创建/更新时间 |

唯一约束 `uk_video_tags_video_name(video_id, name)`（防重复），索引 `idx_video_tags_name(name)`（按标签名筛选首页列表用）。
写入时机：上传 merge → `finalizeVideo` 事务内；编辑标签 → `POST /api/videos/tags/{videoId}`（覆盖式，先校验后删写）。

### video_embeddings（视频向量，ch24）
| 字段 | 说明 |
|---|---|
| video_id | 主键 = videos.id（`ON DELETE CASCADE`） |
| model / dim | 生成该向量的模型名与维度（bge-m3 → 1024） |
| vec | JSON 数组形式的 float 向量（已归一化），不接向量库 |
| updated_at | 重新向量化时自动更新 |

### audit_rules（AI 审核规则库，ch26）
| 字段 | 说明 |
|---|---|
| id | 主键 |
| title | 规则短名（≤100 字），管理端列表与提示里展示 |
| content | 规则正文（喂给模型的原话，≤2000 字） |
| category | 分类，默认 `general`（medical/ad/originality/…） |
| enabled | 1 启用 / 0 停用；**只有启用的规则参与向量检索**，启用上限 30 条 |
| created_at / updated_at | `updated_at` 参与 `rulesVersion`（`启用数:最大id:最大updatedAt`）→ **必须由 MySQL 自动维护，代码里不要回写**（踩过：`updateById` 回写整行会让它不前进，见 pitfalls 8.3） |

迁移首次启动灌 12 条种子规则（按 `title` 判重，幂等），其中「正常技术教程」是白样本锚点。规则改动后需在管理端对具体视频点「重新分析」才会重算，旧提示靠 `rulesVersion` 自动失效。

### app_config（AI 设置键值配置，ch28）
| 字段 | 说明 |
|---|---|
| config_key | 主键，如 `ai.chat.model`（全部 18 个键见 `AiSettingsService.KEY_*` 常量） |
| config_value | TEXT；`is_secret=1` 时为 AES-GCM 密文（Base64，随机 12 字节 IV 前置存储） |
| is_secret | 1 = 密文（三个 api-key 键），0 = 明文 |
| updated_at | MySQL `ON UPDATE CURRENT_TIMESTAMP` 维护；代码回写时必须把实体时间戳置 null（同 audit_rules 的坑，见 pitfalls 8.3） |
| updated_by | `system`（启动补种）/ `admin`（页面保存） |

生效语义：**DB 行存在即生效（含空串），无行才回落 env/yml 默认**；启动补种只插缺失键、绝不改写已有行。清除 api-key = 写空串（粘滞，重启后仍为空）。读取带 60s Caffeine 缓存，写后失效并递增客户端版本号触发热重建（见 architecture.md §4.7）。

## 状态语义速查

| 需求 | 条件 |
|---|---|
| 公开可见的视频 | `is_deleted=0 AND is_hidden=0 AND (review_status='APPROVED' OR review_status IS NULL) AND visibility='PUBLIC'`（ch29 起加 visibility） |
| 作者可见自己的 | 上述 + 本人为 uploader（待审核/已驳回/已下架/PRIVATE 也能看到，ch29） |
| 待审核队列 | `review_status='PENDING'` |
| 公开评论/弹幕 | `hidden_by_ban=0`（且在公开视频下） |
| 可播放 | 公开视频直接放；否则需要 preview-ticket（作者/管理员） |
| AI 提示已生成 | `review_hint IS NOT NULL`（与审核状态无关；`degraded=true` 也算已生成，只是没有风险等级） |
| AI 提示可信 | `review_hint` 的 `contentHash` 与当前标题/简介重算一致、且 `rulesVersion` 与当前启用规则一致（否则视为过期，需重跑） |

## 迁移记录（VideoSchemaMigration，启动时幂等执行）

review_status / review_reason / reviewer_id / reviewed_at / is_deleted / is_hidden / hide_reason / hidden_by（videos）、hidden_by_ban（comments/danmaku）、is_banned（users）、collection_id（video_uploads）、以及首页排序 4 个索引 + `idx_videos_review`。

后续章节追加：`video_embeddings` 建表（ch24）、`videos.review_hint` 加列 + `audit_rules` 建表 + 12 条种子规则（ch26，按 title 判重幂等）、`video_tags` 建表 + `video_uploads.tags` 加列（ch27，`createVideoTagTableIfNotExists` / `addVideoUploadTagsColumnIfNotExists`）、`app_config` 建表（ch28，`createTableIfNotExists`）+ `AiSettingsInitializer` 启动补种 18 个键（只插缺失键，幂等）、`videos.visibility` + `video_uploads.visibility` 加列与存量回填 PUBLIC（ch29，`addVisibilityColumnIfNotExists` / `backfillVisibility`）。

> 验证迁移是否生效：看启动日志「数据库迁移完成/跳过：…」；查列：`SHOW COLUMNS FROM videos LIKE 'review%';`；ch26 另查 `SHOW COLUMNS FROM videos LIKE 'review_hint';`、`SELECT COUNT(*) FROM audit_rules;`（应为 12）；ch27 另查 `SHOW TABLES LIKE 'video_tags';`、`SHOW INDEX FROM video_tags;`、`SHOW COLUMNS FROM video_uploads LIKE 'tags';`；ch28 另查 `SELECT COUNT(*) FROM app_config;`（补种后应为 18）；ch29 另查 `SHOW COLUMNS FROM videos LIKE 'visibility';`、`SHOW COLUMNS FROM video_uploads LIKE 'visibility';`。

ch29 外观与偏好设置章（2026-12-19）：**纯前端实现，无表结构变更**——外观偏好存 localStorage，背景图存 IndexedDB，见下节。

## 前端本地存储（非数据库）

数据库之外的持久化都在浏览器本地，换浏览器/清缓存即失（纯前端设计的既定取舍）：

| 位置 | key / 库 | 内容 | 写入方 |
|---|---|---|---|
| localStorage | `appearance-settings` | 外观模型 JSON：`theme` / `accent` / `reduceMotion` / `background`（type/solid/gradient/imageId/blur/dim/scope）/ `layout`（sidebar/density）。逐字段白名单校验，非法值不写入 | `useAppearance.update()`（`utils/appearanceAttrs.js` 校验） |
| localStorage | `danmaku-settings` | 弹幕开关/透明度/速度/密度/颜色等播放偏好 | `useDanmakuSettings`（播放器与设置页共用，**不存副本**） |
| localStorage | `video-volume` | 音量/静音 | `useVideoVolume` |
| IndexedDB | 库 `appearance-bg`，store `images` | 背景图 Blob（压缩后长边 ≤1920px JPEG q0.82，单图 ≤20MB），主键 `bg_<ts36>_<rand>` | `utils/appearanceBg.js`；`appearance-settings.background.imageId` 指向它 |

另有登录态 `localStorage.token` / `admin_token`（见 architecture.md §4.1），不属于偏好数据。
