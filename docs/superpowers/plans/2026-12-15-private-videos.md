# 私密视频功能实现计划（ch29）

- **Spec**: `docs/superpowers/specs/2026-12-15-private-videos-design.md`（已提交，设计已由用户批准）
- **Goal**: 用户可上传私密视频（仅自己可见），默认进审核；私密不参与一切公开路径；作者可一键转公开（审核通过后即时生效）。
- **Architecture**: Spring Boot 3.5 单体 + MyBatis-Plus + MySQL；Vue 3 + Element Plus。`videos` 表加 `visibility` 列（PUBLIC/PRIVATE），不动审核状态机。
- **Tech Stack**: Java 17 / MyBatis-Plus 3.5.17 / Mockito 单测（无 DB）；Vitest。

## Global Constraints

- 全量验收：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`，末行 `ALL CHECKS PASSED`，退出码 0。
- 后端单测：`cd backend; $env:MYSQL_PASSWORD='1234'; mvn -gs settings.xml test`，报告贴真实 `Tests run:` 汇总行。
- 前端：`cd frontend; npm run verify`（= test + build，只跑 test 不够）。
- 禁止改动：审核状态机（上传一律 PENDING）、`is_hidden` 语义、`PreviewTicketService` TTL（5 分钟）。
- 每个任务独立 commit；测试先红后绿（schema 任务除外，见 T1）。
- 完整公开谓词：`is_deleted=0 && is_hidden=0 && review_status='APPROVED' && visibility='PUBLIC'`（是否抽公共方法由实现者定，见 spec §11）。

## Review Focus

按输入类别给失败模式，每类至少一个测试钉住：

1. **非作者访问私密视频**（详情 / 流 / 预览票）→ 响应必须与「视频不存在」完全一致（body 层面不可区分；沿用仓库 HTTP200 + code 契约，见 VideoController.java:128-135 现有映射）。
2. **公开读路径遗漏** → 搜索、aiSearch（语义候选集 + 关键词兜底两处）、推荐、作者主页非作者分支、合集、收藏夹分组、标签云，逐一断言排除 PRIVATE。
3. **转公开前置条件** → PENDING/REJECTED 拒绝（"审核通过后才能公开"）；is_hidden=1 拒绝（"已下架视频不能公开"）；非作者/不存在拒绝（"视频不存在"）；成功时清收藏夹关联 + 驱逐 recommendations 缓存。
4. **审核链路不变** → 上传带 visibility 仍 PENDING；审核通过通知文案区分（"你上传的视频《xx》审核通过，已公开" / "…已设为私密，可在我的主页管理"）。
5. **互动守卫** → 对 PRIVATE（及 PENDING）视频评论/弹幕/点赞/收藏一律拒绝，消息与现有"视频不存在或已下架"风格一致。

## Task 1: 数据模型 + 实体 + Visibility 常量

**Files**:
- Modify: `backend/src/main/java/com/videosite/config/VideoSchemaMigration.java`、`backend/src/main/resources/schema.sql`
- Modify: `backend/src/main/java/com/videosite/entity/Video.java`、`entity/VideoUpload.java`（放 tags 字段旁，VideoUpload.java:47）
- Modify: `backend/src/main/java/com/videosite/dto/VideoListResponse.java`、`dto/VideoDetailResponse.java`
- Create: `backend/src/main/java/com/videosite/common/Visibility.java`

**Interfaces**:
- `Visibility.PUBLIC = "PUBLIC"`、`Visibility.PRIVATE = "PRIVATE"`、`static boolean isValid(String)`。
- `videos.visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC'`；`video_uploads.visibility` 同构（无 DEFAULT，由 Java 兜底）。迁移回填 `UPDATE videos SET visibility='PUBLIC' WHERE visibility IS NULL`，照现有幂等写法（information_schema 判列存在）。
- 两个实体加 `visibility` 字段（MyBatis-Plus 驼峰映射），两个 Response DTO 加 `visibility`。

**Steps**:
1. 写 schema.sql + 迁移 + 实体 + DTO + Visibility。
2. 本任务无新行为，TDD 不适用；验证 = 全量后端单测绿（现有套件不破）+ `mvn -q -gs settings.xml compile` 无错。
3. Commit: `ch29: videos/video_uploads 加 visibility 列 + Visibility 常量`。

## Task 2: 上传链路带 visibility

**Files**:
- Modify: `backend/src/main/java/com/videosite/service/ChunkedUploadService.java`（init :73-141 暂存；merge :197-247 透传，照 tags 的 :234-236 模式）
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`（finalizeVideo 加第 8 参 visibility 并 set 到 Video）
- Modify: 上传相关 Request DTO（init/merge 的，加 `visibility` 字段，照 tags 字段的位置与校验风格）

**Interfaces**:
- `finalizeVideo(Path mergedFile, String originalFilename, String title, String description, Long uploaderId, Long collectionId, List<String> tags, String visibility)`。
- DTO 字段 `visibility`：可空；`Visibility.isValid` 校验，非法/缺省 → PUBLIC（宽容缺省，不 400）。
- 暂存到 `video_uploads.visibility`（init 写入，merge 读出传给 finalizeVideo；与 tags 同生命周期）。

**Steps**:
1. 红：ChunkedUploadServiceTest 加 `test_init_storesVisibility` / `test_merge_passesVisibilityToFinalize`（ArgumentCaptor 捕 VideoUpload / finalizeVideo 参数，断言 PRIVATE 透传）。
2. 红：VideoServiceTest 加 `test_finalizeVideo_setsVisibility`（捕 Video 断言 visibility=PRIVATE、reviewStatus=PENDING 不变）。
3. 跑 `mvn -gs settings.xml test -Dtest=ChunkedUploadServiceTest,VideoServiceTest` 确认红。
4. 实现 init/merge/finalize 透传 + DTO 字段。
5. 跑同上确认绿；全量套件绿。
6. Commit: `ch29: 上传链路支持 visibility 暂存与落库`。

## Task 3: 详情/流的作者可见 + 转公开端点

**Files**:
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`（getVideoDetail、getVideoStreamResource 谓词加 `or 自己的 PRIVATE`；新增 flipVisibility）
- Modify: `backend/src/main/java/com/videosite/controller/VideoController.java`（detail :128-135 保持；新增端点）
- Modify: `backend/src/main/java/com/videosite/dto/VideoDetailResponse.java`（T1 已加字段，此处确认 toResponse 填充）

**Interfaces**:
- `public void flipVisibility(Long videoId, Long userId, String targetVisibility)`：
  - 视频（未删）不存在或非作者 → `IllegalArgumentException("视频不存在")`
  - PRIVATE→PUBLIC 且 reviewStatus != APPROVED → `IllegalArgumentException("审核通过后才能公开")`
  - PRIVATE→PUBLIC 且 isHidden=1 → `IllegalArgumentException("已下架视频不能公开")`
  - 成功：更新 visibility；PRIVATE→PUBLIC 时删除该视频的 video_collections 关联行（照已有 mapper 用法）+ 驱逐 `recommendations` 缓存（照 deleteVideo:672 的 CacheManager 用法）；PUBLIC→PRIVATE 只改列。
- `POST /api/videos/{id}/visibility`，body `{"visibility":"PUBLIC|PRIVATE"}`，登录，返回 `Result.success()`；非法 visibility → `Result.error("visibility 非法")`。
- getVideoDetail/getVideoStreamResource：PRIVATE 且非作者 → 与"视频不存在"同一返回（detail 返回 null 走现有 128-135 映射；stream 抛同一业务异常）。作者预览自己的 PRIVATE 不增加播放量（沿用现有逻辑）。

**Steps**:
1. 红：VideoServiceTest —— `test_getVideoDetail_private_nonOwner_returnsNull`、`test_getVideoDetail_private_owner_visible`、`test_getVideoStreamResource_private_nonOwner_rejected`、`test_flipVisibility_publicToPrivate_removesCollectionLinksAndEvictsCache`、`test_flipVisibility_privateToPublic_approved_succeeds`、`test_flipVisibility_privateToPublic_pending_rejectedWithMessage`、`test_flipVisibility_privateToPublic_hidden_rejectedWithMessage`、`test_flipVisibility_notOwner_throwsVideoNotFound`。
2. 跑 -Dtest=VideoServiceTest 确认红（新方法不存在先编译失败，属预期红灯，写完实现再跑）。
3. 实现谓词扩展 + flipVisibility + 端点。
4. VideoControllerTest（如有）补端点测试：成功 / 非法 visibility / 未登录 401（照现有 controller 测试模式；没有就跳过 controller 层，service 已盖）。
5. 全量套件绿。Commit: `ch29: 私密视频作者可见 + 转公开接口`。

## Task 4: VideoService 公开读路径 + 自定义 SQL 过滤

**Files**:
- Modify: `backend/src/main/java/com/videosite/mapper/VideoMapper.java:32`（自定义 SQL 补 `AND v.visibility = 'PUBLIC'`）
- Modify: `backend/src/main/java/com/videosite/service/VideoService.java`：getVideoList 两个重载、searchVideos、aiSearch（语义候选集过滤 + 关键词兜底两处）、getRecommendations、getVideosByUploaderId 非作者分支

**Interfaces**:
- 所有公开查询的 WHERE 增加 `visibility='PUBLIC'`（wrapper 用 `.eq(Video::getVisibility, Visibility.PUBLIC)`；自定义 SQL 直接拼条件）。
- getVideosByUploaderId：作者本人查自己 → 不加（私密出现在自己的主页私密区）；非作者 → 加完整公开谓词。
- aiSearch：语义检索出的候选 id 集合再过一道 visibility（内存过滤或 SQL 二次过滤，实现者选）；关键词兜底路径同样加。

**Steps**:
1. 红：VideoServiceTest 按现有 wrapper 断言模式（VideoServiceTest.java:563-593，ArgumentCaptor + getParamNameValuePairs().containsValue("PUBLIC") / getExpression() 查 sql 片段）给上述每个路径各写一个 `test_xxx_excludesPrivate`。
2. 跑 -Dtest=VideoServiceTest 红一句（先确认测试真的在测）。
3. 实现。绿。全量套件绿。
4. Commit: `ch29: 公开读路径过滤私密视频`。

## Task 5: 合集 / 收藏夹 / 标签云过滤

**Files**:
- Modify: `backend/src/main/java/com/videosite/service/CollectionService.java:203-244`（getCollectionVideos：现有只滤 isHidden → 换完整公开谓词，顺带修待审视频在公开合集泄露）
- Modify: `backend/src/main/java/com/videosite/service/CollectService.java:179-209`（getGroupVideos 加完整公开谓词——对收藏者本人也隐藏 PRIVATE，B 站同行为；修 PENDING/REJECTED 泄露）
- Modify: `backend/src/main/java/com/videosite/service/VideoTagService.java:82-94、97-100`（listDistinct / countVideosByTag 显式 join videos + 完整公开谓词）

**Interfaces**:
- 三个服务查询结果 = 完整公开谓词；标签云计数与列表一致（数量为 0 的标签自然不出现或由调用方过滤，与现有行为衔接）。

**Steps**:
1. 红：CollectionServiceTest / CollectServiceTest / VideoTagServiceTest 各加 `test_xxx_excludesPrivate`（+ 待审/下架排除断言，用 containsValue("PUBLIC")/"APPROVED" 模式）。
2. 红一句 → 实现 → 绿 → 全量绿。
3. Commit: `ch29: 合集/收藏夹/标签云过滤私密与未过审视频`。

## Task 6: 互动守卫 + 通知文案

**Files**:
- Modify: `backend/src/main/java/com/videosite/service/CommentService.java:49`、`DanmakuService.java:53`（谓词加 visibility）
- Modify: `backend/src/main/java/com/videosite/service/LikeService.java:41-69`、`CollectService.java:60-100`（toggle 前加可见性校验，新增）
- Modify: `backend/src/main/java/com/videosite/service/AdminService.java:480-481、509-510`（两处通知文案）

**Interfaces**:
- 点赞/收藏守卫消息：`"视频不存在或已下架"`（与评论/弹幕现文案一致风格）。
- 通知文案：通过 → "你上传的视频《%s》审核通过，已公开"；设私密 → "你上传的视频《%s》已设为私密，可在我的主页管理"。

**Steps**:
1. 红：CommentServiceTest / DanmakuServiceTest 加 `test_xxx_privateVideo_rejected`；LikeServiceTest / CollectServiceTest 加 `test_toggle_onPrivateVideo_rejected`。
2. 红 → 实现 → 绿 → 全量绿。
3. Commit: `ch29: 互动守卫 + 审核通知文案区分`。

## Task 7: 前端

**Files**:
- Modify: `frontend/src/views/Upload.vue`（可见性单选：公开/私密，默认公开，随 tags 一起提交）
- Modify: `frontend/src/api/upload.js` 或对应 api 模块（init/merge 带 visibility，照 tags 参数）
- Modify: `frontend/src/views/UserProfile.vue`（私密区：徽标 + 转公开/设私密按钮 + 确认框；自己主页才显示）
- Modify: `frontend/src/views/VideoPlayer.vue`（私密徽标 + 开关按钮；票据请求条件 :592-594 扩为 `owner && (reviewStatus!=='APPROVED' || visibility==='PRIVATE')`）
- Modify: `frontend/src/components/VideoCard.vue`、`frontend/src/views/AdminVideos.vue`（私密徽标，照现有徽标样式）
- Modify: `frontend/src/api/video.js`（`flipVisibility(videoId, visibility)`）

**Interfaces**:
- `flipVisibility(videoId, visibility)` → POST `/api/videos/${id}/visibility`。
- 上传成功提示区分：私密 → "已上传（私密），审核通过后可在主页转公开"。

**Steps**:
1. 红测试（可选，视可测性）：若有纯逻辑可抽（如可见性文案映射）抽到 utils 加 Vitest；否则以现有 68+ 套件回归为准。
2. 实现 UI；`npm run verify`（test + build）绿。
3. 手动 E2E（AGENTS.md §5 注意后台标签页节流）：上传私密视频 → 主页私密区可见 → 退出登录看不到 → 作者播放页转公开 → 公开列表出现。
4. 测试数据清理（AGENTS.md §6）。Commit: `ch29: 前端私密视频上传/主页管理/播放页开关`。

## Task 8: 文档 + 全量验收

**Files**:
- Create: `dev-notes/ch29-private-videos.md`
- Modify: `docs/architecture.md`（视频字段/可见性语义）、`docs/api.md`（新端点）、`docs/data-model.md`（visibility 列）、`docs/pitfalls.md`（如有新坑）

**Steps**:
1. 写文档（含完整公开谓词、转公开规则、通知文案差异）。
2. `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1` → `ALL CHECKS PASSED`，贴真实汇总行。
3. Commit: `ch29: 文档与验收`。