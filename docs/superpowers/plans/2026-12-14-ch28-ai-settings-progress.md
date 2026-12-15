# SDD ledger — plan: docs/superpowers/plans/2026-12-14-ch28-ai-settings.md
Worktree: worktrees/chapter-28-ai-settings (branch chapter-28-ai-settings, base 30de2a7)
Spec: docs/superpowers/specs/2026-12-14-ai-settings-design.md

## Preflight
- plan exists, spec exists, tree clean at 30de2a7
- conflict scan: TODO

## Decisions / Rulings
(none yet)

- Ruling: subagent model selection disabled by harness (only parent route allowed) — all implementers/reviewers inherit the session model — costs: none, no cheaper tier available anyway.
- Task 1 dispatched to ch28-impl-1, BASE=30de2a7
- Task 1: complete (commits 30de2a7..509da08, review clean — 5 Minor parked: ①key-file POSIX perms → carry into Task 6 deploy; ②PBEKeySpec clearPassword; ③encKey/PBKDF2 branch untested; ④test name prefix cosmetic; ⑤WARN noise in tests)
- Ruling: SecretCipher (Task 1, pure Java) may receive @Component + @Value constructor annotations in Task 2 for bean wiring — its unit test keeps using the plain constructor
- Task 2 dispatched to ch28-impl-2, BASE=509da08
- Ruling: plan/spec say "16 个键" but enumerate 18 (chat 5 + embed 5 + rerank 4 + global 4) — implementer implements the enumerated 18; count label was arithmetic slip in plan/spec
- Task 2: complete (commits 509da08..8b36d65, review Approved — 0C/0I; fix round 1 pre-review: mask ruling 前3位)
- Task 2 minors (deferred to final review): ①updateGroup 部分写库失败后 bundle 滞留旧配置（invalidateAll/version++ 挪 finally）②空 env api-key 被补种成粘滞 "" 行 — Ruling: 保持 spec「DB 行存在即生效 + 全键补种」语义，Task 6 文档写明「env api-key 仅首次启动前有效，之后页面管理」③updatedBy 恒 "admin"（单管理员，接受）④global 组校验失败未断言不写库、trim 未测⑤Skipped:1 为既有金标门控非本 diff（已核对 Task 1 基线同为 1）⑥613 行有据非死重
- Ruling: ⚠️ AiConfig @Bean 客户端仍活 = Task 3 计划范围（删除四 @Bean + 改接三调用方）；⚠️ MySQL 真实行为由 Task 6 curl 实测覆盖
- Task 3 dispatched to ch28-impl-3, BASE=8b36d65
- Task 3: complete (commit 93a2394, review Approved — 0C/0I; 327/0/0/1 = baseline 326 + 1 new test tagsChange_appliesImmediately). Minors parked for final review: ①AiSuggestService.suggest() 缓存读走 cache().getIfPresent 写走裸 cache.put — 并发重建间隙丢一条缓存（无正确性影响；修法 cache().put）②缓存键不含白名单指纹 — 改白名单后同标题缓存至 TTL 才失效（设计接受的惰性重建语义）③AiSuggestServiceTest stray stub settings.chatClient() 未消费（无 MockitoExtension 不报错，纯打磨）
- Task 4 dispatched to ch28-impl-4, BASE=93a2394
- Task 4: complete (commit f8ef605, review Approved — 0C/0I; focused 8/8, full 335/0/0/1 = 327+8). Minors parked for final review: ①测试端点临时客户端装配镜像 buildClients()（Controller 持第二份装配知识；计划本就允许改成 service 最小方法）②spec 规定的调用形状（maxTokens=8/prompt/rerank 参数）无测试断言 ③leak 测试 body.contains(FULL_KEY) 恒真（有效断言是 apiKeyMasked 值+apiKey 字段不存在）④abbreviate(null)→"" 建议 fallback e.toString()。备忘给 Task 5：test 成功 message=「连接成功」+latencyMs 直接展示；给 Task 6：curl/浏览器实测归 Task 6。
- Task 5 dispatched to ch28-impl-5, BASE=f8ef605
- Task 5: complete (commit 175bf5b, review Approved — 0C/0I; 68 tests + build ✓, 新页面被编译). DTO 适配：available 为各能力内部字段（data.chat.available），非顶层 map——任务消息笔误，按 DTO 实现正确。Minors parked: ①saveGroup 输入字面 "-" 会被后端当清除哨兵静默清 key（建议 validateCapability 拒绝 "-"）②徽标初始加载期间渲染「不可用」（被 v-loading 遮盖，纯外观）。worktree 前端补跑了 npm ci（lockfile）。
- Task 6 dispatched to ch28-impl-6, BASE=175bf5b（范围：Step 1/2/3/6 + 浏览器实测；Step 5 服务器上线明确排除——需用户确认，由 lead 处理）
- Task 6: complete (commit 541fc4b, 10 files +162/−24; verify.ps1 ALL CHECKS PASSED; curl 成功+3失败路径+key 泄漏断言 PASS; 浏览器 12/12 DOM 断言（playwright-core+headless Chrome，截图未目视）; app_config 清零). 审查 Needs fixes——1 Important（plan-mandated）：dev-note §6 遗留漏记「Step 5 服务器上线未执行」→ fix round 1。Minors parked: ①AGENTS.md:75「14 个 Controller」→实为 17（陈旧，可顺手修）②repo compose 无 env_file 与服务器 compose 分叉（ch28 前已存在，后续任务同步）。
- Ruling: Task 6 验收连 192.168.1.101:3306 dev 库=项目文档化 dev 流程，允许（禁令针对 deploy/SSH/容器动作）；app_config 已清零，下次启动重新补种属预期。
- Task 6 fix round 1 dispatched to ch28-impl-6
- Task 6 fix round 1: complete (commit 2b5d400, 2 files +2/−1) — lead 直接核实（完整 diff 可见且与要求逐字一致：dev-note §6 补记 Step 5 未上线一行 + AGENTS.md 14→17），不再派 re-reviewer。Task 6 最终 Approved。
- ALL 6 TASKS COMPLETE. Branch head: 2b5d400 (base 30de2a7, 8 commits — review package header 写 11 是笔误). Next: final review (whole branch) → finishing-a-development-branch.
- FINAL REVIEW (ch28-final-review): **Ready to merge** — 0C/0I. Must-do 全交付、接缝零漂移、架构合规、文档诚实（含 Task 6 dev-MySQL 偏差裁定：无有害残留）。建议合并前顺手修 3 Minor：①SecretCipherTest 补 env-key PBKDF2 分支测试（生产 Docker 路径从未执行过）②AiSettingsController abbreviate(null)→"" 回退 ③AiSettings.vue validateCapability 拒绝字面 "-"。其余 parked minors 全部裁定可延期（详见终审报告 triage）。另 2 纯文档 Minor：dev-note meta.requiresAdmin 措辞、review package commit 计数（lead 笔误）。
- Polish round dispatched to ch28-impl-6（上述 3 个代码 Minor + dev-note 措辞）
- Polish round: complete (commit c775262, 4 files +32/−2; backend 337/0/0/1 = 335+2 env-branch cases, frontend 68 + build ✓). 终审 3 个代码 Minor + dev-note 措辞全部落地。
- MERGED: master a655c8d（--no-ff merge of chapter-28-ai-settings，40 files +2555/−142）；merge 后 master 上 verify.ps1 ALL CHECKS PASSED EXIT=0（前端 68 + build，AiSettings-DiDM7mv0.js 11.54kB chunk）；已推送 atomgit d3564c9..a655c8d。
- Open: Step 5 服务器上线（/opt/video-site/.env 追加 AI_CONFIG_ENC_KEY + 同步 deploy/docker-compose.yml + 重建 video-site-backend 容器 + health/管理页确认）——等用户确认后执行；worktrees/chapter-28-ai-settings 合并后可删（分支已并入 master）。
