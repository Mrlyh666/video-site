# ch28 AI 设置管理页（在线改配置 + 热生效）

> 目标：管理员在后台页面直接改 AI 三路能力（chat/embed/rerank）与全局参数，保存即时生效，不用登服务器改 env、不用重启。
> 定位：ch24 上线时 AI 配置全靠 env/yml，改一个 model 要 SSH + 改 `.env` + 重启容器；本章把配置搬进 `app_config` 表，管理页成为事实上的配置源。
> 一句话原则：**DB 行存在即生效（含空串），无行才回落 env 默认**——这样「清除 api-key」才是粘滞的，不会重启后被 env 旧值复活。

## 1. 设计决定（和 spec 的偏差要写清楚）

| 项 | spec 原案 | 实际实现 | 为什么改 |
|---|---|---|---|
| 配置优先级 | env 为主，DB 覆盖 | DB 行存在即生效（含空串），无行回落 `@Value` env/yml 默认 | 管理页要支持「清除」；清除=写空串行且粘滞，env 旧值不得复活 |
| api-key 存储 | 明文入库 | AES-GCM 加密（`SecretCipher`），密钥来自 `AI_CONFIG_ENC_KEY`，本地未设自动生成 `data/ai-config.key` | 库里不能存明文；Docker 必须显式给密钥（见 pitfalls 2.6） |
| 客户端热更新 | 重启生效 | 客户端版本号 +1 → 惰性双重检查重建（volatile），客户端类零改动 | 不动 ch24 已验证的 `ChatClient/EmbeddingClient/RerankClient/JdkHttpTransport` 代码 |
| 测试连接 | — | 用表单值构建**临时**客户端发最小请求（apiKey 空则用已存值），固定 10s 超时、chat maxTokens=8，不落库 | 验证的是「你正在填的这组值」能不能连通 |

## 2. 改动清单（8 层）

| 层 | 文件 | 改了什么 |
|---|---|---|
| DDL | `backend/src/main/resources/schema.sql:290-298` | `app_config` 建表：`config_key` VARCHAR(100) PK、`config_value` TEXT NOT NULL、`is_secret` TINYINT、`updated_at` ON UPDATE CURRENT_TIMESTAMP、`updated_by` VARCHAR(50) |
| 迁移 | `config/VideoSchemaMigration.java`、`config/AiSettingsInitializer.java` | `createAppConfigTableIfNotExists()`；启动补种 18 个缺失键（只插缺失，绝不改写已有行） |
| 加密 | `service/ai/SecretCipher.java` | AES-GCM；32 字节密钥取自 `AI_CONFIG_ENC_KEY`，否则生成/复用 `data/ai-config.key` |
| 实体/Mapper | `entity/AppConfig.java`、`mapper/AppConfigMapper.java` | `@TableName("app_config")`，`config_key` 即主键 |
| DTO | `dto/AiSettingsView.java`（内嵌 CapabilityView/GlobalView）、`dto/AiSettingsUpdateRequest.java` | view 只回 `apiKeyMasked`，永不回明文 |
| Service | `service/ai/AiSettingsService.java` | 18 个键常量、DB-wins 读取（Caffeine 60s）、`updateGroup` 校验+写库+缓存失效+版本号+1、客户端 bundle 惰性重建、掩码、test 临时客户端 |
| Controller | `controller/AiSettingsController.java` | GET/PUT/test 三端点，管理员权限（沿用既有 `/api/admin` 规则） |
| 前端 | `views/admin/AiSettings.vue`、`api/admin.js:114-127`、`router/index.js:99-101` | 四卡片（Chat/Embed/Rerank/全局参数）+ 保存/测试连接 + 掩码展示；`/admin/ai-settings` 路由（保护机制：`/admin` 前缀守卫 + `admin_token`，见 router/index.js:113-131） |
| 部署/文档 | `deploy/docker-compose.yml`、`deploy/.env.example`、`.gitignore`、`docs/*`、`AGENTS.md`、本文件 | compose environment 注入 `AI_CONFIG_ENC_KEY`；`backend/data/` 进 `.gitignore`；文档同步（表数 17→18、接口、坑） |

## 3. 关键实现点

- **粘滞空串**：`seedMissingKeys` 只插缺失键；清除 api-key 写下空串行后，重启补种不会碰它，env 里的旧 key 永远不会兜底回来（pitfalls 8.10）。这是特性不是 bug——否则「清除」操作重启即失效。
- **热更新不改客户端类**：`updateGroup` 写库成功后 `cache.invalidateAll()` + 客户端版本号 +1；`ChatClient/EmbeddingClient/RerankClient/JdkHttpTransport` 按版本号惰性重建（双重检查 + volatile）。下一次 AI 请求（ai-search/ai-suggest/ai-audit/向量化）即用新配置。
- **校验前置**：`updateGroup`（synchronized）把 baseUrl 前缀/长度、model、maxTokens 64–4096、timeout 1–60、cacheMinutes 1–1440、tags 数量与长度全部校验通过才写库，失败时一行都不写。写库时 `updatedAt` 置 null，让 MySQL 的 `ON UPDATE CURRENT_TIMESTAMP` 接管。
- **api-key 三态**：null/空串=保持原值、`-`=清除（写空串行）、其它=加密入库（`is_secret=1`）。对外掩码：≥8 位 `前3****后4`，否则 `****`。
- **测试连接不落库**：临时客户端、固定 10s 超时、chat maxTokens=8、消息缩略 300 字符；apiKey 留空则用已存值，方便「只测不改」。

## 4. 接口

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/admin/ai-settings` | 管理员 | 四组配置 + `available` 判定 + api-key 掩码 |
| PUT | `/api/admin/ai-settings/{group}` | 管理员 | group ∈ chat/embed/rerank/global；校验全过才写库，写完即时生效 |
| POST | `/api/admin/ai-settings/test` | 管理员 | 用表单值测连通性，返回 `{ok,latencyMs,message}`，不落库 |

失败语义：group 非法（`未知的配置分组`）、baseUrl 非 http(s)、参数超限 → HTTP 200 + `code:500` 业务错误（与项目既有约定一致）；未登录/非管理员 → 401/403。

## 5. 验证证据（2026-12-15）

- 后端：`Tests run: 335, Failures: 0, Errors: 0, Skipped: 1`（Skipped 为门控的 golden eval）+ `BUILD SUCCESS`。
- 前端：`Test Files 6 passed` / `Tests 68 passed` / `built in 5.64s`。
- 全量门禁：`verify.ps1` → `ALL CHECKS PASSED`（EXIT=0）。
- 接口实测（本 worktree 后端 8080 + 本地库，连接 192.168.1.101 dev 库）：匿名 GET → 401；管理员登录后 GET 返回四组；`PUT chat {model:"ui-hot-reload-model"}` → **不重启** GET 立即反映新 model（热更新证据）；`PUT group=bad` 与 `PUT chat {baseUrl:"ftp://x"}` 均被业务错误拒绝（code=500）；测试连接错误 key → `AI 请求失败`；GET 原始响应体 grep 不到明文 key。
- 浏览器实测（vite 3001 + 后端 8080，playwright headless Chrome）：管理员登录跳转 → AI 设置页 4 张卡片 + 3 个 `available` 徽标；改 chat model 保存 → toast「已保存，配置即时生效」、api-key 显示 `sk-****8765`；刷新页面新值仍在；错误 key 测试连接 → `el-alert--error` 错误框；明文 key 不在 DOM。截图在 `%TEMP%\ch28-e2e`（01-initial/02-saved/03-reloaded/04-test-fail.png）。
- **踩坑（我自己写坏的）**：浏览器首跑连的是 3000 端口——那是主树代码的旧 dev server（没有 ai-settings 路由），一度误判「路由没渲染」。查清 vite 实际落在 3001 后改 BASE 通过。教训见第 7 节。
- 清理：测试写过的 `app_config` 行已全部删除，表回到 0 行（与测试前一致）。

## 6. 已知限制

- 测试连接会产生少量真实 token 消耗（chat maxTokens=8 已是最小化）。
- 密钥文件/环境变量没有轮换机制；`AI_CONFIG_ENC_KEY` 丢失 = 库中密文全部作废，只能清空 api-key 行重存。
- Docker 部署必须显式提供 `AI_CONFIG_ENC_KEY`（compose 已注入），否则容器重建后密钥文件丢失、密文解不开（pitfalls 2.6）。
- 无头浏览器截图无法目视复核，以上浏览器结论以 DOM 断言为准。
- 3000 端口被占时 vite 自动落 3001，前端联调前先确认 dev server 归属（哪个 worktree 起的）。
- 服务器上线（Step 5）未执行：controller 完成前服务器仍用旧 compose，`AI_CONFIG_ENC_KEY` 未注入，免登服务器改配置在 192.168.1.101 上尚未生效。

## 7. 学到的

1. 「清除」要粘滞，配置源就必须是 DB 行本身（含空串），启动补种只能插缺失、不能改已有——否则 env 旧值在重启后复活。
2. 热更新不必改动已有客户端类：给持有方加版本号、惰性双重检查重建即可，ch24 的客户端代码零改动。
3. 浏览器实测前先确认端口与进程归属：旧 dev server 冒充新代码时，「页面没渲染」其实是「代码没部署」。AGENTS.md §5 说「别用 evaluate 返回值判断没渲染」，这次是它的变体——先确认连的是哪个服务。
4. compose 的 `environment` 显式注入与 `env_file` 是两回事，部署文档要按服务器实际写法描述，不能照抄本地 `.env` 的心智模型。
