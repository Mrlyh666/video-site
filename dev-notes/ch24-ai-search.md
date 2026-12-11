# 第二十四章：AI 智能搜索（P0 向量检索）

> 本章的"参考项目"是 [mewhelp（喵帮忙）](https://atomgit.com/2601_95863559/mewhelp) 的 RAG 骨架。
> 完整移植评估见 [docs/ai-features-porting-plan.md](../docs/ai-features-porting-plan.md)；
> 本章只做其中排在第一位的 **R2 语义检索**，且明确砍掉 Milvus / LangChain / LangGraph。

## 本章要求

1. 搜索不再是纯 `LIKE`：输入"BGM 很好听"这类描述性查询也能找到相关视频。
2. 不引入向量数据库（服务器 arm64 + 3.8G 内存跑不动 Milvus），数据量在千条以内够用。
3. **AI 必须可降级**：没配 key、限流、超时时，搜索退回现有的 MySQL 全文 + 标题匹配，功能不挂。

## 设计取舍

| mewhelp 的做法 | 本章的做法 | 为什么 |
|---|---|---|
| Milvus 双写 + 定时全量同步 | 向量以 JSON 存 MySQL 的 `video_embeddings` 表，Java 里点积 | 千条视频全表载入 < 10ms，省一个中间件 |
| BAAI/bge-m3（本地 GPU）+ SiliconFlow 精排 | 阿里云 `text-embedding-v4`（1024 维）+ 可选 SiliconFlow bge-reranker | 本地无 GPU；两个 API 都有 OpenAI 兼容协议 |
| dense + BM25 + RRF 三路 | 向量一路 + 现有 MySQL `LIKE` 一路，用 RRF 融合 | 博客站没有 BM25 索引，`LIKE` 就是现成的关键词那一路 |
| `kb_min_score=0.55` 挡掉低分 | 相同语义：低于阈值的向量结果直接丢弃 | 避免"什么都没命中"时返回一堆无关结果 |
| 意图识别、LangGraph、槽位 | 不做 | 那是客服机器人要的，视频搜索不需要 |

## 实现清单

| 文件 | 作用 |
|---|---|
| `backend/src/main/java/com/videosite/service/ai/AiTransport.java` | HTTP 抽象（接口 + Response 记录），测试注入假实现 |
| `.../service/ai/JdkHttpTransport.java` | `java.net.http` 实现，读超时 30s |
| `.../service/ai/AiUnavailableException.java` | AI 不可用（缺 key / 限流 / 超时），调用方据此降级 |
| `.../service/ai/EmbeddingClient.java` | 批量向量化，一次最多 16 条，**返回即归一化** |
| `.../service/ai/RerankClient.java` | 可选精排（SiliconFlow `/v1/rerank`），失败保留 RRF 顺序 |
| `.../service/ai/HybridRanker.java` | RRF 融合（k=60），每路最多取 50 条 |
| `.../service/ai/VideoEmbeddingService.java` | 视频向量入库 + 语义检索（`vec` JSON → 点积 → topK） |
| `.../entity/VideoEmbedding.java`、`mapper/VideoEmbeddingMapper.java` | 向量表读写 |
| `backend/src/main/resources/schema.sql` | `video_embeddings` 建表（+ `VideoSchemaMigration` 幂等补建） |
| `backend/src/main/resources/application.yml` | `ai.*` 配置，全部读环境变量，缺省为空 → 自动降级 |
| `backend/src/main/java/com/videosite/config/AiConfig.java` | 装配上面的 bean |
| 测试 | `EmbeddingClientTest`(6) / `RerankClientTest`(4) / `HybridRankerTest`(5) / `VideoEmbeddingServiceTest`(7) |

## 自动向量化（审核钩子）

`AdminService` 里新增两个 best-effort 钩子，AI 挂了只打 WARN，绝不影响审核结果：

| 时机 | 动作 | 代码 |
|---|---|---|
| 审核通过（单个 / 批量） | `videoEmbeddingService.indexVideo(video)` 写入/覆盖向量 | `AdminService.approveVideo`、`approveVideos` 末尾 `refreshEmbedding(video)` |
| 审核驳回 | `videoEmbeddingService.delete(videoId)` 删向量 | `AdminService.rejectVideo` 末尾 `dropEmbedding(videoId)` |
| 下架（is_hidden=1） | **不删**：搜索结果按可见性过滤，临时下架再上架不必重新调 embedding | — |
| 硬删视频 | 依赖 `video_embeddings` 外键 `ON DELETE CASCADE` | — |

## 环境变量

```bash
# 本地实测用的（SiliconFlow）
AI_EMBED_BASE_URL=https://api.siliconflow.cn/v1
AI_EMBED_API_KEY=sk-xxx
AI_EMBED_MODEL=BAAI/bge-m3
AI_EMBED_DIM=1024
# 可选：精排（不配就不精排）
AI_RERANK_BASE_URL=https://api.siliconflow.cn/v1
AI_RERANK_API_KEY=sk-yyy
AI_RERANK_MODEL=BAAI/bge-reranker-v2-m3
```

本地开发时把 key 写进**仓库根目录**的 `.env.local`（已被 `.gitignore` 忽略），
后端用 `$env:` 或 `.env.local` 注入后用 `mvn spring-boot:run` 起——不要把 key 写进仓库。

## 踩坑记录

1. **`dot` 方法忘了定义**：先写了调用、后写实现，编译报 `找不到符号 dot(float[],float[])`。已补为 `static double dot(...)`。
2. **Mockito 泛型推断**：`when(mapper.selectById(1L))` 在 `BaseMapper<T>` 上会被推断成别的实体类型；测试里统一用 `List<Video>` 构造入参、`any(VideoEmbedding.class)` 规避。
3. **测试里 TableInfo 缓存**：Lambda 查询需要 MyBatis-Plus 元数据预热，参照 `AdminServiceTest` 用 `@BeforeAll` + `TableInfoHelper.initTableInfo` 注册新实体。
4. **`indexAll` 原来没在入口判 `isEnabled()`**：单测暴露出来后已加，并给 `embedAll` 包了 try/catch——批量失败不该让整轮上传报错。
5. **`search` 在禁用时抛异常 vs 返回空**：改成返回空列表，让调用方永远不需要 try/catch（接口层不需要知道 AI 状态）。
7. **审核接口是 `PUT` 不是 `POST`**：实测用 `POST /api/admin/videos/9/approve` 返回 500「服务器内部错误」，真实原因是 `HttpRequestMethodNotSupportedException` 落到了兜底 `Exception` handler。已在 `GlobalExceptionHandler` 补 405 映射。
8. **curl 里写中文 JSON 会被转成问号**：PowerShell `Set-Content -Encoding ascii` 存请求体，中文变成 `?`，驳回原因写进库是乱码（测试数据，已随通知一起清掉）。要传中文用 `-Encoding utf8` 或直接 UTF-8 文件。
9. **MCP `db.query` 白名单没跟上新表**：`video_embeddings` 是本章新建的，`tools/mcp-videoserver/server.mjs` 的 `ALLOWED_TABLES` 还是 14 张旧表，查询被拒。补表名后需重启 DSH 才生效（stdio 子进程在启动时拉起）。

## 验证

- 后端全量：`Tests run: 226, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
- 前端：`npm run test` 60 passed；`npm run build` 17.94s（`scripts\verify.ps1` 末行 `ALL CHECKS PASSED`，`EXIT=0`）。
- 真实 AI 端到端（key 配在 `.env.local`，SiliconFlow `BAAI/bge-m3` dim 1024 + `BAAI/bge-reranker-v2-m3`）：
  - `POST /api/admin/ai/index` → `{"code":200,"data":16}`，16 条已过审视频写入 `video_embeddings`。
  - 「怎么遍历集合」：关键词检索 total=0；`ai_search` total=16，首条 `集合进阶-04-List中常见的方法和五种遍历方式(17)`。
  - 「下载工具怎么用」：关键词 0；首条 `2025.5.1 IDM安装和使用教程(8)`。
  - 「人工智能有哪些使用场景」：关键词 0；首条 `DeepSeek多个应用场景讲解(6)`。
  - 边界：空 keyword → `total=0` 空页；101 字符 → `{"code":400,"message":"搜索关键词过长，最多100字符"}`。
- 浏览器实测：以 testuser 登录，`/search?keyword=怎么遍历集合` → 「综合」chip 显示「找到 16 个视频」，首屏正是遍历/迭代器相关视频；切「最新发布」→ 请求 `/api/videos/search?...&sortBy=latest` 命中 0 条，页面进入「热门视频」兜底空态（设计如此：语义排序只对「综合」生效）。验证后已清除该标签页的 testuser 登录态。
- 自动向量化实测（video 9「美丽人生」，上传者 testuser）：先删掉该视频向量 → `PUT /api/admin/videos/9/approve` → `video_embeddings` 重新出现（`BAAI/bge-m3` / dim 1024）；`PUT .../reject`（带原因）→ 向量被删除（`embed_9=0`，`review_status=REJECTED`）；再 `approve` 恢复 → `APPROVED`、`review_reason=NULL`、`embed_9=1`。三条约等于"通过写、驳回删、恢复再写"。
- 测试数据已清理：本轮产生的 3 条通知（2×video_approved + 1×video_rejected，id 53–55）已删除；视频 9 上还剩 6 条 2026-10-31 的历史 `video_hidden` 通知，不是本轮产生的，未动。
- 40x 语义修正：`POST /api/admin/videos/9/approve` 现在是 `http=405 {"code":405,"message":"请求方法不支持：POST"}`（原来 500）。

## 未做（按移植清单顺延）

- R1 自动打标（审核辅助）、R4 ASR、R5 飞轮，AI 调用一律 `AiUnavailableException` 降级。
- 前端只在「综合」排序下走 `/api/videos/ai-search`；「最新发布 / 最多播放」仍走原 `/api/videos/search`（语义排序对它们没有意义）。`/api/videos/search` 本身未改。