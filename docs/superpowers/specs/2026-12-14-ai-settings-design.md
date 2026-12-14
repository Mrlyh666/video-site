# AI 设置管理页（管理端）设计

- 日期：2026-12-14
- 状态：待评审
- 相关章节：ch24（AI 能力）、ch25（AI 建议）、ch26（AI 审核辅助）

## 意图与动机

AI 的模型配置（chat / embed / rerank 三路）目前全部走环境变量：本地在 `application.yml`，线上在 `/opt/video-site/.env`。改一次配置要登服务器、改文件、重启后端。本设计在管理端新增一个「AI 设置」页，让管理员在页面上查看、修改、测试这些配置，**保存后即时生效，无需重启**。

## 目标 / 非目标 / 反目标

**目标**
1. 页面上可编辑三路 AI 能力（chat / embed / rerank）的 base-url、model、api-key、启用开关；
2. 可编辑全局项：连接/读取超时、建议标签白名单、建议缓存时长（chat max-tokens 属于 chat 卡片）；
3. 每路能力有「测试连接」按钮，保存前即可验证配置是否可用；
4. 保存后下一次调用即用新配置（缓存失效机制），不重启；
5. api-key 在页面上只显示掩码，接口永不返回完整 key。

**非目标（本期不做）**
- 调用量 / token 成本统计（留作后续章节）；
- 配置变更审计日志；
- 多实例一致性（本项目单实例部署）；
- embed 维度（dim）修改——见「约束」。

**反目标（宁可不做）**
- 不做「页面直接改 .env 文件」的方案（写文件 + 重启，既危险又不算热更新）；
- 不把完整 key 回显到任何接口响应或日志里。

## 约束

- **dim 与存量数据耦合**：`video_embeddings` 里已存 1024 维向量，改 dim 会让全部存量向量作废。因此 dim 在页面上**只读展示、不可编辑**。
- **密钥不进明文库**：api-key 用 AES-GCM 加密后入库。加密密钥优先取环境变量 `AI_CONFIG_ENC_KEY`；未设置时首次启动自动生成随机密钥写入 `ai.config.key-path`（默认 `data/ai-config.key`，日志提示建议改用环境变量）。**Docker 部署必须提供 `AI_CONFIG_ENC_KEY`**：compose WORKDIR 是 /app 且部署脚本每次重建容器，相对路径的密钥文件会随容器层丢失，导致库中密文全部不可解密——因此本次改动同步修改 `deploy/docker-compose.yml`（environment 增 `AI_CONFIG_ENC_KEY`）、`deploy/.env.example`、`docs/deployment.md`，并在服务器 `/opt/video-site/.env` 生成该密钥；`.gitignore` 增加 `backend/data/` 防止本地密钥文件误提交。
- **新依赖为零**：加密用 JDK 自带 `javax.crypto`（AES/GCM + PBKDF2），缓存用已有 Caffeine。
- 遵守仓库既有约定：`schema.sql` 与 `VideoSchemaMigration` 同步改；`/api/admin/**` 已被 SecurityConfig `hasRole("ADMIN")` 覆盖，无需额外安全接线；交付前 `verify.ps1` 全量验收 + curl 成功/失败路径 + 浏览器实测。
- 现状事实：三个客户端（ChatClient / EmbeddingClient / RerankClient）是 `AiConfig` 里 `@Value` 注入的不可变 Bean；调用方为 AiAuditService（chat+embed）、AiSuggestService（chat + suggest 配置）、VideoEmbeddingService（embed）。**RerankClient 目前无任何业务调用方**（HybridRanker 是纯 RRF，与它无关）——页面上该卡片保留并标注「暂无调用方（预留）」。

## 方案对比（如何建）

- **A. 配置进数据库 + 动态读取（已选）**：新增 `app_config` 键值表，`AiSettingsService` 带 Caffeine 缓存对外提供「当前生效配置」，写操作使缓存失效。客户端类保持不可变 POJO 不动，由 settings 服务按当前配置**构建并缓存客户端实例**，配置变更时重建。优点：真热更新、面试可讲（配置中心思路）；缺点：要动 AiConfig 与三个调用方的注入。
- **B. 页面编辑 .env + 重启**：实现最简，但写文件有安全风险、容器内路径耦合、且「方便」打了折扣。放弃。
- **C. Spring Cloud `@RefreshScope`**：引入新依赖，刷新语义仍是重启级，且与现有纯 Bean 装配风格不符。放弃。

## 已定的设计（按决定记录）

### 数据模型

新表 `app_config`（第 18 张表，`schema.sql` + `VideoSchemaMigration` 同步）：

```sql
CREATE TABLE IF NOT EXISTS app_config (
  config_key   VARCHAR(100) PRIMARY KEY,
  config_value TEXT         NOT NULL,
  is_secret    TINYINT      NOT NULL DEFAULT 0,  -- 1=已加密存储
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  updated_by   VARCHAR(50)  NOT NULL DEFAULT 'admin'
)
```

配置键（16 个）：

| 分组 | 键 | 默认（=现 yml/env 值） |
|---|---|---|
| chat | `ai.chat.enabled` / `base-url` / `api-key`(密) / `model` / `max-tokens` | true / 空 / 空 / Qwen/Qwen2.5-7B-Instruct / 512 |
| embed | `ai.embed.enabled` / `base-url` / `api-key`(密) / `model` / `dim` | true / 空 / 空 / text-embedding-v4 / 1024（只读） |
| rerank | `ai.rerank.enabled` / `base-url` / `api-key`(密) / `model` | true / 空 / 空 / BAAI/bge-reranker-v2-m3 |
| 全局 | `ai.connect-timeout-seconds` / `ai.read-timeout-seconds` | 5 / 30 |
| 全局 | `ai.suggest.tags` / `ai.suggest.cache-minutes` | 12 个标签 CSV / 30 |

### 生效语义

- **优先级：DB 行存在即生效（含空串），无行才回落 env/yml 默认**。启动时（ApplicationRunner）把「当时生效的 env 值」补种进**表中不存在的键**（密钥加密后入库），绝不改写已存在的行——之后页面即事实上的配置源。**清除 = 写入空串**（粘滞：不回落 env、重启后仍为空）；`enabled` 开关才是停用某路能力的正确方式。
- **可用判定**：`enabled && baseUrl 非空 && apiKey 非空`（与现有 `isEnabled()` 一致），页面上以「可用 / 不可用」徽标展示。

### 后端

- 新增 `service/ai/AiSettingsService`：
  - `get(key)` 带缓存（Caffeine，TTL 60s），`update(...)` 写库并 `invalidateAll()`；
  - `chatClient() / embeddingClient() / rerankClient() / transport()`：按当前配置构建**不可变客户端实例并缓存**，任何写操作后整体重建（客户端类零改动）；
  - `AiSuggestService` 的标签白名单与缓存时长改为每次调用时从 settings 读取（缓存实例按 TTL 值惰性重建）。
- `AiConfig` 仅保留 `HybridRanker`；三个客户端与 transport 的 Bean 移入 settings 服务构建。受影响测试（mock 注入改为 mock AiSettingsService）：AiSuggestServiceTest、AiAuditServiceTest、VideoEmbeddingServiceTest、AiAuditGoldenEvalTest、VideoServiceTest（VideoServiceTest.java:1070 也以 mock 客户端构造 AiAuditService）。
- 加密 `service/ai/SecretCipher`：AES-256-GCM，随机 12 字节 IV 前置存储；密钥优先取 env `AI_CONFIG_ENC_KEY`（PBKDF2 派生），否则自动生成到 `ai.config.key-path`（默认 `data/ai-config.key`）。
- 掩码规则：长度 ≥ 8 显示 `前3位****后4位`，否则 `****`。
- 新增 `controller/AiSettingsController`（`/api/admin/ai-settings`）：
  - `GET ``/`：返回三路能力 + 全局配置，secret 只返回 `apiKeyMasked`；
  - `PUT /{group}`：group ∈ chat / embed / rerank / global；**apiKey 为空 = 保持不变**，为 `-` = 清除（DB 存空串，粘滞、不回落 env）；校验失败返回业务错误（非法 URL、超时越界、标签超 50 个等）；
  - `POST /test`：body `{capability, baseUrl, model, apiKey?}`，apiKey 空则用已存值；发一次最小真实请求（chat 单条 1 token、embed 单文本、rerank 两文档），返回 `{ok, latencyMs, message}`；用临时客户端，不落库、不打印 key。
- 日志纪律：任何日志不输出完整 key；测试连接的异常信息截断至 300 字符（沿用 `abbreviate` 风格）。

### 前端

- 新页 `views/admin/AiSettings.vue`（复用 AdminAuditRules.vue 的卡片/表单风格），路由 `/admin/ai-settings`，`AdminLayout.vue` 菜单项「AI 设置」排在「审核规则」之后。
- 布局：顶部三路能力可用状态徽标；四张卡片（chat / embed / rerank / 全局），每张独立「保存」与（能力卡片）「测试连接」；chat 卡含 max-tokens，全局卡只有超时 + suggest 两项；key 输入框 type=password、placeholder「留空保持不变」，清除按钮提示「清除后不再使用该密钥（不会回落到环境变量）」；embed 卡片 dim 只读展示并注明原因；rerank 卡片标注「暂无调用方（预留）」。
- `api/admin.js` 增加 `getAiSettings / updateAiSettingGroup / testAiSetting`。

### 校验规则（前后端一致）

baseUrl 必须 http(s):// 开头且 ≤300 字符；model ≤100；apiKey ≤200；超时 1–60s；maxTokens 64–4096；suggest 标签 ≤50 个且每个 ≤20 字（字长与 ch27 一致；≤50 是 prompt 预算的独立上限）；缓存时长 1–1440 分钟。

## 留给实现者

- 测试清单：SecretCipher 往返/篡改失败、AiSettingsService 优先级与缓存失效、PUT 空 key 保持语义、GET 永不泄露全文、非管理员 403、test 接口失败路径；全量 `verify.ps1`。
- curl 实测：成功保存 + 三条失败路径（非法 URL、超时越界、非管理员）。
- 浏览器实测：改 model → 上传页建议立即变化；错误 key 测试连接返回失败；掩码显示。
- 部署同步：`deploy/docker-compose.yml` environment 增 `AI_CONFIG_ENC_KEY`、`deploy/.env.example`、`docs/deployment.md`、服务器 `/opt/video-site/.env` 生成密钥；`.gitignore` 增 `backend/data/`。
- 文档同步：api.md（3 个接口）、architecture.md（新服务与表）、data-model.md（app_config，18 张表）、pitfalls.md（key 掩码/加密/密钥持久化条目）、dev-notes/ch28.md、AGENTS.md 章节索引。

## 待人工确认

无（关键取舍已在会话中由用户选定：方案 A + key 可写不可读）。
