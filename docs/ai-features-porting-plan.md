# 移植清单：从 mewhelp（喵帮忙）到 VideoSite

> 目标：把 `2601_95863559/mewhelp`（FastAPI + LangChain + Milvus 的电商客服）里**已经踩完坑的检索/分类/评测骨架**，
> 按 VideoSite 的 Java 技术栈和"小数据量、单机、可降级"的前提重写过来。
>
> 原则：**抄设计与参数，不抄框架**。Milvus、LangGraph、checkpointer、interrupt 流都不搬；代码量控制在能自己讲清楚的范围。

---

## 0. 一句话结论

| 优先级 | 能力 | VideoSite 落地文件 | 复用 mewhelp | 工作量 | 依赖 |
|---|---|---|---|---|---|
| P0 | 嵌入 + 重排 + RRF 三个基础件 | `backend/.../service/ai/*`（新建包） | `app/knowledge/{embedding,reranker,retriever}.py` 的契约 | 0.5 天 | AI key |
| P1 | 自然语言搜索 | `AiSearchService` + `GET /api/search/smart` + `Search.vue` chip | `query_rewrite.py`、`hybrid_search`、`expand_prompt.py` | 1.5 天 | P0 |
| P2 | 上传标签/简介建议 | `AiSuggestService` + `Upload.vue` | `ch10` 分类器思路 + `ch07` 摘要 | 0.5 天 | P0（或纯 LLM） |
| P3 | 审核辅助（只提示） | `AiAuditService` + `AdminVideos.vue` | `ch10` + `kb_min_score` 闸门思路 + `ch04` 规则检索 | 1 天 | P2 |
| P4 | 站内 RAG 问答 | `VideoQaService` + 播放页问答框 | `ch03` 切分/引用/`faith.py`、`ch09` 飞轮 | 2 天 | 字幕（E） |

顺序：**P0 → P1 → P2 → P3 → P4**。P1 做完就能演示，P2 成本最低，P4 放最后。

---

## 1. P0：三个基础件（所有 AI 功能的地基）

### 1.1 EmbeddingClient（Java 重写）

- **mewhelp 源**：`app/knowledge/embedding.py:20 embed_texts(texts, *, client=None)`、`:45 embed_query(text)`、`:50 _post_with_retry`
- **VideoSite 目标**：`backend/src/main/java/com/videosite/service/ai/EmbeddingClient.java`
- **契约（照抄异常语义）**：
  - 调用失败/未配置 key → 抛 `EmbeddingUnavailable extends RuntimeException`
  - 解析校验：返回条数必须等于输入条数、向量维度必须等于配置值（mewhelp 的 `_parse(expected_dim)`）
  - 重试：`_post_with_retry` 是"3 次退避重试"，Java 用简单 for + sleep 即可
- **Java 实现要点**：
  ```java
  // OpenAI 兼容协议：POST {baseUrl}/v1/embeddings
  // body: {"model": "BAAI/bge-m3", "input": ["文本1", "文本2"], "encoding_format": "float"}
  // resp: {"data":[{"embedding":[...1024 个 float]}]}
  ```
  - HTTP 客户端用 Spring 6 自带 `RestClient`（不引新依赖）
  - `bge-m3` 维度 **1024**，配置里写死并校验
  - 批量上限：一次 ≤ 16 条（避免超长请求）
- **配置**（`application.yml`，全部走环境变量）：
  ```yaml
  ai:
    base-url: ${AI_BASE_URL:https://api.siliconflow.cn}
    api-key: ${AI_API_KEY:}
    embed-model: ${AI_EMBED_MODEL:BAAI/bge-m3}
    embed-dim: 1024
    rerank-model: ${AI_RERANK_MODEL:BAAI/bge-reranker-v2-m3}
    min-score: 0.55
  ```

### 1.2 RerankClient

- **mewhelp 源**：`app/knowledge/reranker.py:20 rerank(...)`、`:68 _parse`
- **VideoSite 目标**：`backend/.../service/ai/RerankClient.java`
- **契约**：`POST {baseUrl}/v1/rerank`，body `{"model":"BAAI/bge-reranker-v2-m3","query":"...","documents":["..."],"top_n":N}`，返回 `results:[{index, relevance_score}]` 按分降序，`index` 映射回原文档下标；未配 key → `RerankUnavailable`
- **降级**：调用方 catch 后**直接用 RRF 分数**（mewhelp 就是这么降级的，不要因重排失败让搜索报错）

### 1.3 VectorStore（不搬 Milvus）

- **mewhelp 源**：`app/knowledge/builder.py:85 MilvusKB`、`:148 search(query_vec, top_k)`——**只看它的"向量只当索引、正文回 MySQL"思想**，不搬 Milvus
- **VideoSite 方案**：新增迁移（`VideoSchemaMigration` + `schema.sql` 同步改）
  ```sql
  CREATE TABLE video_embeddings (
    video_id BIGINT PRIMARY KEY,
    model VARCHAR(64) NOT NULL,
    dim INT NOT NULL,
    vec TEXT NOT NULL,          -- JSON 数组，写入前做 L2 归一化
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
  );
  ```
  - Java 里余弦 = 点积（写入时归一化），`VideoEmbeddingService.search(float[] q, int topK)` 暴力算
  - 16~500 条视频量级，暴力是**微秒级**，不需要向量库
  - 生成时机：`AdminService.approveVideo()` 成功后异步生成（`@Async` 现成）；删除/下架时删行
  - 补齐入口：管理端加一个"重建全部向量"按钮，或启动时检查空表自动跑一次
  - **向量库决策（2026-12-11 定）**：远程服务器上虽然装了 Milvus 2.5.12（`/opt/milvus`，embedded etcd + minio，
    `milvus-standalone` 已停用三周），但**本期不引入**——3.8G 内存的机器只剩 ~1.4G 可用，Milvus 常驻 600–900MB
    会挤压后端和 MySQL；16~24 条向量也用不上它。若将来数据量上来，把检索抽成 `VectorIndex` 接口再换实现即可，
    业务代码不用动（当前**不**预先抽象，按 YAGNI）。

### 1.4 RRF 融合（纯算法，10 行）

- **mewhelp 源**：`app/knowledge/retriever.py:73 _HYBRID_TOP_N=50`、`:74 _RRF_K=60`、`:77 hybrid_search(...)` 三模式
- **VideoSite 目标**：`backend/.../service/ai/HybridRanker.java`
- **参数照抄**：每路各取 **Top-50**，`score(d) = Σ 1/(60 + rank_i(d))`
  - 你的库很小（16 条），Top-50 等于全量，但保留参数方便以后换量级
  - 三模式保留：`pure_bm25`（做降级/对照）、`hybrid`（不重排）、`hybrid_rerank`（线上默认）
- **BM25 那一路**：不要建 MySQL FULLTEXT。数据量小，直接在 Java 里算：分词用简单规则（中文按 2-gram + 英文按空格）→ 算 TF-IDF/BM25 即可；mewhelp 用 jieba，Java 侧用 `java.util` 手写 2-gram 就够。

---

## 2. P1：自然语言搜索（第一个可见效果的功能）

### 2.1 Query 解析（LLM → 结构化条件）

- **mewhelp 源**：`app/prompts/intent.py`（八类意图+JSON 输出）、`app/prompts/expand_prompt.py`（查询扩写）、`app/agent/workflow.py:61-72` 的节点顺序（coref→intent→route）
- **VideoSite 目标**：`AiSearchService.parse(String q)` → `SearchIntent`
  ```java
  record SearchIntent(
      List<String> keywords,      // ["原神", "攻略"]
      String sortBy,              // relevance|latest|views|likes|hot|duration|random
      Integer durationMinSeconds, // 可空："半小时以上的"
      String uploaderName,        // 可空："老番茄的"
      List<String> tags,          // 可空
      String explanation          // 给用户看的"我的理解"
  ) {}
  ```
- **Prompt 照抄结构**：system 说明"只输出 JSON、字段白名单、无法判断就留 null"，few-shot 3~5 条（mewhelp 的 intent prompt 就是这么写的）；**不要抄它的八类电商意图**，改成下面 6 个槽位
- **降级**：`AiSearchService` 任何异常 → 返回 `null` → 调用方走现有 `searchVideos(q)`（保证功能不瘫）

### 2.2 混合检索

- **mewhelp 源**：`app/knowledge/retriever.py:77 hybrid_search` 的整体流程（dense + BM25 → RRF → 可选重排 → `kb_min_score` 过滤 → 返回原文）
- **VideoSite 目标**：`AiSearchService.search(SearchIntent)`：
  1. 从 `SearchIntent` 拼条件（复用你现有的 `VideoService.buildSearchWrapper` 思路：`keyword LIKE`、`sortBy` 白名单、时长区间、作者名 → `uploaderId`）
  2. 若有关键词：并行做 ① 条件过滤出的候选集（SQL）② 向量检索（全量 Top-50）③ BM25 打分 → RRF 融合
  3. 若**没有**关键词（如"最近好看的视频"）：直接走条件 + 推荐逻辑，不走向量
  4. 重排：融合后取前 20 条，`RerankClient.rerank(q, titles+descriptions)`；失败就保留 RRF 序
- **接口**：`GET /api/search/smart?q=...&pageNum=1&pageSize=20`
  - 返回结构在现有分页基础上多两个字段：`intent`（解析结果）和 `degraded`（是否降级）
- **缓存/限流**（防成本失控）：
  - `Caffeine` 10 分钟，key = `q + pageNum`（项目已有 Caffeine 依赖）
  - 每用户每分钟 10 次（用 Caffeine `expireAfterWrite(1, MINUTES)` 做计数即可，不必引 Redis）
  - 同一 query 的解析结果缓存 30 分钟

### 2.3 前端

- **目标**：`frontend/src/views/Search.vue`
  - 顶部加一行"我的理解：关键词=原神 · 排序=最近 · 时长>30分钟"，每个 chip 可点掉（点掉后重新搜，不再走 LLM，直接用剩余条件）
  - 搜索框输入自然语言时走 `/api/search/smart`；输入普通关键词走现有 `/api/search`
  - 降级时显示一行灰色提示"智能理解不可用，已按关键词搜索"
- **目标**：`frontend/src/api/search.js` 增加 `smartSearch(params)`
- **测试**：`frontend/src/utils/__tests__/` 可选加解析结果渲染的单测

### 2.4 验收（照 AGENTS.md 的风格）

- 8 条自然语言 query 各点一遍，含一条"完全无法理解"和一条"无结果"
- 断网（把 `AI_API_KEY` 置空重启）→ 搜索仍可用，`degraded=true`
- 同一 query 连发 12 次 → 第 11 次起被限流并正常提示
- 后端测试补：`AiSearchServiceTest`（解析失败降级、缓存命中、限流触发）

---

## 3. P2：上传时标签/简介建议（0.5 天，最快见效）

- **mewhelp 源**：`app/topics/{taxonomy,service,labeling}.py` 的"标签体系 + 多标签输出 + 阈值"思路；`app/prompts/` 里的摘要 prompt（ch07）
- **VideoSite 目标**：
  - `AiSuggestService.suggest(title, description, category)` → `{suggestedTags:[...], suggestedDescription:"..."}`
  - 接口 `POST /api/videos/ai-suggest`（登录；接收标题+简介；返回建议；**只给建议不落库**）
  - `Upload.vue` 在标题/简介下面加一行 chip："AI 建议标签：原神 / 攻略 / 实况"（点击采纳 → 填进现有 tags 输入）
- **两个实现档位**：
  - 纯 LLM 版（半天）：一次 chat 调用，prompt 要求输出 JSON，标签限定在**你已定的标签集**里选
  - 分类器版（+1 天，可选）：把 `ch10` 的 RoBERTa 多标签搬到"视频类目分类"，但需要标注数据；**先不做**
- **不抄**：它的 17 类电商意图 taxonomy、训练脚本、411MB 模型

---

## 4. P3：审核辅助（只提示、不自动判）

- **mewhelp 源**：`ch10` 分类器（多标签 + 阈值校准）+ `ch09` 的"置信度闸"思想（`evals/calibrate_gate.py` 扫阈值定优）+ `ch04` 的规则库检索（回答"命中了哪条规则"）
- **VideoSite 目标**：`AiAuditService.assist(video)` → `{riskLevel: "low|medium|high", reasons:[...], ruleRefs:[...], suggestion: "通过|人工重点看"}`
  - 触发：上传完成（PENDING）后异步跑一次，结果写进 `videos.review_hint`（新列，JSON）
  - 管理端 `AdminVideos.vue` 的详情弹窗显示"AI 提示：疑似低质（0.62）/ 命中规则「标题与内容不符」"
  - **只做提示**：绝不自动驳回，阈值也不自动通过（你现有审核状态机不动）
- **规则库**：新建 `audit_rules` 表（`title, content, category`，管理端可维护 10~20 条），用 P0 的向量检索把"视频标题+简介"去查最相关的规则 → 把规则原文喂给 LLM 判断"是否违反"
- **评测（照抄 ch10 的验收方法）**：20 条手工金标（标题/简介 + 是否该拦），算 precision/recall；目标：**召回高、误杀低**，宁可"人工重点看"也不要误拦
- **不抄**：自动处置链路、17 类模型、Milvus

---

## 5. P4：站内 RAG 问答（放最后，依赖字幕）

- **mewhelp 源**：`app/knowledge/{chunking,retriever,faith}.py`（切分 + 检索 + 引用 + 防幻觉）、`app/prompts/flywheel.py` + `app/flywheel/`（低置信度落池 → 人工 → 回知识库）、`ch09` 的 review_queue
- **VideoSite 前置**：字幕（E）。没有字幕时退化为"视频标题+简介+弹幕"做语料，质量差，**建议出字幕后再做**
- **目标**：`VideoQaService.ask(videoId, question)` → `{answer, citations:[{startSeconds, text}]}`
  - 切分：按句群 200~400 字切，保留时间戳
  - 检索：P0 的 embedding + 余弦 Top-5；重排可选
  - 回答：prompt 强制"只依据给定片段，找不到就说不知道"（`faith.py` 的职责）
  - 前端：播放页右侧或下方问答框，引用可点击 seek 到对应时间（复用你弹幕的时间游标）
- **飞轮（可选，+1 天）**：问答低置信度 → `qa_review_queue` 表 → 管理端审核 → 通过后进"视频知识库"，下次优先命中（mewhelp 的 data flywheel 简化版）
- **不抄**：Langfuse（Java 侧用 `ai_audit_log` 表记录延迟/费用/结果即可）、CSAT 问卷 UI（用现有通知/弹窗）

---

## 6. 明确不搬的东西

| mewhelp 组件 | 不搬原因 | 替代 |
|---|---|---|
| Milvus / `MilvusKB` | 3.8G arm64 服务器装不下；16 条数据用不上（服务器上虽有 Milvus 2.5.12，但已停用且本期不引入） | `video_embeddings` 表 + 暴力余弦 |
| LangGraph / checkpointer / interrupt | Java 无对等物，复杂度高 | Spring `@Async` + 现有审核状态机 |
| 17 类电商意图 taxonomy | 与视频站无关 | 自定 8~12 个视频类目 |
| RoBERTa 411MB 模型 + 训练脚本 | 标注数据不足、部署成本高 | 先纯 LLM，数据够了再说 |
| Ch06 退款子流程、槽位暂停恢复 | 电商业务专属 | 无 |
| CSAT 问卷页 | 与社区通知体系重复 | 复用通知/弹窗 |
| jieba 分词 | Java 侧不值得引 | 2-gram + 英文空格切分 |

---

## 7. 成本与风险

- **成本**：一次搜索 ≈ 1 次 embedding（query，几十 token）+ 1 次 rerank（20 条短文本）+（可选）1 次 chat 解析。按 SiliconFlow 价格量级，**每天几百次搜索 ≈ 每天几毛钱**；P2/P3/P4 的大头是 LLM chat 调用，做了缓存后同样可控。要做的是**给每个功能加"每日调用上限"配置**，防止被刷。
- **风险 1：依赖外部 API** → 每个功能都有降级路径（搜索回退关键词、标签建议消失、审核辅助不显示、问答框禁用）。这是硬性验收项。
- **风险 2：向量表与视频状态不同步** → 向量生成放在审批通过后 + 定时对账（管理端"重建向量"按钮兜底）。
- **风险 3：Java 与 Python 参考实现语义漂移** → 每个 P 阶段先把 mewhelp 的**契约**（异常、返回结构、参数）抄成 Java 接口注释，再填实现；验收时对照 mewhelp 的 3 模式行为。
- **不做的事**：不引入 Python 服务、不引入新中间件、不改动现有审核/搜索的状态语义。

---

## 8. 执行顺序与每步验收

| 步骤 | 产出 | 验收（照 AGENTS.md） |
|---|---|---|
| P0.1 | `EmbeddingClient` + 单测（mock HTTP） | `mvn test` 通过；空 key 抛 `EmbeddingUnavailable` |
| P0.2 | `video_embeddings` 表（schema.sql + VideoSchemaMigration 同步） | 启动日志有迁移；`SHOW TABLES` 见新表 |
| P0.3 | `HybridRanker` + RRF 单测 | RRF 排序符合手算样例 |
| P1.1 | `AiSearchService` + `/api/search/smart` | 8 条 NL query；空 key 降级；限流生效 |
| P1.2 | `Search.vue` 我的理解 chip | `npm run verify` 绿；刷新后 chip 可点掉 |
| P2 | `/api/videos/ai-suggest` + Upload chip | 上传页点"AI 建议"有返回；失败无感 |
| P3 | `review_hint` 列 + 管理端提示 + 20 条金标评测 | 混淆矩阵 + 抽查 10 条 |
| P4 | 字幕语料 + `VideoQaService` + 引用角标 | 10 个问题，引用可 seek，答不出说不知道 |

每步都跑 `pwsh scripts/verify.ps1` 再提交；分步 commit，便于回滚。

---

## 9. 待接入 AI 能力（进度标记）

| 能力 | 状态 | 说明 |
|---|---|---|
| 画面审核（视觉模型：缩略图/画面识别风险） | **待 key** | 需视觉模型 key；无 key 时先搁置，不写依赖外部模型的实现。ch27 不依赖外部模型，视觉模型能力等 key 到后再补 |

> 2026-12-13 记录：画面审核先搁置，等视觉模型 key；移植清单中已标「待 key」。
> ch27 优先不依赖外部模型的方向：内容发现（标签体系）或内容治理（举报 + 敏感词过滤）二选一。
> 补充事实：`docs/data-model.md` 无 tags 表、`schema.sql` 无 tags 字段，内容发现目前只做到 ch25「往描述塞 `#标签`」，是描述级而非真标签体系，尚未完成。