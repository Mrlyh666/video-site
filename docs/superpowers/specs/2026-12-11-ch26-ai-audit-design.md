# ch26 AI 审核辅助（只提示、不自动判）设计文档

- 日期：2026-12-11
- 对应移植清单：`docs/ai-features-porting-plan.md` P3
- 状态：待用户批准

## 1. 意图与背景

审核员现在面对 PENDING 队列，只能看标题/简介人工判断，没有第二条信息。P3 要做的是：每条待审核视频跑一次 AI 分析，给出**风险等级、可疑原因、疑似命中的社区规则、建议动作**，显示在管理端，让审核员在"通过 / 驳回"前多一个参考。

这件东西的价值不在"AI 判得准不准"（不指望它替代人），而在**说得出为什么**：审核员能看到"疑似标题与内容不符，命中规则 R3"，而不是一个孤独的分数。

**为什么选 B（规则检索 + LLM 判定）**：A（纯零样本）省一天但理由泛泛、说不出命中哪条规则、无法评测；C（纯关键词）便宜但中文变形一绕就失效。B 的理由可解释、规则可维护、能算 precision/recall，且能直接复用已有设施：ch24 的 `EmbeddingClient`（bge-m3）做规则检索、ch25 的 `ChatClient` 做判定、ch25 已验证的"强制 JSON + 白名单校验 + 静默降级"模式。

## 2. 目标 / 非目标 / 反目标

**目标**
1. 视频进入 PENDING（上传完成 / 作者重新提交）后，异步跑一次 AI 审核提示，不阻塞上传响应。
2. 结果落在 `videos.review_hint`（JSON），管理端列表与详情可见。
3. `audit_rules` 规则库可维护（管理端增删改 + 启用开关），规则参与检索并出现在提示里。
4. 20 条手工金标评测，输出 precision/recall，作为"提示质量"基线。

**非目标**
- 不自动通过、不自动驳回、不自动下架；审核状态机一行不动。
- 不做敏感词拦截（C-2 已独立实现）。
- 不训练/部署分类模型，不接 Milvus，不做多标签 17 类 taxonomy。
- 不做"AI 结论影响排序/推荐"。

**反目标（即使技术上跑通也算失败）**
- 提示没有理由、只有分数 → 审核员不会看。
- 误杀严重（正常视频大量标"高"）→ 审核员会忽略整个提示列。
- AI 调用拖慢上传或审核主流程。
- AI 不可用时上传/审核流程报错（必须静默降级）。

## 3. 约束

- 审核流程：`PENDING → APPROVED / REJECTED`（`AdminService.approveVideo/rejectVideo`），新增列只能"旁挂"，不能改状态流转。
- 模型：两个都是远程 OpenAI 兼容 API——**对话走阿里云百炼**（`AI_CHAT_BASE_URL=.../compatible-mode/v1`，模型 `qwen3.8-max`），**向量走 SiliconFlow**（`BAAI/bge-m3`）；单次 chat 实测约 8 秒（ch25）；服务器 3.8G 内存只跑容器，不跑模型。
- 向量：`EmbeddingClient.embed(text)`，bge-m3 1024 维；规则数量级 ≤ 30，**不建第二张向量表**（内存余弦 + Caffeine 缓存规则向量即可）。
- 技术栈：Java 17 + Spring Boot 3.5 + MyBatis-Plus；幂等迁移必须写进 `VideoSchemaMigration`（无 Flyway）。
- 验收门禁：`scripts/verify.ps1`（后端全量测试 + 前端 test & build）。

## 4. 方案对比（已定：B）

| 方案 | 做法 | 优点 | 代价 | 结论 |
|---|---|---|---|---|
| A 纯零样本 | 标题+简介直接问模型 | 最快（0.5 天） | 理由泛泛、无法指出规则、不可评测 | 否 |
| **B 规则检索 + LLM** | 规则向量检索 top3 → 注入 prompt → 模型判违反哪条 | 可解释、可维护、可评测；复用 ch24/ch25 设施 | 多一张表 + 规则维护页（约 1.5 天） | **采用** |
| C 关键词规则 | 敏感词命中即标黄，不调模型 | 最省 | 中文变形失效、模板话术 | 否 |

B 内部还有一个子选择：规则向量**存表**还是**内存计算**。选内存：规则 ≤30 条、每次用 Caffeine 缓存 1 小时、查询时 30 次余弦可忽略；避免第二套向量表与索引维护。

## 5. 设计

### 5.1 数据模型

```sql
-- 新表
CREATE TABLE audit_rules (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(100) NOT NULL,        -- 规则短名，如"标题与内容不符"
  content TEXT NOT NULL,              -- 规则正文（喂给模型的原话）
  category VARCHAR(32) DEFAULT 'general',
  enabled TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

-- videos 新增一列（旁挂，不参与审核流转）
ALTER TABLE videos ADD COLUMN review_hint TEXT NULL;  -- AI 审核提示（JSON）
```

`review_hint` 结构（**每次分析都写**，失败也写，用 `degraded` 区分，界面上不需要第二列状态）：

```json
{
  "riskLevel": "low|medium|high",          // degraded=true 时为 null
  "suggestion": "通过|人工重点看",
  "reasons": ["标题声称完整教程但简介为空", "..."],
  "ruleRefs": [{"ruleId": 3, "title": "标题与内容不符", "similarity": 0.42}],
  "contentHash": "sha256(title+\\n+description)",
  "rulesVersion": "12:3:2026-12-11T21:00",  // 参与检索的启用规则数:最大id:最大updated_at
  "model": "qwen3.8-max",
  "at": "2026-12-11T21:50:00",
  "elapsedMs": 8123,
  "degraded": false,
  "degradedReason": null                    // 如 "ai-unavailable" / "timeout" / "bad-json"
}
```

三种界面状态由此推出，不需要额外列：
- **已分析**：`degraded=false` → 显示等级 tag/理由/规则。
- **AI 不可用**：`degraded=true` → 显示「AI 提示不可用」+ 可用「重新分析」。
- **分析中**：`review_hint IS NULL` 且 `review_status='PENDING'` 且 `updated_at` 在 2 分钟内（前端判断，不落库）。

迁移（`VideoSchemaMigration.run()` 内追加）：
1. `addColumnIfNotExists("videos", "review_hint", "TEXT NULL")`
2. `createTableIfNotExists` audit_rules
3. 种子 12 条规则（按 `title` 幂等判重）：标题与内容不符、医疗夸大宣称、搬运/无原创信息、广告导流、低俗擦边、虚假承诺、标题党、未成年人不宜、版权风险、诈骗诱导、恶意引战、正常技术教程（白样本，用于锚定"这不违规"）
4. `schema.sql` 同步这三段。

### 5.2 触发时机

统一入口 `VideoService`，**只有两处**进入 PENDING（已核对代码）：
- `finalizeVideo`（`VideoService.java:121`，上传完成）
- `resubmitVideo`（`VideoService.java:291`，作者对 REJECTED 重新提交）

两处都调用 `aiAuditService.schedule(videoId)`。实现：`AiAuditService` 内 `@Async("aiAuditExecutor")` 方法（独立线程池，core 2 / max 4 / queue 100 / CallerRuns），**不复用 `video-meta-` 线程池**，避免 AI 的 8 秒占用拖慢缩略图生成。

防重复计算：调度时读现有 `review_hint`，若 `contentHash` 与当前标题+简介一致**且** `rulesVersion` 与当前启用规则集一致 → 跳过；否则重算。这样规则改了之后手动重跑才会真正重算，普通提交不会重复烧钱。

**手动重跑（补充范围，约 +0.2 天）**：管理端详情弹窗加「重新分析」按钮 → `POST /api/admin/videos/{id}/ai-audit`（管理员，同步返回最新 hint 或 202）。理由：① 上线前已存在的 PENDING 视频没人重跑就永远没有提示；② AI 超时/失败后需要重试；③ 规则修改后需要可演示「规则生效」这一条（否则验收标准 3 无法演示）。不做启动时批量补跑（成本不可控、会拖慢启动），只做单条手动。

### 5.3 判定流程 `AiAuditService.assist(Video video)`

1. **规则检索**：读取 `enabled=1` 规则（≤30）→ 规则正文向量（Caffeine `rules` 缓存，1 小时，规则增删改时主动失效）→ 查询向量 = `embed(title + "\n" + description)` → 余弦 top3，相似度阈值 `0.30`；无规则命中则传空数组（仍做纯判断）。
2. **Prompt**：
   - system：角色=内容审核助手；只输出 JSON `{riskLevel, suggestion, reasons, ruleRefs}`；给出规则编号列表；**硬约束**：不确定时 riskLevel 不得高于 `medium`、suggestion 必须为"人工重点看"；reasons 不超过 3 条、每条不超过 60 字；ruleRefs 只能引用给定编号；不得给出"如何规避审核"的建议。
   - user：标题、简介、时长、命中规则（编号+正文）。
3. **解析与校验**（宽进严出）：从首个 `{` 到末个 `}` 截取；`riskLevel`/`suggestion` 白名单校验（非法值 → 降为 `medium`/`人工重点看`）；`ruleRefs` 里不认识的 ruleId 丢弃；`reasons` 超 3 条截断；`elapsedMs` 由服务记录。
4. **写结果**：`review_hint = JSON`；`degraded=false`。
5. **降级**：`AiUnavailableException`（未配置/超时/限流/非 2xx/坏 JSON）→ **写入 `degraded=true` 的 hint**（`riskLevel=null`、`reasons=[]`、`degradedReason` 记原因），管理端显示「AI 提示不可用」并可手动重跑；记 `WARN`；不影响任何审核操作。规则检索失败（embedding 不可用）也降级为"无规则命中"继续。

### 5.4 管理端展示（`AdminVideos.vue`）

- 表格新增列「AI 提示」：`low` → 绿色「建议通过」；`medium`/`high` → 橙/红「重点看」；`degraded=true` → 灰「不可用」；NULL 且待审核 2 分钟内 → 「分析中」。
- 详情弹窗新增「AI 审核提示」区块：风险等级 tag、建议、理由列表（≤3）、命中规则（tag，tooltip 显示规则正文）、耗时、「重新分析」按钮（调 `POST /api/admin/videos/{id}/ai-audit`）；底部小字「AI 只做提示，不参与通过/驳回」。
- 不做列表排序改动（第一版不引入新排序参数）。

### 5.5 规则维护页（B 方案的代价，纳入范围）

- 路由 `/admin/audit-rules`，`AdminLayout` 菜单加一项「审核规则」。
- 表格：标题 / 正文（截断 + tooltip）/ 分类 / 启用开关 / 操作（编辑、删除）。
- 接口：`GET /api/admin/audit-rules`、`POST`、`PUT /{id}`、`DELETE /{id}`、`PUT /{id}/enabled`；全部管理员权限。
- 规则变更后清 Caffeine 规则向量缓存（服务内 `invalidate()`）。

### 5.6 评测

- **「该拦」的判定口径（必须先定死）**：模型只会输出 `riskLevel` 与 `suggestion`，永远不会说"驳回"。金标里的 `shouldBlock=true` 记为一命中的条件是 **`riskLevel ∈ {medium, high}`**（即"建议人工重点看"）；`low` 视为未命中。这样 precision/recall 才与"提示是否值得看"的语义一致。
- 金标：`backend/src/test/resources/audit-golden.json`，20 条 `{title, description, shouldBlock}`：8 条该拦（医疗夸大、标题党、广告导流、搬运、低俗擦边、虚假承诺、版权风险、诈骗诱导）、12 条正常（技术教程、生活记录、游戏实况、学习资料、正常产品开箱等）。
- 评测测试：`AiAuditGoldenEvalTest`，`@EnabledIfEnvironmentVariable(named="AI_CHAT_API_KEY", matches=".+")` **且** `AI_CHAT_BASE_URL` 与 `AI_EMBED_BASE_URL`/`AI_EMBED_API_KEY` 均已配置时才启用（`ChatClient` 需要 base-url 才 enabled，`EmbeddingClient` 同理；只配 key 会变成"测试跑起来但全降级"，把数字算成 0）。缺任一配置直接 `Assumptions.assumeTrue(false)` 跳过，不污染 `verify.ps1`。
- 断言：`recall ≥ 0.75`、`precision ≥ 0.6`（20 条样本下，一条 = 12.5% recall / 5% precision，所以阈值按"8 条违规至少抓 6 条、正常样本误标高不超过 4 条"来理解），并把混淆矩阵写到 `backend/target/audit-eval-report.txt`。

### 5.7 验收标准

1. 后端：新增单测（AiAuditService 判定/校验/降级/缓存、规则检索、规则 CRUD）全绿；`mvn test` 汇总行贴出。
2. 前端：`npm run verify` 全绿（新页面被 build 覆盖）。
3. 实测：上传一条视频 → `review_hint` 生成；管理端列表列与详情可见；规则页可增删改，**编辑规则后点「重新分析」可见 hint 的 ruleRefs 变化**；AI 未配置/超时 → 全链路无报错、上传正常（详情显示「AI 提示不可用」+ 重新分析可点）。
4. 审核状态机回归：通过 / 驳回 / 重新提交各点一遍，行为与之前一致。
5. 评测：真实模型跑 20 条金标，recall/precision 达标并贴报告。

## 6. 留给 builder 的决定

- prompt 具体措辞、12 条规则种子的文案与分类。
- 余弦阈值（初值 0.30）与 `riskLevel→tag` 的映射细节。
- 列表列是否默认展示（建议展示）。
- 规则向量缓存时长（初值 1 小时）。
- 是否把 `review_hint` 暴露给上传者本人（**设计上不做**：AI 提示仅管理端可见，避免教用户规避）。

## 7. 工作量

后端（表/迁移/服务/测试）约 0.7 天；管理端（列表列 + 详情区块 + 规则页）约 0.5 天；评测与实测 0.3 天。合计约 1.5 天，按章节流程：`chapter-26-ai-audit` 分支 → 文档 → 提交 → squash 合并 master → 部署。