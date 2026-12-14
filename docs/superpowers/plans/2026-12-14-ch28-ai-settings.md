# AI 设置管理页（ch28）实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 管理端新增「AI 设置」页：三路 AI 能力（chat / embed / rerank）与全局参数在页面上查看、修改、测试连接，保存后即时生效不重启；api-key 只写不读（掩码展示、AES-GCM 加密入库）。

**Architecture:** 新增 `app_config` 键值表（第 18 张表）承载配置；`AiSettingsService` 做「DB 行存在即生效（含空串粘滞），无行回落 env 默认」的读取层 + 按版本号惰性重建不可变客户端（ChatClient/EmbeddingClient/RerankClient 类零改动）；三个调用方（AiAuditService / AiSuggestService / VideoEmbeddingService）从注入固定 Bean 改为向 settings 服务取客户端。

**Tech Stack:** Spring Boot 3.5 / MyBatis-Plus / Caffeine（已有依赖）/ JDK javax.crypto（AES-GCM + PBKDF2，零新依赖）/ Vue 3 + Element Plus。

**Spec:** [docs/superpowers/specs/2026-12-14-ai-settings-design.md](../specs/2026-12-14-ai-settings-design.md)（计划与 spec 冲突时以 spec 为准）

## Global Constraints

- 新依赖为零：加密只用 `javax.crypto`，缓存只用已有 Caffeine。
- `schema.sql` 与 `VideoSchemaMigration` 必须同步建 `app_config`（AGENTS.md §3）。
- api-key 掩码规则：长度 ≥ 8 → `前3位****后4位`，否则 `****`；任何接口响应、日志不得出现完整 key。
- `/api/admin/**` 已被 SecurityConfig `hasRole("ADMIN")` 覆盖，新控制器不需要额外安全接线。
- 客户端类（ChatClient / EmbeddingClient / RerankClient / AiTransport / JdkHttpTransport）**文件不动**。
- 每个任务完成即 commit；全部完成后跑 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1` 必须 `ALL CHECKS PASSED`。
- 路径均相对仓库根（Windows，PowerShell 环境）。

## Review Focus

1. **粘滞空串**：清除 key = DB 写空串；重启补种不得把它种回 env 值（补种只填表中不存在的键）。→ Task 2 测试 `update_clearKey_survivesSeed`。
2. **key 泄露**：GET 响应与日志只能出现掩码。→ Task 4 测试 `view_masksApiKey`（断言全文不出现在 JSON）。
3. **密文篡改**：密文被改一个字节必须解密失败，而不是返回垃圾。→ Task 1 测试。
4. **热更新**：保存后下一次调用必须用新配置（客户端 bundle 版本号失效）。→ Task 2 测试 `update_rebuildsClients`。
5. **suggest 白名单动态性**：改 `ai.suggest.tags` 后 AiSuggestService 立即用新名单（不再来自 @Value 固定字段）。→ Task 3 测试。

---

### Task 1: app_config 表 + AppConfig + SecretCipher

**Files:**
- Modify: `backend/src/main/resources/schema.sql`（文件末尾追加，仿 ch27 注释风格）
- Modify: `backend/src/main/java/com/videosite/config/VideoSchemaMigration.java`（加 `APP_CONFIG_DDL` 常量；`run()` 末尾（:93 `addVideoUploadTagsColumnIfNotExists();` 之后）加 `createTableIfNotExists("app_config", APP_CONFIG_DDL);`——通用方法已存在于 :89 用法处）
- Create: `backend/src/main/java/com/videosite/entity/AppConfig.java`
- Create: `backend/src/main/java/com/videosite/mapper/AppConfigMapper.java`
- Create: `backend/src/main/java/com/videosite/service/ai/SecretCipher.java`
- Test: `backend/src/test/java/com/videosite/service/ai/SecretCipherTest.java`

**Interfaces:**
- Produces: `AppConfig`（`@TableName("app_config")`，`@TableId(type = IdType.INPUT) String configKey`，`String configValue`，`Integer isSecret`，`LocalDateTime updatedAt`，`String updatedBy`）
- Produces: `AppConfigMapper extends BaseMapper<AppConfig>`（`@Mapper` 接口，仿 `VideoTagMapper`）
- Produces: `SecretCipher(String encrypt(String plainText), String decrypt(String cipherText))`——null/空入参返回 null；AES-256-GCM，12 字节随机 IV 前置，整串 Base64 存储

- [ ] **Step 1: 写失败测试 `SecretCipherTest`**

用例（纯 JUnit + @TempDir，不起 Spring）：
1. `encrypt_decrypt_roundtrip`：明文 `sk-abc123` → encrypt → decrypt 等于原文
2. `encrypt_null_returns_null`：encrypt(null)、encrypt("") 均返回 null
3. `tamper_fails`：密文翻转一个字符后 decrypt 抛异常（任意 RuntimeException）
4. `ciphertext_not_plain`：密文不含明文子串
5. `key_file_created`：用 `@TempDir` 传 `key-path`，构造两次 SecretCipher（同路径）→ 第二次仍能解密第一次的密文（密钥持久化生效）

- [ ] **Step 2: 跑测试确认失败**

Run: `cd backend; mvn -q -gs settings.xml test -Dtest=SecretCipherTest`（需 `$env:MYSQL_PASSWORD='1234'`）
Expected: 编译失败（SecretCipher 不存在）

- [ ] **Step 3: 实现**

- `SecretCipher`：构造器里备好 256 位 AES 密钥——`ai.config.enc-key`（env `AI_CONFIG_ENC_KEY`）非空时 `PBKDF2WithHmacSHA256`（固定盐 `videosite/ai-config/v1`，120_000 次迭代）派生；否则从 `ai.config.key-path`（默认 `data/ai-config.key`）加载 Base64 的 32 字节随机密钥，文件不存在则创建（父目录一并创建）。`encrypt`：新 AES/GCM/NoPadding，12 字节随机 IV，`iv||ciphertext` Base64。`decrypt`：拆 IV 解密；`AEADBadTagException` 等统一包成 `IllegalStateException("配置密文损坏或密钥不匹配")`。
- `AppConfig` / `AppConfigMapper`：按 Produces 签名。
- `schema.sql` 末尾追加（含 ch28 注释头）：
  `CREATE TABLE IF NOT EXISTS app_config (config_key VARCHAR(100) PRIMARY KEY, config_value TEXT NOT NULL, is_secret TINYINT NOT NULL DEFAULT 0, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, updated_by VARCHAR(50) NOT NULL DEFAULT 'admin') ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;`
- `VideoSchemaMigration`：`APP_CONFIG_DDL` 常量（同一份 DDL）+ `run()` 调 `createTableIfNotExists("app_config", APP_CONFIG_DDL)`。

- [ ] **Step 4: 跑测试确认通过**

Run: `mvn -q -gs settings.xml test -Dtest=SecretCipherTest`
Expected: PASS（5 个用例）

- [ ] **Step 5: Commit**

```powershell
git add -A; git commit -m "feat(ch28): app_config 表与配置密钥加密（AES-GCM）"
```

---

### Task 2: AiSettingsService（读取/写入/客户端构建/补种）

**Files:**
- Create: `backend/src/main/java/com/videosite/service/ai/AiSettingsService.java`
- Create: `backend/src/main/java/com/videosite/config/AiSettingsInitializer.java`
- Modify: `backend/src/main/resources/application.yml`（`ai:` 段（:40-61）末尾加 `config:` 两行：`enc-key: ${AI_CONFIG_ENC_KEY:}`、`key-path: ${AI_CONFIG_KEY_PATH:data/ai-config.key}`）
- Test: `backend/src/test/java/com/videosite/service/ai/AiSettingsServiceTest.java`

**Interfaces:**
- Consumes: Task 1 的 `AppConfigMapper`、`SecretCipher`
- Produces（Task 3/4 依赖的完整签名）:
  - `String get(String key)`——DB 行存在（`is_secret=1` 先 `decrypt`）用 DB 值，否则 env 默认
  - `boolean available(String capability)`——`enabled && baseUrl 非空 && apiKey 非空`，capability ∈ chat/embed/rerank
  - `String mask(String apiKey)`
  - `ChatClient chatClient()` / `EmbeddingClient embeddingClient()` / `RerankClient rerankClient()` / `AiTransport transport()` / `String chatModel()`
  - `void updateGroup(String group, AiSettingsUpdateRequest request)`（Task 4 的 DTO，本任务先建空壳或直接引用 Task 4 类型——**决定：本任务就创建 `dto/AiSettingsUpdateRequest.java`**，字段全可空：`Boolean enabled, String baseUrl, String model, String apiKey, Integer maxTokens, Integer connectTimeoutSeconds, Integer readTimeoutSeconds, List<String> suggestTags, Integer suggestCacheMinutes`）
  - `AiSettingsView view()`（`dto/AiSettingsView.java` 同步创建：嵌套静态类 `CapabilityView{available,enabled,baseUrl,model,apiKeyMasked,maxTokens,dim}` 与 `GlobalView{connectTimeoutSeconds,readTimeoutSeconds,suggestTags,suggestCacheMinutes}`，字段 `chat/embed/rerank/global`）
  - `void seedMissingKeys()`

18 个键常量：`public static final String KEY_CHAT_ENABLED = "ai.chat.enabled";` 等（chat: enabled/base-url/api-key/model/max-tokens；embed: enabled/base-url/api-key/model/dim；rerank: enabled/base-url/api-key/model；global: ai.connect-timeout-seconds / ai.read-timeout-seconds / ai.suggest.tags / ai.suggest.cache-minutes）。

- [ ] **Step 1: 写失败测试 `AiSettingsServiceTest`**

Mockito 单测：mock `AppConfigMapper`（`selectById` 返回 null 或构造的 AppConfig）+ 真实 `SecretCipher`（@TempDir key-path）。用例：
1. `dbRow_wins_overEnv`：DB 存 `ai.chat.model=qwen-test` → `get` 返回 `qwen-test`
2. `missingRow_fallsBackToEnv`：无行 → 返回构造器 @Value 注入的默认
3. `update_clearKey_survivesSeed`：先 updateGroup 写入 key，再 updateGroup(apiKey="-") 清除 → `seedMissingKeys()` 后（模拟重启）`get(api-key)` 仍为空串（**不是** env 默认）——实现「补种只填不存在的键」+「清除=写空串」
4. `update_keepKey_whenBlank`：updateGroup 时 apiKey=null → 库中旧值不变
5. `update_rebuildsClients`：updateGroup 改 baseUrl → `chatClient()` 返回新实例（旧引用 != 新引用）
6. `view_masksApiKey`：存入 `sk-1234567890abcd` → `view().chat.apiKeyMasked == "sk-****abcd"`（前3位）且 `view()` 序列化 JSON 不含全文
7. `update_rejectsBadUrl`：baseUrl=`ftp://x` → IllegalArgumentException
8. `update_rejectsBadGroup`：group=`nope` → IllegalArgumentException
9. `update_globalValidation`：超时 0 / 标签 51 个 / 缓存 0 分钟 → 各抛 IllegalArgumentException
10. `available_requiresEnabledAndConfigured`：enabled=0 或 key 空 → false

- [ ] **Step 2: 跑测试确认失败**

Run: `mvn -q -gs settings.xml test -Dtest=AiSettingsServiceTest`
Expected: 编译失败

- [ ] **Step 3: 实现**

- env 默认层：构造器 `@Value` 注入 18 个键的 env 默认（`${AI_CHAT_BASE_URL:}` 等，与 application.yml 现值一致；`ai.chat.model` 默认 `Qwen/Qwen2.5-7B-Instruct`）。
- 值缓存：`Cache<String, Optional<String>>`（Caffeine，expireAfterWrite 60s）；`updateGroup` 写库（selectById→insert 或 updateById，`is_secret` 按是否 apiKey 列）后 `invalidateAll()` + `version++`。
- 客户端 bundle：`volatile record Clients(long version, AiTransport t, ChatClient c, EmbeddingClient e, RerankClient r)`；访问时 version 不符则按当前配置重建（客户端构造器签名见 AiConfig.java:24-53 原样搬运）。
- `updateGroup` 校验（IllegalArgumentException 中文消息）：group 白名单；baseUrl http(s):// 且 ≤300；model ≤100；apiKey ≤200（null/""=保持，"-"=写空串）；chat maxTokens 64–4096；global 超时 1–60、标签 trim 去重去空 ≤50 个且每个 ≤20、缓存 1–1440。
- `seedMissingKeys()`：对 18 键逐个 `selectById==null` 才 insert（env 默认值，api-key 加密）。
- `AiSettingsInitializer implements CommandLineRunner`：仅调 `seedMissingKeys()`（schema.sql 先于所有 runner 建表，无顺序问题）。

- [ ] **Step 4: 跑测试确认通过**

Run: `mvn -q -gs settings.xml test -Dtest=AiSettingsServiceTest`
Expected: PASS（10 个用例）

- [ ] **Step 5: Commit**

```powershell
git add -A; git commit -m "feat(ch28): AiSettingsService 配置读取层与客户端热重建"
```

---

### Task 3: 调用方切换 + AiConfig 瘦身 + 既有测试修复

**Files:**
- Modify: `backend/src/main/java/com/videosite/config/AiConfig.java`（删 aiTransport/embeddingClient/rerankClient/chatClient 四个 @Bean（:24-53），只留 `hybridRanker()`）
- Modify: `backend/src/main/java/com/videosite/service/ai/AiAuditService.java`（构造器 :108 改为 `(AiSettingsService, AuditRuleMapper, VideoMapper, ObjectMapper)`；字段 chatClient/embeddingClient/chatModel 改为每次调用时从 settings 取）
- Modify: `backend/src/main/java/com/videosite/service/ai/AiSuggestService.java`（构造器 :44 改为 `(AiSettingsService, ObjectMapper)`；tags/cacheMinutes 每次调用读取，Caffeine 缓存按 TTL 惰性重建）
- Modify: `backend/src/main/java/com/videosite/service/ai/VideoEmbeddingService.java`（构造器 :30 改为 `(VideoEmbeddingMapper, AiSettingsService)`）
- Modify: `backend/src/test/java/com/videosite/service/ai/AiSuggestServiceTest.java`、`AiAuditServiceTest.java`、`AiAuditGoldenEvalTest.java`
- Modify: `backend/src/test/java/com/videosite/service/VideoServiceTest.java:1070`（`new AiAuditService(chatClient, embeddingClient, ...)` → mock AiSettingsService 返回 mock 客户端）

**Interfaces:**
- Consumes: Task 2 的 `AiSettingsService.chatClient()/embeddingClient()/chatModel()/suggestTags()/getInt(...)`
- Produces: 行为不变——所有现有测试语义保持（mock 注入点从客户端 Bean 换成 settings 服务）

- [ ] **Step 1: 改四个主类与五个测试文件**（本任务以「全量测试转绿」为验收，不新增测试；Review Focus #5 例外：`AiSuggestServiceTest` 加一条 `tagsChange_appliesImmediately`——改 settings 返回的名单后 suggest 立即用新名单）

- [ ] **Step 2: 全量后端测试**

Run: `cd backend; $env:MYSQL_PASSWORD='1234'; mvn -gs settings.xml test`
Expected: `Tests run: 311+, Failures: 0, Errors: 0, Skipped: 1`（Skipped=门控金标 `AiAuditGoldenEvalTest`，正常）

- [ ] **Step 3: Commit**

```powershell
git add -A; git commit -m "refactor(ch28): AI 客户端改由 AiSettingsService 动态构建，AiConfig 只留 HybridRanker"
```

---

### Task 4: AiSettingsController + 接口测试

**Files:**
- Create: `backend/src/main/java/com/videosite/controller/AiSettingsController.java`
- Create: `backend/src/main/java/com/videosite/dto/AiTestRequest.java`（`String capability, String baseUrl, String model, String apiKey`）
- Create: `backend/src/main/java/com/videosite/dto/AiTestResponse.java`（`boolean ok, long latencyMs, String message`）
- Test: `backend/src/test/java/com/videosite/controller/AiSettingsControllerTest.java`

**Interfaces:**
- Consumes: Task 2 `AiSettingsService.view()/updateGroup()/get()/chatClient()/embeddingClient()/rerankClient()/transport()`
- Produces（前端 Task 5 依赖）:
  - `GET /api/admin/ai-settings` → `Result<AiSettingsView>`（secret 只返回 apiKeyMasked）
  - `PUT /api/admin/ai-settings/{group}`（group ∈ chat/embed/rerank/global）→ `Result<AiSettingsView>`
  - `POST /api/admin/ai-settings/test` → `Result<AiTestResponse>`；body `AiTestRequest`，apiKey 空则用已存值；chat 发 `complete("你是连接测试助手","ping")`（临时客户端 maxTokens=8）、embed 发 `embed("ping")`、rerank 发 `rerank("ping", ["文档A","文档B"], 2)`；临时 transport 固定 10s 超时；异常 → `{ok:false, message:缩略300字符}`；**不落库、不打印 key**

- [ ] **Step 1: 写失败测试 `AiSettingsControllerTest`**（standalone MockMvc，仿 `AdminControllerAiAuditTest`）

用例：GET 返回 JSON 形状（`$.chat.apiKeyMasked` 存在、`$.chat.baseUrl` 存在）；PUT chat 带 apiKey 保存后返回 view；PUT 非法 group → code=500 业务错误；PUT 非法 baseUrl → 业务错误；POST test 缺 capability → 业务错误。

- [ ] **Step 2: 跑测试确认失败**（同前，编译失败）

- [ ] **Step 3: 实现控制器**（Result 包装、IllegalArgumentException 由 GlobalExceptionHandler 转业务错误——仓库既有约定，无需新异常处理）

- [ ] **Step 4: 跑测试确认通过 + 全量**

Run: `mvn -q -gs settings.xml test -Dtest=AiSettingsControllerTest`，然后全量 `mvn -gs settings.xml test`
Expected: PASS；全量 `Tests run: 316+, Failures: 0, Errors: 0, Skipped: 1`

- [ ] **Step 5: Commit**

```powershell
git add -A; git commit -m "feat(ch28): AI 设置管理接口（查看/分组保存/测试连接）"
```

---

### Task 5: 前端页面

**Files:**
- Create: `frontend/src/views/admin/AiSettings.vue`（以 `AdminAuditRules.vue` 为模板：el-card + 表单 + loading 态）
- Modify: `frontend/src/router/index.js`（:93-97 audit-rules children 后加 `{ path: 'ai-settings', name: 'AdminAiSettings', component: () => import('../views/admin/AiSettings.vue') }`）
- Modify: `frontend/src/components/AdminLayout.vue`（:49 navItems 后加 `{ path: '/admin/ai-settings', label: 'AI 设置' }`）
- Modify: `frontend/src/api/admin.js`（加 `getAiSettings()` / `updateAiSettingGroup(group, data)` / `testAiSetting(data)`，仿既有函数风格）

**Interfaces:**
- Consumes: Task 4 的三个接口与 `AiSettingsView` JSON 形状
- Produces: 页面（无页面级单测——仓库页面均无单测；`npm run build` 必须过）

- [ ] **Step 1: 实现页面**——顶部三路「可用/不可用」徽标（读 `available`）；四张卡片：chat（enabled 开关/baseUrl/model/apiKey/maxTokens）、embed（同上无 maxTokens，dim 只读 disabled + tooltip「改维度会使已存向量作废」）、rerank（同上 + el-alert「暂无调用方（预留）」）、全局（两个超时 + suggestTags 多选 allow-create + 缓存分钟）。apiKey 输入 type=password、placeholder「留空保持不变」；「清除」按钮 ElMessageBox.confirm 提示「清除后不再使用该密钥（不会回落到环境变量）」；每卡独立「保存」与「测试连接」（loading 态，结果用 el-alert 成功绿/失败红展示 message + latencyMs）。

- [ ] **Step 2: 前端验收**

Run: `cd frontend; npm run verify`（= test + build）
Expected: 68 tests 全过 + build 成功（页面被 build 编译，等效覆盖语法）

- [ ] **Step 3: Commit**

```powershell
git add -A; git commit -m "feat(ch28): 管理端 AI 设置页（四卡片 + 测试连接 + key 掩码）"
```

---

### Task 6: 部署链 + 文档 + 全量验收

**Files:**
- Modify: `deploy/docker-compose.yml`（backend environment（:22-27）加 `- AI_CONFIG_ENC_KEY=${AI_CONFIG_ENC_KEY}`）
- Modify: `deploy/.env.example`（加 `AI_CONFIG_ENC_KEY` 条目与说明：不设则密钥文件随容器丢失、库中密文不可解密）
- Modify: `docs/deployment.md`（环境变量表加一行 + 「改 AI 配置不再需要登服务器」说明）
- Modify: `.gitignore`（加 `backend/data/`——本地密钥文件不入库）
- Modify: `docs/api.md`（3 个接口）、`docs/architecture.md`（新服务 + app_config + 客户端动态构建）、`docs/data-model.md`（app_config，表计数 17→18）、`docs/pitfalls.md`（新条目：Docker 密钥持久化、清除=粘滞空串）
- Create: `dev-notes/ch28-ai-settings.md`（契约/设计/踩坑/遗留）
- Modify: `AGENTS.md`（章节索引 ch01–ch28）

- [ ] **Step 1: 改部署链与 .gitignore**

- [ ] **Step 2: 全量验收**

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`
Expected: `ALL CHECKS PASSED`，EXIT=0

- [ ] **Step 3: curl 实测**（先 `$env:MYSQL_PASSWORD='1234'` 起后端，或复用已跑实例）
  - 成功：`GET /api/admin/ai-settings`（管理员 token）返回四组；`PUT /api/admin/ai-settings/chat` 改 model → GET 立即反映（不重启）
  - 失败路径：PUT group=bad → 业务错误；PUT baseUrl=ftp:// → 业务错误；无 token → 401/403
  - key 断言：GET 响应全文不含已存 key

- [ ] **Step 4: 浏览器实测**：管理端登录 → AI 设置页四卡片渲染 → 改 chat model 保存 → 上传页「AI 建议」立即用新模型（或日志确认）；错误 key 点「测试连接」返回失败原因；掩码显示。

- [ ] **Step 5: 服务器上线（需用户确认后执行）**：`/opt/video-site/.env` 追加生成的 `AI_CONFIG_ENC_KEY`，`deploy/docker-compose.yml` 同步上去，重建后端容器，health 检查 + 管理页打开 AI 设置确认。

- [ ] **Step 6: 文档与提交**：写完所有文档 → `git add -A; git commit -m "docs(ch28): AI 设置页文档与部署链"` → push `atomgit master`。

---

## Self-Review

- **Spec coverage**：目标 1-5（编辑三路/全局、测试连接、热更新、掩码）→ Task 2/4/5；约束（dim 只读 → Task 5 tooltip；密钥部署链 → Task 6；零依赖 → Task 1；客户端类不动 → Global Constraints）；生效语义（补种/粘滞 → Task 2 测试 3）；Rerank 无调用方标注 → Task 5。
- **Type consistency**：`AiSettingsUpdateRequest`/`AiSettingsView` 在 Task 2 创建、Task 4 使用；`updateGroup(String, AiSettingsUpdateRequest)` 签名两处一致；`capability` 字符串 chat/embed/rerank 与 `available(String)` 一致。
- **Proportion**：6 任务，计划长度约为 spec 的 1.5 倍，无代码体转录（仅 DDL 与 JSON 形状是 spec 固定值）。
