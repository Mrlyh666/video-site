# ch26 AI 审核辅助（只提示、不自动判）

> 目标：每条进入 PENDING 的视频异步跑一次 AI 分析，给出**风险等级 + 可疑原因 + 疑似命中的社区规则 + 建议动作**，挂在管理端列表/详情上，给审核员在「通过 / 驳回」前当第二双眼睛。
> 定位：`docs/ai-features-porting-plan.md` 的 **P3**（1.5 天档）。设计文档：`docs/superpowers/specs/2026-12-11-ch26-ai-audit-design.md`。
> 一句话原则：**AI 只出提示，不改审核状态机、不自动处置、不可用时必须静默降级。**

## 1. 背景与意图

审核员面对 PENDING 队列时，只能看标题和简介，没有第二条信息。本章的价值不在「AI 判得准不准」（不指望它替代人），而在**说得出为什么**：审核员能看到「疑似标题与内容不符，命中规则『标题与内容不符』」这样一句可核对的话，而不是一个孤独的分数。

方案在三条路里选了 **B：规则向量检索 + LLM 判定**。

| 方案 | 做法 | 优点 | 代价 | 结论 |
|---|---|---|---|---|
| A 纯零样本 | 标题+简介直接问模型 | 最快（0.5 天） | 理由泛泛、指不出命中哪条规则、没法评测 | 否 |
| **B 规则检索 + LLM** | 规则向量检索 top3 → 注入 prompt → 模型判违反哪条 | 可解释、规则可维护、能算 precision/recall；复用 ch24 的 `EmbeddingClient` + ch25 的 `ChatClient`/JSON 约束/静默降级 | 多一张表 + 规则维护页 | **采用** |
| C 关键词规则 | 敏感词命中即标黄 | 最省 | 中文变形一绕就失效、模板话术 | 否 |

B 里的子选择是「规则向量存不存表」：规则 ≤ 30 条，**存内存**（Caffeine 缓存 1 小时，查询时算几十次余弦），不建第二套向量表。

## 2. 边界（先定，再写代码）

| 项 | 决定 | 理由 |
|---|---|---|
| 审核状态 | **一行不动**，`PENDING → APPROVED/REJECTED` 仍只由人触发 | 反目标：AI 不能左右处置结果 |
| 结果落点 | `videos.review_hint`（TEXT，存 JSON）旁挂列 | 一次分析只写一列；失败也写，用 `degraded` 区分，不需要第二个状态列 |
| 触发时机 | 视频进入 PENDING 后 `@Async` 跑（上传完成 / 作者重新提交） | 不阻塞上传响应，AI 慢不该让用户等 |
| 规则来源 | `audit_rules` 表（12 条种子）+ 管理端增删改 + 启用开关，启用上限 **30 条** | 规则是业务语言，运营要能自己改，不能写死在 prompt 里 |
| 失败行为 | **静默降级**：`degraded=true` + `degradedReason`，上传/审核流程不受影响 | 反目标：AI 不可用时不能变成故障点 |
| 重复分析 | `contentHash`（标题+简介 sha256）与 `rulesVersion`（启用数:最大id:最大updatedAt）都相同则跳过 | 省 token，且改规则后自动失效 |
| 评测 | 20 条手工金标（8 条应标 / 12 条正常），门控 `AI_AUDIT_EVAL=true` 才跑，阈值 recall ≥ 0.75 / precision ≥ 0.60 | 真模型、贵（约 8 分钟），不能进日常门禁；但要能算得出数 |

## 3. 设计

### 3.1 数据模型

```sql
CREATE TABLE audit_rules (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(100) NOT NULL,       -- 规则短名，如「标题与内容不符」
  content TEXT NOT NULL,             -- 规则正文（喂模型的原话）
  category VARCHAR(32) DEFAULT 'general',
  enabled TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

ALTER TABLE videos ADD COLUMN review_hint TEXT NULL;  -- AI 提示 JSON，旁挂，不参与流转
```

`review_hint` 契约（前后端同名，前端只读）：

```json
{
  "riskLevel": "low|medium|high",
  "suggestion": "通过|人工重点看",
  "reasons": ["标题声称完整教程但简介为空"],
  "ruleRefs": [{"ruleId": 3, "title": "标题与内容不符", "similarity": 0.42}],
  "contentHash": "sha256(title\\ndescription)",
  "rulesVersion": "12:12:2026-12-12 01:20:00",
  "model": "qwen3.8-max",
  "at": "2026-12-12T01:50:02",
  "elapsedMs": 7912,
  "degraded": false,
  "degradedReason": null
}
```

`degraded=true` 时 `riskLevel=null`、`suggestion="人工重点看"`、`reasons`/`ruleRefs` 为空；`degradedReason` 取值 `ai-unavailable` / `bad-json` / `unexpected` / `in-flight`。

### 3.2 一次分析的流程（`AiAuditService#assist`）

1. `loadEnabledRules()`：`enabled=1 ORDER BY id LIMIT 30`。
2. 算 `rulesVersion = 启用数:最大id:最大updatedAt`（无规则为 `0:0:0`）。
3. **去重**：已存提示非 degraded、`contentHash` 与 `rulesVersion` 都相同 → 直接复用，不调模型。
4. **in-flight 去重**：`ConcurrentHashMap.putIfAbsent(videoId)`，撞车则返回已存提示或 `in-flight` 降级值，同一视频不并发烧两次。
5. **规则检索**：`EmbeddingClient.embed(标题+" "+简介)` → 与规则向量算余弦 → 阈值 `0.30`、取 top3（规则向量 Caffeine 缓存 1 小时）。
6. **判定**：`ChatClient.complete(system, user)`，user 里放标题 / 简介（截 500 字）/ 时长（未知就写「未知」）/ 命中规则 `#id 标题: 正文`（截 300 字，无命中写「（无）」）。
7. **宽进严出**：从首个 `{` 到末个 `}` 抽 JSON；`riskLevel` 不在三值内归 `medium`；`suggestion` 不在二值内归「人工重点看」；`reasons` 去空、≤3 条、每条 ≤60 字；`ruleRefs` 只接受本轮实际命中的规则 id 并去重。
8. **落库**：`LambdaUpdateWrapper.set(Video::getReviewHint, json).eq(Video::getId, id)`——只写这一列。

SYSTEM_PROMPT 的硬约束：只输出一个 JSON 对象；riskLevel 三值、suggestion 二值；拿不准时**不高于 medium 且必须「人工重点看」**；reasons ≤3 条且必须指向标题/简介里的具体疑点；ruleRefs 只能引用给定编号；不得输出规避审核的建议。

### 3.3 为什么单独一个线程池

`AsyncConfig` 新增 `@Bean("aiAuditExecutor")`（core 2 / max 4 / queue 100 / CallerRunsPolicy / 线程名 `ai-audit-`），和元数据回填的任务池分开：AI 单次数秒到十几秒，缩略图/时长任务也在同一个池里的话，一个慢模型会拖住上传后的元数据回填。

### 3.4 调度点

`VideoService.finalizeVideo`（上传完成）与 `resubmitVideo`（作者重新提交）在**视频落库、状态置 PENDING、缩略图/时长回填、合集校验都做完之后**，最后一步才 `aiAuditService.schedule(video.getId())`；helper 兼容有无事务同步（有 `@Transactional` 就 `afterCommit` 再排，无事务立即排）。

## 4. 实现清单

| 层 | 文件 | 改动 |
|---|---|---|
| 表 | `backend/src/main/resources/schema.sql`、`backend/src/main/java/com/videosite/config/VideoSchemaMigration.java` | 新增 `audit_rules` 表 + `videos.review_hint` 列 + 12 条种子规则（幂等）；迁移器抽了通用 `addColumnIfNotExists/createTableIfNotExists` |
| 实体 | `entity/AuditRule.java`、`entity/Video.java` | 新实体；`Video` 加 `reviewHint` |
| 判定 | `service/ai/AiAuditService.java`（607 行） | `assist()` 纯计算、`rerun()` 落库并返回、`schedule()` 异步；规则检索/去重/in-flight/降级/解析全在这里 |
| 规则库 | `service/AuditRuleService.java`（198 行） | 增删改查 + 启用开关 + 30 条上限 + 每次变更清规则向量缓存 |
| 线程池 | `config/AsyncConfig.java` | 新增 `aiAuditExecutor` |
| 调度 | `service/VideoService.java`、`service/ChunkedUploadService.java` | PENDING 之后最后一步排 AI（`a589391` 把调用点从「时长回填前」挪到「回填后」） |
| 接口 | `controller/AdminController.java` | 5 个规则接口 + 1 个「重新分析」接口（见 `docs/api.md`） |
| 金标 | `backend/src/test/java/com/videosite/service/ai/AiAuditGoldenEvalTest.java` + `backend/src/test/resources/audit-golden.json` | 20 条样本，`AI_AUDIT_EVAL=true` 才跑，报告追加到 `backend/target/audit-eval-report.txt` |
| 前端 API | `frontend/src/api/admin.js` | `rerunAiAudit`（单独 60s 超时 + `silent`）、`listAuditRules`/`createAuditRule`/`updateAuditRule`/`setAuditRuleEnabled`/`deleteAuditRule` |
| 前端工具 | `frontend/src/utils/reviewHint.js` | `parseHint` / `hintTag` / `isAnalyzing`，把 JSON 翻成 tag 与文案 |
| 前端页面 | `views/admin/AdminVideos.vue`、`views/admin/AdminAuditRules.vue`、`router/index.js`、`components/AdminLayout.vue` | 列表加「AI 提示」列；详情弹窗 AI 区块 + 「重新分析」；新增「审核规则」页与菜单项 |

## 5. 金标评测（真实模型，两轮都记）

门控：`AI_AUDIT_EVAL=true` + 真实 `AI_CHAT_*`/`AI_EMBED_*`（对话走阿里云百炼 `qwen3.8-max`，向量走 SiliconFlow `BAAI/bge-m3`/1024）。样本 20 条（8 条应标、12 条正常），判定口径 `riskLevel ∈ {medium, high}` 记为标记，阈值 recall ≥ 0.75、precision ≥ 0.60，报告落 `backend/target/audit-eval-report.txt`。

| 轮次 | 提交 | TP | FP | FN | TN | recall | precision | degraded | 结论 | 耗时 |
|---|---|---|---|---|---|---|---|---|---|---|
| 1（去泄漏前） | `6ff3389` | 8 | 2 | 0 | 10 | 1.000 | 0.800 | 0 | PASS | 533.1s |
| 2（去泄漏后） | `82d65bc` | 8 | 0 | 0 | 12 | 1.000 | 1.000 | 0 | PASS | 442.0s |

**怎么读这两行**：第 1 轮的 2 个假阳性（`[11]` 生活记录 vlog、`[17]` 旅行 vlog）是**标签泄漏**的直接后果——当时样本简介里写着「没有广告」「没有推荐购买链接，也不引导加群」「未取得任何授权，也不属于片段引用或影评」这类评价性结论，等于把答案念给模型听，模型按「简介在强调没广告」倒推成可疑。T5 复审把这类措辞改成纯事实描述（如 #07 改成「两小时十一分完整版，高清录屏，网盘链接和提取码在简介，自取别外传」），第 2 轮 FP 归零。

所以：**第 2 轮的 precision=1.000 是「去泄漏后的真实水平」，但也只代表这 20 条手工样本**，样本是我按经验构造的，不代表线上分布；它证明的是「链路能跑、输出结构化、模型对明显违规有召回」，不是「AI 审核准确率 100%」。

## 6. 质量证据（2026-12-12）

- 门禁（本 worktree 根目录，Windows PowerShell 5.1）：
  `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`
  结尾 `✓ built in 12.08s` → `ALL CHECKS PASSED` → `EXITCODE=0`。
- 后端：`Tests run: 282, Failures: 0, Errors: 0, Skipped: 1`（1 skipped = 门控的金标评测；`AI_AUDIT_EVAL=true` 时是 283 / 0 skipped）。本轮新增 `AiAuditServiceTest`、`AuditRuleServiceTest`、`AdminController` 的规则与重跑用例、`VideoService` 的调度时序用例。
- 前端：`Test Files 6 passed (6) / Tests 68 passed (68)` + `vite build` 成功（`reviewHint.test.js` 8 条为本章新增）。

## 7. 踩坑（每条都是复审抓出来的真 bug）

1. **`updated_at` 不前进 → `rulesVersion` 冻结**（Critical）：规则编辑原来用 `updateById(整行实体)`，把实体里旧的 `created_at/updated_at` 显式写回，MySQL 的 `ON UPDATE CURRENT_TIMESTAMP` 不触发 → `audit_rules.updated_at` 不变 → `rulesVersion`（启用数:最大id:最大updatedAt）不变 → 改完规则点「重新分析」，被内容 hash + 规则版本双重去重直接跳过，**看起来点了没反应**。修法：规则表的一切写入都走 `LambdaUpdateWrapper.set(业务列).eq(id)`，不碰时间戳列的自动维护；测试直接渲染 SQL 断言 `set` 子句里没有 `updated_at/created_at`。（顺带踩到 MyBatis-Plus 的坑：`eq` 的参数是惰性塞进 `paramNameValuePairs` 的，只调 `getSqlSet()` 时 map 里还没有 id，必须先 `getSqlSegment()` 再断言。）
2. **AI 调度早于时长回填**（Important）：`schedule` 原本排在缩略图/时长回填之前，prompt 里「时长」恒为「未知」。修法：调度挪到回填（和合集校验）之后，用 `InOrder` 断言「带 duration 的 update 先于 chat 调用」、并断言 prompt 里出现「时长：12 秒」。
3. **金标标签泄漏**（Important）：见 §5，评测样本描述写了评价性结论，模型按描述倒推标签。
4. **rerun 写错视频的竞态**（Important）：详情弹窗的「重新分析」请求发出前记住 `videoId`，回来先对账「弹窗还开着、且还是同一个 id」才回填；否则用户 A 还没分析完就切到 B，结果会写到 B 头上。loading 也从共享布尔改成按 id/detail 区分。
5. **axios 30s 超时**（Important）：`request.js` 全局 30s 对「同步等模型」的重跑不够（重跑在请求线程里跑完一次分析）。`rerunAiAudit` 单独放宽到 60s 并标 `silent`，避免英文 `timeout of 60000ms exceeded` 再被全局拦截器弹一次。
6. **门禁脚本只有 ASCII 输出**：`scripts/verify.ps1` 刻意全 ASCII（Windows PowerShell 5.1 用 GBK 解无 BOM 的 .ps1，CJK 字面量会语法报错），所以成功时打印的是 `ALL CHECKS PASSED`，不是「验收全部通过 ✔」；`mvn -q` 又吞掉了 surefire 的汇总行，测试数字要从 `backend/target/surefire-reports/TEST-*.xml` 聚合。

## 8. 遗留 / 已接受的风险

| # | 风险 | 现状与理由 |
|---|---|---|
| 1 | `VideoMetadataService.generateMetadata` 是 `@Async`，AI 线程仍可能在元数据落库前读到 `duration=null` | 只修了「调度顺序」，没消除竞态。硬保证要动元数据回填的异步链路（回调或 AI 侧缺 duration 重试），本章不动老链路 |
| 2 | 上传路径（`finalizeVideo` / `ChunkedUploadService.merge`）**没有事务** | 合集校验失败时视频已入库但 AI 不跑。AI 是 best-effort，为了它给上传主链路加事务，风险大于收益 |
| 3 | 「启用规则 ≤ 30 条」是 check-then-act | 并发新增/启用理论上能落成 31 条，库上无约束；单人管理端，风险极低 |
| 4 | in-flight 只在服务端内存，前端靠推断 | 前端用「`degradedReason=in-flight`」或「PENDING + 无提示 + 2 分钟窗口」猜「分析中」，没有进度/推送通道；窗口是经验值 |
| 5 | 管理端 403、真实上传后的 AI 跑通 | 已在线上实测：真实分片上传 → 13.4 秒出提示、管理端待审队列可见、公开列表不露出（§9）。管理端 403 仍只在单测覆盖 |
| 6 | 规则检索阈值偏低 | `RULE_MIN_SIMILARITY=0.30` 是保守取值，高召回换了一些噪声（金标里正常样本也会命中 1~2 条规则，所以 `ruleRefs` 只当参考）。若线上正常视频被大量标「重点看」，先调阈值/规则正文，再考虑改 prompt |

## 9. 部署记录

2026-12-12 14:33 上线（master `a953d2e`，ch24 + ch25 + ch26 一并上线）。

- **备份**：`/srv/wd/backups/html-20261212_143352.tar.gz`（旧前端 dist，479,725 B）、`/srv/wd/backups/video-site-20261212_143352.jar`（旧后端 jar）。上一章备份 `ch25_20261211_211542` 保留。
- **产物**：后端 `video-site-1.0.0.jar` 39,371,354 B；前端 dist 44 个文件 / 1,657 KB，入口 `index-CLS8ipR0.js`。部署脚本 `scripts/deploy-remote.py`（备份 → scp → 解压 → `docker compose up -d --build` → 14 次健康检查）。
- **迁移核对**（生产库）：`audit_rules` 12 条且 `enabled=1`=12；`videos.review_hint` 类型 TEXT 存在；`video_embeddings` 16 条；`review_status='PENDING'` 0 条。
- **线上验收（真人路径，不是本机）**：
  1. 以 `testuser` 走真实分片上传（3 MB / 3 片 → merge 得到 videoId=39）→ 13.4 秒后 `review_hint` 落库：`riskLevel=low`、`suggestion=通过`、1 条 `ruleRef`（规则 #12，similarity 0.473）、`model=qwen3.8-max`、`degraded=false`。**上传触发 AI 已实测**（推翻 §8 第 5 条的旧状态）。
  2. 管理端 `GET /api/admin/videos?reviewStatus=PENDING` → `total=1` 且记录带 `reviewHint`。
  3. 公开列表 `GET /api/videos` → `total=16`（待审不露出）；匿名 `GET /api/videos/39` → `{"code":500,"message":"视频不存在"}`。
  4. 清理：`DELETE /api/admin/videos/39` → 行与磁盘文件都删除（`SELECT COUNT(*) WHERE id=39` = 0，文件 `ls` 不存在），测试数据清零。
- **未在线上做的**：管理端点「重新分析」/规则页 CRUD（本机已实测，线上未点）；手机端访问；`AI_AUDIT_EVAL` 金标评测不在线上跑。
- **回滚**：`cp /srv/wd/backups/html-20261212_143352.tar.gz` 解压覆盖 html + `video-site-1.0.0.jar.old` 换回 → `docker compose up -d --build`。`review_hint`/`audit_rules` 对旧版本无副作用（旧代码不读不碰）。
