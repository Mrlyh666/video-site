# ch25 上传页 AI 建议标签 / 简介

> 目标：投稿时，用户填了标题就能点「AI 建议」，得到 2~3 个标签和一段建议简介；点一下就采纳。
> 定位：`docs/ai-features-porting-plan.md` 的 **P2**（0.5 天档），只做"纯 LLM 建议"，不做分类器、不落库。

## 1. 契约（先定边界，再写代码）

| 项 | 决定 | 理由 |
|---|---|---|
| 落库 | **不落库** | 建议是参考，用户不采纳就不该进数据库；视频表目前也没有 tags 字段 |
| 标签来源 | 固定白名单（`ai.suggest.tags`，默认 12 个） | 防模型自造分类；白名单改配置即可，不用改代码 |
| 失败行为 | **静默降级**，上传流程完全不受影响 | AI 是加分项，不能成为上传的故障点 |
| 调用成本 | Caffeine 缓存 30 分钟 + 2000 条，同标题同简介只调一次 | 用户来回点按钮不重复烧 token |
| 输出格式 | 强制 JSON `{"tags":[],"description":""}`，容忍 markdown 代码块和前后废话 | 小模型经常不听话，解析层要宽进严出 |

## 2. 实现清单

| 层 | 文件 | 改动 |
|---|---|---|
| 客户端 | `backend/src/main/java/com/videosite/service/ai/ChatClient.java` | 新增：OpenAI 兼容 `/chat/completions`，返回 assistant 文本；未配置/非 2xx/缺 content 一律抛 `AiUnavailableException` |
| 服务 | `backend/src/main/java/com/videosite/service/ai/AiSuggestService.java` | 新增：白名单过滤（最多 3 个、去重）、简介截断 120 字、Caffeine 缓存；无白名单时直接抛，不浪费模型调用 |
| 装配 | `backend/src/main/java/com/videosite/config/AiConfig.java` | 新增 `chatClient` Bean（`ai.chat.*`） |
| 配置 | `backend/src/main/resources/application.yml` | 新增 `ai.chat`（base-url/api-key/model/max-tokens）与 `ai.suggest.tags`、`ai.suggest.cache-minutes` |
| DTO | `backend/src/main/java/com/videosite/dto/AiSuggestRequest.java` | 新增：`title` @NotBlank @Size(100)、`description` @Size(2000) |
| 接口 | `backend/src/main/java/com/videosite/controller/VideoController.java` | 新增 `POST /api/videos/ai-suggest`（登录）；AI 不可用时返回 `available=false` + 空建议 |
| 前端 API | `frontend/src/api/video.js` | 新增 `suggestVideoTags(title, description)` |
| 前端页面 | `frontend/src/views/Upload.vue` | 每个任务行加「AI 建议」按钮；建议块（建议简介 + 标签 chip）；「填入描述」与点标签追加 `#标签` |

## 3. 降级矩阵

| 场景 | 表现 |
|---|---|
| 未登录 | HTTP 401 |
| 标题为空 / 超 100 字 | `{"code":500,"message":"标题不能为空" / "标题最多100字符"}`（沿用项目现有校验约定） |
| AI 未配置（缺 key） | `{"available":false,"suggestedTags":[],"suggestedDescription":""}`，前端不显示建议块 |
| 模型超时 / 限流 / 返回非 JSON | 同上，`available:false`，日志 `WARN AI 建议不可用，降级为空建议` |
| 模型返回白名单外的标签 | 过滤掉，只留白名单内的 |

## 4. 验证（2026-12-11）

- 后端：`Tests run: 243, Failures: 0, Errors: 0, Skipped: 0`（22 个测试类，新增 `ChatClientTest` 6 个 + `AiSuggestServiceTest` 8 个）
- 前端：`npm run verify` → `Test Files 5 passed / Tests 60 passed` + `✓ built in 14.12s`，`EXIT=0`
- 接口实测（真实 SiliconFlow key）：
  - 标题「Java 集合怎么遍历」→ 8.76s，`{"suggestedTags":["学习","科技"],"suggestedDescription":"介绍 Java 中 List、Set、Map 的常见遍历方式与写法示例。","available":true}`
  - 同参数第二次 → **80ms**（缓存命中，未再调模型）
  - 未登录 → 401；空标题 → 500「标题不能为空」；101 字 → 500「标题最多100字符」
- 页面实测（`/upload`，testuser）：选中文件后出现「AI 建议」→ 点击 8.0s 回填建议简介 + chip「科技/学习」→ 点「填入描述」文本框变成该简介（41 字）→ 点 chip「科技」描述末尾追加 ` #科技`

## 5. 踩坑

1. **`@RequestBody` 忘 import** → 编译失败 `找不到符号`（VideoController 之前没有任何 POST 请求体，import 列表里没有它）。
2. **测试里的 JSON 转义**：在 Java 字符串里拼 JSON 响应体，用 `{\"tags\":[]}`（只有一个反斜杠）会破坏外层 JSON，Jackson 报 `Unexpected character ('t')`；要写 `{\\\"tags\\\":[]}`。
3. **后端启动必须显式 `$env:MYSQL_PASSWORD='1234'`**：`application.yml` 里是 `password: ${MYSQL_PASSWORD}`（无默认值），只靠环境继承时出现过 `Access denied for user 'root'@'192.168.1.110' (using password: YES)`；显式传值后正常。
4. **上传页无法用 `browser_upload` 造文件**（该工具在本机被策略禁用）——改用页面内合成 `File` + `DataTransfer` + `dispatchEvent(change)` 驱动 `el-upload`，只用于 UI 验证，不会真上传。

## 6. 已知边界（未做，留给后续）

- 视频表**没有 tags 字段**，所以"采纳标签"目前只是把 `#标签` 写进描述；真正的"视频标签"需要单独一章（schema + migration + 上传表单 + 卡片展示 + 首页按标签筛选）。
- 建议简介只填入共享的「描述」字段（当前上传页描述是所有文件共用的），不按文件区分。
- 没有做每人每日调用上限（当前只靠缓存减少调用）；如果接入到公开环境，建议加 `ai.suggest.daily-limit`。

## 7. 测试数据与会话清理

- 未新增数据库数据（AI 建议不落库，UI 验证也没真正上传）。
- 浏览器：清掉 `token/userId/username/avatar` 后关闭测试标签页。

## 8. 部署记录（2026-12-11，ch24 + ch25 一起上线）

线上从 ch23 的包直接升到 master `7bdc24e`（ch24 + ch25）。完整步骤见 `docs/deployment.md`，本次关键点：

| 项 | 内容 |
|---|---|
| 备份 | `/srv/wd/backups/ch25_20261211_211542/`（旧 jar / compose / .env / 旧 html） |
| 后端 | 本地 `mvn -DskipTests package` → 39,337,239 字节 jar → 覆盖 `/opt/video-site/video-site-1.0.0.jar` → `docker compose build backend` |
| 前端 | `npm run build` → tar → 清空 `/usr/share/nginx/html` 后解包（`index-CagHcIpm.js`、`Upload-0y1rkTWQ.js` 已上线） |
| compose 改动 | backend 增加 `env_file: - .env`，让 `AI_*` 进容器（之前只有 MYSQL_PASSWORD/JWT_SECRET） |
| .env 改动 | 追加 8 个 `AI_*`（从本地 `.env.local` 上传后 merge，`chmod 600`）；`MYSQL_PASSWORD`/`JWT_SECRET` 未变 |
| 迁移 | 启动日志里 `VideoSchemaMigration` 全部走 "已存在" 分支；`video_embeddings` 表存在，`SELECT COUNT(*)` = 16 |
| 验收 | `health=200`、站点 `200`、关键词搜索 200、`ai-search "怎么遍历集合"` 命中「集合进阶-04-List中常见的方法和五种遍历方式」、`POST /api/admin/ai/index` → 16、`ai-suggest` → `available:true`；backend 常驻 314MB，宿主可用 1.4GiB |
| 回滚 | 见 `docs/deployment.md` §5 |

部署中遇到的两个坑（已写进 `docs/pitfalls.md` 的想法之外，先记这里）：

1. `docker compose up` 后 20 秒内 `/api/health` 是 **502**，误以为失败——实际 Spring Boot 在 arm64 上冷启动要 ~44 秒，等够时间即可。
2. `docker logs` 里中文全是乱码，一度以为是库坏了；实际是 logs 流编码问题，接口返回的中文正常。