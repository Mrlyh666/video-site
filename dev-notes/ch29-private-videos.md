# ch29 私密视频（visibility 列 + 全公开路径过滤 + 前端管理）

> 目标：用户可上传私密视频（仅自己可见），默认进审核；私密不参与一切公开路径；作者可一键转公开（审核通过后即时生效）。
> 定位：审核状态机不动（上传一律 PENDING），`visibility` 与 `review_status` 正交——审核管「内容能不能公开」，可见性管「作不公开给所有人看」。
> 一句话原则：**完整公开谓词 `is_deleted=0 && is_hidden=0 && review_status='APPROVED' && visibility='PUBLIC'`**，所有公开读路径共用；非作者访问 PRIVATE 与「视频不存在」同响应（防探测）。

## 1. 设计决定（和 spec 的偏差要写清楚）

| 项 | 备选方案 | 实际实现 | 为什么 |
|---|---|---|---|
| 可见性存储 | 布尔 is_private | `videos.visibility` / `video_uploads.visibility` VARCHAR(16)，`Visibility` 常量类白名单校验 | 与审核状态正交、可扩展（将来直播/仅粉丝等枚举值不用改表结构） |
| 防探测 | 提示「无权限」 | detail/stream/转公开对非作者一律与「视频不存在」同文案（detail 返回 null 走 VideoController.java:128-135 既有映射；stream 空 404） | 「存在但无权」本身就是信息泄露 |
| 转公开时合集关联 | 保留 | PRIVATE→PUBLIC 删 `video_collections` 关联；PUBLIC→PRIVATE 不动 | 私密可能从合集页泄露；转公开再转回来不该让用户重加合集 |
| 上传缺省 visibility | 报 400 | 非法/缺省回落 PUBLIC（init 与 merge 双入口一致） | 宽容缺省，旧客户端零改动 |
| 私密视频播放 | 裸流 + Referer 判断 | PRIVATE 不走裸流入口，预览一律凭 5 分钟一次性 ticket（`POST /api/videos/{id}/preview-ticket`，作者/管理员） | 裸流无法可靠鉴权，票据方案复用 ch21 已验证机制 |
| 收藏夹分组 | 对本人显示 PRIVATE | 对收藏者本人也隐藏（完整公开谓词） | B 站同行为；收藏夹可能被分享 |
| 前端文案/前置条件 | 各组件各写一份 | 抽 `utils/visibility.js`（flipToPublicDisabledReason / cardStatusTags / uploadSuccessMessage）+ 12 个 Vitest | 与后端校验文案逐字一致，改一处不会漏 |

## 2. 改动清单（8 个任务，各一个 commit）

| 任务 | commit | 内容 |
|---|---|---|
| T1 数据模型 | `f41dbaf` | `videos`/`video_uploads` 加 `visibility` 列（schema.sql + `VideoSchemaMigration` 幂等迁移 + 存量回填 PUBLIC）、`common/Visibility.java`、实体与 DTO 字段 |
| T2 上传链路 | `517fc71` | `ChunkedUploadService.init/merge` 暂存/透传 visibility（照 tags 的生命周期）、`VideoService.finalizeVideo` 第 8 参 |
| T3 作者可见 + 转公开 | `bc3e8d2` | `getVideoDetail`/`getVideoStreamResource` 谓词加 PRIVATE-作者例外；新增 `flipVisibility`（事务 + 清 recommendations 缓存）+ `POST /api/videos/{id}/visibility`；10 个单测 |
| T4 公开读路径 | `bede147` | `VideoMapper` 自定义 SQL 加 `AND v.visibility='PUBLIC'`；`getVideoList` 两重载、`searchVideos`、`aiSearch`（语义候选集 + 关键词兜底两处）、`getRecommendations`、`getVideosByUploaderId` 非作者分支全部补谓词 |
| T5 合集/收藏夹/标签云 | `d204784` | `CollectionService.getCollectionVideos`、`CollectService.getGroupVideos`、`VideoTagService.listDistinct/countVideosByTag` 换完整公开谓词（顺带修掉待审视频在公开合集的既有泄露） |
| T6 互动守卫 + 通知文案 | `b1c5133`（9e0ba0e 并入） | 评论/弹幕谓词加 visibility；点赞/收藏 toggle 前加「视频不存在或已下架」校验；审核通知文案区分（PRIVATE → 「已设为私密，可在我的主页管理」） |
| T7 前端 | 本次提交 | 见下 |
| T8 文档 + 验收 | 本次提交 | 本文件、docs/*、pitfalls 7.4/7.5/8.11、`scripts/e2e-ch29.ps1` |

T7 前端（`frontend/src/`）：

- `api/video.js`：新增 `flipVisibility(videoId, visibility)` → `POST /api/videos/{id}/visibility`。
- `api/upload.js`：init/merge 透传 `visibility`。
- `views/Upload.vue`：可见性单选（默认公开），随 tags 一起提交；成功提示按可见性区分（私密 → 「已上传（私密）…审核通过后可在主页转公开」）。
- `views/UserProfile.vue`：私密区——徽标 + 转公开/设私密按钮 + 确认框；仅本人主页显示。
- `views/VideoPlayer.vue`：私密徽标 + 开关按钮；票据请求条件扩为 `owner && (reviewStatus!=='APPROVED' || visibility==='PRIVATE')`。
- `components/VideoCard.vue`、`views/admin/AdminVideos.vue`：私密徽标（复用 `cardStatusTags`，下架 > 审核中/已驳回，私密徽标可并存）。
- `utils/visibility.js`（新增）+ `utils/__tests__/visibility.test.js`（12 个测试）。

## 3. 关键实现点

- **公开谓词只有一种写法**：wrapper 用 `.eq(Video::getVisibility, Visibility.PUBLIC)`，自定义 SQL 直接拼 `AND v.visibility='PUBLIC'`；T4/T5 把搜索、aiSearch、推荐、主页非作者分支、合集、收藏夹、标签云全部过了一遍，测试用 ArgumentCaptor 断言参数含 "PUBLIC"。
- **防探测的实现层次在 service**：非作者访问 PRIVATE → service 返回 null / 抛同文案异常，controller 不新造消息，响应与「视频不存在」逐字节一致（T3 报告有反探测自检清单）。
- **flipVisibility 两个方向都清 `recommendations` 缓存**（对齐 deleteVideo 的 CacheManager 写法）；转公开前置校验顺序：非法 target → 不存在/非作者 → 未 APPROVED → 已下架。
- **审核链路零改动**：带 visibility 上传仍 PENDING；管理员审批通过后 PRIVATE 视频仍是 PRIVATE，由作者自己决定何时公开。
- **AI 配置损坏不阻断审批**：`AdminService.refreshEmbedding` 的 `isEnabled()` 挪进 try（pitfalls 8.11，E2E 阶段发现的既有 bug）。

## 4. 接口

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| POST | `/api/videos/{id}/visibility` | 登录（**仅作者**） | body `{"visibility":"PUBLIC"\|"PRIVATE"}`；转公开要求 APPROVED 且未下架（「审核通过后才能公开」/「已下架视频不能公开」）；非作者与不存在同回「视频不存在」；两个方向都清推荐缓存 |

失败语义沿用仓库约定：业务错误 HTTP 200 + `code:500`；未登录 401。上传 `init`/`merge` 的 `visibility` 字段非法/缺省回落 PUBLIC，不报 400。

## 5. 验证证据（2026-12-15，本机 worktree 后端 8080 + dev 库 192.168.1.101）

- 全量门禁 `verify.ps1` → **`ALL CHECKS PASSED`（EXIT=0）**；后端 `Tests run: 368, Failures: 0, Errors: 0, Skipped: 1`（Skipped 为门控的 golden eval）；前端 `Test Files 7 passed / Tests 80 passed`（含 `visibility.test.js` 12 个）+ `built in 18.37s`。
- API 级 E2E（`scripts/e2e-ch29.ps1`，**22 步全 PASS**）：注册 A/B → A 上传（init visibility=PRIVATE → 分片 → merge）→ 作者主页列表显示 PRIVATE+PENDING → 作者详情可见 → B/匿名详情被拒（「视频不存在」）→ B 看不到 A 主页与公开列表 → 非作者转公开被拒（防探测）→ PENDING 转公开被拒（「审核通过后才能公开」）→ **管理员审批通过** → 作者转公开 200 → B 详情可见 PUBLIC → 进公开列表 → 作者转私密 → B 再不可见。清理在 `finally`：video 48 + users 26/27 全部 code=200，只读查询确认无 ch29 残留。
- E2E 揪出并修复 2 个问题（都已提交）：
  1. **我写坏的**：`VideoService.toResponseList` 漏 `setVisibility`（VideoService.java:680）——单测只盖了 toResponse 单路径，列表路径漏字段，前端主页私密区拿不到 visibility。E2E 第 9 步钉住。
  2. **既有 bug（非 ch29 引入）**：`AdminService.refreshEmbedding` 把 `isEnabled()` 放在 try 外，AI 配置密文损坏（共享库密文本机密钥不匹配，`AEADBadTagException`）时审批直接 500，违背其 javadoc 的 best-effort 承诺。修复 + 新增 `test_approveVideo_brokenAiConfigDoesNotBreakApproval`。

## 6. 已知限制

- 共享库 `app_config` 的 AI 密文本机解不开（密钥来源不明，主工作区/工作区两把密钥都不匹配）：AI 审核/向量化在本机降级为规则命中。审批链路已对密文损坏免疫（8.11），但 AI 能力在本机恢复需要找回原密钥或重存 api-key。
- E2E 为 API 级，未做浏览器端到端（本会话无浏览器工具）；播放页票据逻辑由单测 + 代码走查覆盖。
- e2e 脚本面向 PS 5.1，含中文，必须带 BOM 运行（pitfalls 7.4）；响应用 `HttpWebRequest` 手动 UTF-8 解码（pitfalls 7.5）。
- 转公开清的是服务端 recommendations 缓存，CDN/客户端侧缓存不在本章范围。

## 7. 学到的

1. 「防探测」要落到响应字节层面：service 层返回 null、复用既有错误映射，比在 controller 里拼一个「长得一样」的消息可靠。
2. 给列表 DTO 加字段要检查**所有** toResponse 出口（单个 vs 分页两个方法）；单测只测被引路径时列表路径会漏——这正是 AGENTS.md §1「只跑 test 不够」的后端变体。
3. best-effort 的 try 边界必须罩住「是否启用」检查本身（pitfalls 8.11），否则配置一坏，最好的降级设计也救不了主链路。
4. E2E 脚本从第一版就把清理放进 `finally`：这轮 approve 500 时清理照常执行，没泄漏数据（7.2 的教训制度化）。
5. PS 5.1 三连坑：无 BOM UTF-8 源码（7.4）、apply_patch 会再剥 BOM、无 charset 响应体按 Latin-1 解码（7.5）——E2E 工具链的中文断言必须手动 UTF-8。

## 8. 后续小改动：主页「私密」标签页（用户反馈）

用户要求私密视频像合集一样有专属栏位，而不是混在投稿视频里只带徽章。

- 后端：`GET /api/users/{id}/videos` 新增可选参数 `visibility`——**仅作者本人传 PRIVATE 时生效**（"私密"标签页数据源），非作者传参一律忽略（公开谓词本就只放行 PUBLIC，参数不生效即防探测）。`getVideosByUploaderId` 加 5 参重载，旧签名委托。
- 前端：UserProfile tabs 改 computed，「私密」插在「投稿视频」后（仅 isOwner）；独立分页 privatePageNum/privateTotal；切 tab 懒加载；转公开/撤下后刷新当前列表。
- 教训：列表页内嵌"过滤视图"不要直接 filter 当前页数据——分页会漏；要么后端加过滤参数，要么拉全量。
