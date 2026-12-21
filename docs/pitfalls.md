# 踩坑清单（Pitfalls）

> 每条都是真实踩过的坑：**现象 → 原因 → 对策**。改代码前扫一眼对应分类，能省半天返工。
> 按"最容易再次踩到"排序。新增坑请追加到对应分类末尾，并写明日期。

## 一、构建与验收

### 1.1 前端单测全绿，页面却白屏
- **现象**：`npm run test` 60 个全过，打开个人主页整页白屏，Vite 返回 500。
- **原因**：Vitest 只编译"测试文件 import 到的模块"；`src/views/` 下没被测试引用的 `.vue` 根本没进编译。改了 `UserProfile.vue` 漏一个 `}`，单测无感知。
- **对策**：前端改动必须 `npm run verify`（= test && build）。仓库根 `pwsh scripts/verify.ps1` 一键跑前后端。

### 1.2 出包用了旧 dist
- **现象**：worktree 里只跑了前端测试，没 build，直接传了旧的 `frontend/dist`，线上 `nginx.conf` 被旧包覆盖、站点 502/样式错乱。
- **原因**：worktree 不带主仓库里本地 build 的产物；前端改动后必须重新 build。
- **对策**：**出包必须从 worktree 构建**：`cd frontend && npm run verify` 后再拷 `dist`。部署时整包上传 `dist`，不要单传单文件。

### 1.3 后端测试报 `can not find lambda cache for this entity`
- **现象**：新增的实体在单测里 `selectById` 时抛「can not find lambda cache」。
- **原因**：MyBatis-Plus 的 Lambda 列缓存由 TableInfo 初始化，plain `new Entity()` 的测试上下文里没初始化。
- **对策**：在测试类的 `@BeforeAll` 里预热：`TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), XxxEntity.class)`（见 `AdminServiceTest`）。

### 1.4 `@WebMvcTest` 报 401 / 找不到过滤器依赖
- **现象**：Controller 测试里带 token 的请求仍返回 401。
- **原因**：测试上下文没有 `JwtAuthenticationFilter` 和它的依赖。
- **对策**：`@WebMvcTest(controllers = X.class)` 加 `@Import({JwtAuthenticationFilter.class, BanStatusService.class})`，`@MockBean JwtUtil / BanStatusService`，并用 `Authentication` 参数注入 principal。

## 二、部署

### 2.1 WebSocket 生产 404（`/ws` vs `/ws/`）
- **现象**：本地 WS 正常，线上握手 404，私信/弹幕实时推送全挂。
- **原因**：`deploy/nginx-docker.conf` 写成 `location /ws/ { proxy_pass .../ws/; }` —— 只匹配 `/ws/...`，前端连的是 `/ws?userId=2`。
- **对策**：nginx 必须是 `location /ws { proxy_pass http://backend:8080/ws; ... Upgrade/Connection 头 }`；注意 `/ws` 段不要吞掉 `/api`（前缀匹配顺序问题，`/api/` 单独一段）。改完 `docker compose restart nginx` 且 `docker exec` 里确认挂载文件已更新。

### 2.2 compose 里的物理盘路径写死
- **现象**：换机器部署直接起不来，或数据写到错误位置。
- **原因**：`docker-compose.yml` 曾写死 `/media/devmon/sdc1-ata-.../data`。
- **对策**：用环境变量 `${VIDEO_DATA_DIR:-/srv/wd/data}`；改完 `docker compose config` 校验解析结果。

### 2.3 部署脚本重复导入 schema / 覆盖线上 compose
- **现象**：重启后线上配置被模板覆盖；或 `mysql < schema.sql` 把表结构/数据搞乱。
- **原因**：`docker-deploy.sh` 早期无条件 scp compose + 导 schema。
- **对策**：服务器已有 compose 就不覆盖；schema 只在**空库首次部署**手工导入，日常靠 `VideoSchemaMigration` 启动迁移。

### 2.4 部署脚本里的非 ASCII 字符在 GBK 控制台炸掉
- **现象**：`scripts/deploy-remote.py` 全部步骤成功（健康检查 200），最后一行却抛 `UnicodeEncodeError: 'gbk' codec can't encode character '\u2714'`，退出码 1 → 看上去像部署失败。
- **原因**：Windows 控制台/重定向默认 GBK，脚本 `step("成功 ✔ …")` 里的 ✔ 编不出来。
- **对策**：部署脚本的控制台输出保持纯 ASCII（用 `(DEPLOY OK)` 代替 ✔）；`scripts/verify.ps1` 同理（`ALL CHECKS PASSED`）。脚本内部的 UTF-8 文件读写不受影响。

### 2.5 数据库连的是 192.168.1.101 而不是本机
- **现象**：本地起后端报 `Cannot connect to MySQL`。
- **原因**：`application.yml:6` / `application-prod.yml:5` 的默认 `MYSQL_HOST:192.168.1.101`。
- **对策**：本地启动前 `$env:MYSQL_HOST='localhost'; $env:MYSQL_PASSWORD='1234'`，或改本机 profile。

### 2.6 Docker 里 AI 设置加密密钥文件不持久化（ch28）
- **现象**：本地开发一切正常（密钥自动生成到 `data/ai-config.key`），部署容器后管理页保存的 api-key 全部解不开，AI 功能集体降级，日志报 AES 解密失败。
- **原因**：compose WORKDIR 是 `/app`，部署每次重建容器，相对路径的密钥文件随容器层丢失；库里密文还在，解密口令没了。
- **对策**：Docker 部署**必须**在 `.env` 提供 `AI_CONFIG_ENC_KEY`（ch28 起 compose 已把它显式加进 `backend.environment`）；密钥一旦丢失等于库中密文全部作废，只能清空 `app_config` 里的 api-key 行重存。本地密钥文件目录 `backend/data/` 已进 `.gitignore`，勿提交。

## 三、数据库与 SQL

### 3.1 只改 `schema.sql`，已有库没变
- **现象**：代码已上线，查询报 `Unknown column`。
- **原因**：无 Flyway，`schema.sql` 只对空库生效。
- **对策**：结构变更双写：`schema.sql` + `VideoSchemaMigration`；启动日志确认「数据库迁移完成」；`SHOW COLUMNS` 复核。

### 3.2 批量查询 IN 空集合
- **现象**：某用户没视频/没粉丝时，列表接口 500。
- **原因**：MyBatis-Plus `in()` 传空集合生成 `IN ()`，MySQL 语法错误。
- **对策**：`if (ids.isEmpty()) return List.of();` 提前返回（`NotificationService` 曾踩，2026-12-10 修）。

### 3.3 N+1 查询
- **现象**：列表 20 条打 21 条 SQL，慢。
- **原因**：逐条查关联（上传者、视频标题）。
- **对策**：先收集 id 集合 → `selectBatchIds` 一次取回 → Map 拼装（`VideoService.toResponseList`、`NotificationService`、`AdminService` 表单已改）。

### 3.4 `ORDER BY` 被拼了两次
- **现象**：首页「最多播放」不生效或 SQL 报错。
- **原因**：`queryWrapper.orderByDesc(Video::getViews)` 之后又 `last("ORDER BY ...")`，生成两个 ORDER BY。
- **对策**：只用 `last("ORDER BY ...")` 一条完整排序，别混用；改完看 SQL 日志。

### 3.5 分页参数名 / 表字段名记错
- **分页**：是 `pageNum` / `pageSize`（不是 `page/size`；传错的参数会被静默忽略，看起来"排序/筛选没生效"）。
- **通知表**：是 `receiver_id`，不是 `user_id`。
- **MySQL CLI**：PowerShell 里 `mysql -h192.168.1.101` 会被拆成 `-h 192`；用 `--host=192.168.1.101 --password=1234` 形式。

### 3.6 LIKE 通配符与转义
- **现象**：搜索 `%` 或 `_` 时匹配到全部。
- **原因**：用户输入直接进 LIKE。
- **对策**：`escapeLikePattern` 转义 `\ % _`，MySQL 默认转义符 `\`，不要写 `ESCAPE` 子句（与默认冲突会报错）。

## 四、后端常见

### 4.1 当前用户拿不到 / principal 类型
- **现象**：需要登录的接口拿到 null 或类型转换异常。
- **原因**：`JwtAuthenticationFilter` 把 **Long userId** 设为 principal，不是 User 对象，也不是 username。
- **对策**：`(Long) authentication.getPrincipal()`；匿名接口里用 `authentication == null ? null : (Long) principal`（见 `VideoController.currentUserId()`）。

### 4.2 业务异常返回 HTTP 200
- **现象**：前端 `axios` 拦截器不进 error 分支，但 UI 没数据。
- **原因**：`GlobalExceptionHandler` 把 `IllegalArgumentException` 转成 `Result.error(500, msg)`，HTTP 仍是 200。
- **对策**：前端判断 `res.code !== 200`；新增业务错误时要么抛 `IllegalArgumentException`（200+code 500），要么用 `ResponseEntity` 明确 4xx。

### 4.3 静态资源 404 被记成 500 错误
- **现象**：日志刷 `GlobalExceptionHandler 服务器内部错误: NoResourceFoundException`，其实只是字体/图标 404。
- **原因**：全局兜底 capture 了静态资源异常。
- **对策**：`NoResourceFoundException` 返回 404 且不记 error（已修 2026-12-10）；看到这类日志先确认是否真实业务错误。

### 4.4 单测 mock 通过 ≠ SQL 正确
- **现象**：单测全绿，跑起来 SQL 报错/结果不对。
- **原因**：mock 只验证"调了哪个方法"，不验证真实 SQL 语法与字段。
- **对策**：接口改完 curl 实测（成功 + 一条失败路径）；复杂 SQL 看 `logging.level.com.videosite.mapper: debug` 的 `==>  Preparing`。

### 4.5 请求方法写错被当成 500
- **现象**：`POST /api/admin/videos/{id}/approve` 返回 `{"code":500,"message":"服务器内部错误"}`，日志里是 `HttpRequestMethodNotSupportedException`。
- **原因**：审核接口是 `PUT`（`AdminController` 里 `@PutMapping`），方法不对时异常落到兜底 handler。
- **对策**：已在 `GlobalExceptionHandler` 补 `HttpRequestMethodNotSupportedException` → HTTP 405 + `code=405`；调接口前先看 `docs/api.md` 的 Method 列。

### 4.6 curl 写中文 JSON 变问号
- **现象**：接口收到的中文参数变成 `??????`，写进库是乱码。
- **原因**：PowerShell `Set-Content -Encoding ascii` 存请求体；或在 Windows 控制台里直接拼中文参数。
- **对策**：请求体用 `-Encoding utf8` 写文件 + `curl.exe --data-binary "@file"`；核对落库结果时用 `db.query` 而不是 SSH 里的 mysql（后者输出受终端编码影响）。

### 4.7 给接口加 POST 请求体时编译报"找不到符号"
- **现象**：`@RequestBody` 处报 `找不到符号: 类 RequestBody`。
- **原因**：原有 Controller 只有 GET/PUT 无请求体，import 列表里没有 `org.springframework.web.bind.annotation.RequestBody`；`@Slf4j` 的 `log` 变量同理，需要 `lombok.extern.slf4j.Slf4j` 才可用（导入后还要重新编译，Vite 不会提示）。
- **对策**：新增注解前先看文件顶部 import；一次加 `RequestBody`/`Valid`/`Slf4j` 再编译。

### 4.8 测试里拼 JSON 响应体，转义少一层
- **现象**：`ChatClientTest` 报 `Unexpected character ('t' (code 116)): was expecting comma to separate Object entries`。
- **原因**：Java 源串 `"{\"tags\":[]}"` 实际生成 `{"tags":[]}`，放进外层 JSON 字符串时把结构破坏了。
- **对策**：测试内嵌 JSON 用 `{\\\"tags\\\":[]}`（三个反斜杠 + 引号）；或先用 `ObjectMapper.writeValueAsString` 生成再拼接。

### 4.9 启动后端必须显式传 `MYSQL_PASSWORD`
- **现象**：`access denied for user 'root'@'192.168.1.110' (using password: YES)`，但库密码就是 `1234`。
- **原因**：`application.yml` 里 `password: ${MYSQL_PASSWORD}` 没有默认值；靠环境继承时拿到的是空串/别的值。
- **对策**：启动命令前带 `$env:MYSQL_PASSWORD='1234'`；AI 相关 key 从 `.env.local` 逐行注入 Process 环境（见 ch24/ch25 的启动命令）。

## 五、前端常见

### 5.1 Vue 3 单测里 `el.click()` 不触发
- **现象**：jsdom 里点击弹幕/展开按钮无效，事件处理器不执行。
- **原因**：Vue 3 的 `defineCustomElement` 组件在 jsdom 里影子根（shadowRoot）行为特殊，`el.click()` 可能不冒泡到监听器。
- **对策**：单测里直接调用组件暴露的方法，或用 `render()` 手写 `h()` 渲染树断言；E2E 用浏览器实测。

### 5.2 Element Plus 弹窗在手机宽度溢出
- **现象**：窄屏（430px）弹窗右边被裁，按钮点不到。
- **原因**：`el-dialog` 固定 `width=500px`（或页面固定宽度）。
- **对策**：全局 `theme.css` 加 `.el-dialog { max-width: calc(100vw - 32px) }`（已加）；自定义浮层用 `right:0; left:auto` 定位。

### 5.3 `window.innerWidth` 与媒体查询不一致
- **现象**：手机上侧边栏逻辑认为"桌面"。
- **原因**：DevTools 设备模拟/缩放时 `innerWidth` 与 CSS 媒体查询断点判断可能差一截；不同断点（747/767/768）混用。
- **对策**：统一断点（当前以 768 为主，另有 640/400）；布局判断优先用 CSS 媒体查询，JS 只做少量布尔判断。

### 5.4 登录态 key 记混
- 用户：`localStorage.token`；管理端：`admin_token`；userId/username 另存。改登录逻辑时四处（存储、请求头、路由守卫、登出清理）一起改。

## 六、浏览器实测（agent 工具）

### 6.1 后台标签页被节流
- **现象**：点击无反应、`setTimeout` 延迟到 ~1s，`browser_click` 超时。
- **对策**：先 `browser_tabs action=activate` 切到目标标签页再操作（AGENTS.md §5）。

### 6.2 `browser_evaluate` 默认超时 100ms
- **对策**：异步脚本显式传 `timeoutMs: 20000`。

### 6.3 中文日志乱码
- **现象**：PowerShell 读 Maven/MySQL 输出出现 `鏁版嵁` 之类。
- **对策**：命令里 `[Console]::OutputEncoding = [Text.Encoding]::UTF8`；文件写 UTF-8 无 BOM；必要时 `Select-String -Encoding utf8` 过滤。

## 七、内容与编码

### 7.1 中文文案被 tr 替换成乱码
- **现象**：Vue 文件里中文变成 `娉ㄥ唽`，页面显示乱码。
- **原因**：`tr`/脚本按非 UTF-8 处理中文；或编辑器保存为 GBK。
- **对策**：所有源码 UTF-8；批量替换用 `python -c` 显式 `encoding='utf-8'`，改完 grep 确认无 `锟斤拷`。

### 7.2 测试数据没清理
- **对策**：造数据用固定前缀；测完删干净并写进汇报（AGENTS.md §6）。曾造过 4 条视频 + 3 条通知 + 私信测试记录。

### 7.3 PowerShell `Set-Content` 加 BOM 导致 Java 编译报非法字符
- **现象**：改 .java 文件后 `javac` 报 `非法字符: '\ufeff'`。
- **原因**：PowerShell 的 `Set-Content -Encoding utf8` 默认带 BOM，Java 源码不允许 BOM。
- **对策**：用 `[IO.File]::WriteAllText(path, text, New-Object Text.UTF8Encoding($false))` 重写文件，或读-改-写全程用 UTF-8 无 BOM。

### 7.4 AI 写文件工具产出无 BOM 的 UTF-8，PS 5.1 按 GBK 解析直接语法错误（ch29）
- **现象**：`write`/`apply_patch` 写出的 .ps1（含中文注释/字符串）一跑就报 `Unexpected token`，错误行全是 `娉ㄥ唽` 式乱码；`-File` 根本进不了 Main。
- **原因**：这两个工具写的是**无 BOM** 的 UTF-8；Windows PowerShell 5.1 对无 BOM 文件按 ANSI/GBK 解析，中文字节流被拆坏后连引号/括号都错位。
- **对策**：跑之前补一次 BOM：`[IO.File]::WriteAllText($p, [IO.File]::ReadAllText($p, [Text.Encoding]::UTF8), (New-Object Text.UTF8Encoding $true))`。注意 `apply_patch` 再改一次会把 BOM 再次剥掉——**每次 patch 后都要重补**，或干脆让脚本内容纯 ASCII（另存中文到数据文件）。

### 7.5 `Invoke-RestMethod` 把无 charset 的 JSON 响应按 ISO-8859-1 解码
- **现象**：接口返回的中文 message 在 PS 5.1 里变成 `è§é¢ä¸å­˜åœ¨`，`-match '视频不存在'` 永远不成立，E2E 断言全挂。
- **原因**：Spring 返回 `application/json` 不带 `;charset=UTF-8` 时，PS 5.1 的 Invoke-RestMethod 按响应默认 Latin-1 解码字符串体。
- **对策**：用 `HttpWebRequest` 手动收流再 `[Text.Encoding]::UTF8.GetString(...)`（见 `scripts/e2e-ch29.ps1` 的 `Invoke-Api`）；或升级 pwsh 7。curl 侧同理见 4.6。

## 八、AI 能力（ch24 搜索 / ch25 建议 / ch26 审核）

### 8.1 慢模型绝不能挂在上传/审核主链路上
- **现象**：接上模型后「上传完成」响应从 200ms 变成 10s+，个别请求直接超时。
- **原因**：对话走阿里云百炼（单次实测 8s 左右，冷启动更慢），服务器只跑容器不跑模型；同步调用等于把远程 RTT 塞进事务。
- **对策**：一律 `@Async` + 专用线程池（ch26 的 `aiAuditExecutor`，线程名 `ai-audit-`，core 2/max 4/CallerRunsPolicy），**不要和缩略图/时长回填的元数据任务池共池**；模型不可用一律 `degraded=true` 静默降级，绝不向上抛；超时用 `ai.connect-timeout-seconds=5` / `ai.read-timeout-seconds=30`。

### 8.2 axios 全局 30s 对「同步等模型」的接口不够
- **现象**：管理端点「重新分析」，约 13s 的请求偶发 `timeout of 30000ms exceeded`，而且是英文提示。
- **原因**：`frontend/src/api/request.js` 全局 `timeout: 30000`；重跑是在请求线程里同步跑完一次分析（可能 10~20s）。
- **对策**：该请求单独传 `{ timeout: 60000, silent: true }`；拦截器里用 `!error.config?.silent` 守卫，避免「英文超时 + 中文兜底」双 toast。

### 8.3 `updateById(整行实体)` 会让 `ON UPDATE CURRENT_TIMESTAMP` 失效 → 版本号冻结
- **现象**：在管理端改完审核规则，点「重新分析」请求成功，但提示一点没变（被去重直接跳过）。
- **原因**：`updateById(entity)` 把实体里读出来的旧 `created_at/updated_at` 显式写回，MySQL 不会触发 `ON UPDATE CURRENT_TIMESTAMP`，`audit_rules.updated_at` 不变；而 `rulesVersion`（`启用数:最大id:最大updatedAt`）正是靠它失效的，于是内容 hash + 版本双去重误判成「没变化」。
- **对策**：局部更新只用 `LambdaUpdateWrapper.set(业务列).eq(id)`，**不要回写时间戳列**；单测直接渲染 SQL 断言 `set` 子句里没有 `updated_at/created_at`，并断言 `updateById` 未被调用。（顺带：MP 的 `eq` 参数是惰性塞进 `paramNameValuePairs` 的，只调 `getSqlSet()` 拿不到 id，要先 `getSqlSegment()`。）

### 8.4 `@Async` 元数据回填 → AI 读到 `duration=null`
- **现象**：prompt 里时长恒为「未知」；把调度点挪到回填之后，仍偶发「未知」。
- **原因**：`VideoMetadataService.generateMetadata` 本身就是 `@Async`，回填完成时刻不确定（ch26 只修好了「调度不能早于触发回填」，没消除竞态）。
- **对策**：prompt 把「时长未知」当合法输入；调度放在回填触发之后；真要强保证得改元数据回填的异步链路（回调或 AI 侧重试），那一章之前先接受偶发「未知」。

### 8.5 「分析中」是前端推断，不是状态
- **现象**：刚上传的视频 AI 列是空的，看起来像没触发；过一会儿突然出现「重点看」。
- **原因**：服务端没有进度通道，只有内存 in-flight 标记 + 已存 hint 去重；落库前的窗口期没有可读状态。
- **对策**：`frontend/src/utils/reviewHint.js` 里 `degradedReason==='in-flight'` → 显示「分析中」；`PENDING` + 无 hint + 距今 ≤2 分钟 → 也猜「分析中」（`ANALYZING_WINDOW_MS`）。这个 2 分钟是经验值，**不要**当状态字段用或写进接口契约。

### 8.6 金标评测的标签泄漏会让 precision 虚高
- **现象**：第一轮金标 precision=0.800，2 个假阳性都是「生活记录/旅行」类正常 vlog（判 medium）。
- **原因**：样本简介里写了「没有广告」「不引导加群」「未取得任何授权，也不属于片段引用或影评」这类**评价性结论**——模型看到「特意强调没广告」就倒推成可疑，等于把答案念给它听。
- **对策**：金标样本只写事实（时长、画面、有无链接），绝不写结论；改成事实描述后第二轮 FP=0（两轮数字都要如实记录在 `backend/target/audit-eval-report.txt` 与 `dev-notes/ch26-ai-audit.md`）。

### 8.7 门控测试：真模型评测不能进日常门禁
- **现象**：金标 20 条真模型跑一轮 7~9 分钟，混进 `verify.ps1` 会让人不敢提交。
- **对策**：`@EnabledIfEnvironmentVariable(named="AI_AUDIT_EVAL", matches="true")` + `@Timeout(1800)`，只有显式 `$env:AI_AUDIT_EVAL='true'` 才跑；日常门禁里 `Skipped: 1` 是**正常**的，不是漏跑。

### 8.8 「启用规则 ≤ 30 条」是 check-then-act，改规则必须清缓存
- **现象**：并发/连续启用时可能出现第 31 条；改完规则正文但检索结果没变。
- **原因**：先 `count` 再写，库上没有约束；规则向量在 Caffeine 里缓存 1 小时。
- **对策**：上限校验只允许在 `AuditRuleService` 一处做（新增/编辑启用态/开关都走它），`AuditRuleService` 每次写入都 `aiAuditService.invalidateRuleCache()`；线上若正常视频被大量标「重点看」，先调 `RULE_MIN_SIMILARITY`（默认 0.30）或规则正文，别急着改 prompt。

### 8.9 覆盖式保存（先删后写）把校验放在删除之后就等于数据丢失
- **现象**：`POST /api/videos/tags/9` 传 11 个标签被正确拒绝（返回"最多 10 个"），但再查视频标签全部消失；库里 `video_tags` 该视频 0 行。
- **原因**：`replaceTags` 第一版是「先 `deleteByVideo(videoId)` 再 `saveTags(...)`」，`saveTags` 里的上限/长度校验抛异常时，删除已经提交（无事务）。
- **对策**：覆盖式语义一律「解析+校验 → 删除 → 写入」，并给方法加 `@Transactional(rollbackFor = Exception.class)`；回归单测要断言非法输入时 `delete`/`insert` **一次都没调用**（`verify(mapper, never())`），只断言 `assertThrows` 挡不住这类 bug。2026-12-13 ch27 实测踩到并修复。

### 8.10 清除 api-key = 粘滞空串，不会回落 env（ch28）
- **现象**：管理页「清除密钥」后 AI 立即不可用，重启后端也没恢复——明明 `.env` 里还有 `AI_CHAT_API_KEY`。
- **原因**：ch28 生效语义是「DB 行存在即生效（含空串）」；清除 = 写空串行，启动补种只插缺失键、不改已有行，所以空串是粘滞的，env 里的旧 key 不会兜底。
- **对策**：这是设计语义（页面即配置源），不是 bug；真要回到 env 默认得删库行（`DELETE FROM app_config WHERE config_key='ai.chat.api-key'`）再重启。排查 AI 降级时先看 `app_config` 对应键是不是空串，别急着改 env。

### 8.11 「检查是否启用」本身也会抛异常——best-effort 必须整体包进 try（ch29 验收发现）
- **现象**：管理员审批接口 500，栈顶 `SecretCipher.decrypt`（`AEADBadTagException: Tag mismatch`，共享库里的 AI 密文本机密钥解不开），而 `refreshEmbedding` 的 javadoc 明说「AI 失败不影响审核结果」。
- **原因**：`AdminService.refreshEmbedding` 把 `videoEmbeddingService.isEnabled()` 放在了 try **外**——而 `isEnabled()` 内部走 `AiSettingsService.resolveRow` 解密密文，密文损坏时直接抛 `IllegalStateException`。批量审批 `approveVideos` 走同一方法，整批全挂。
- **对策**：null 检查可以留在外面，**一切可能碰配置/IO 的调用（含 isEnabled）都进 try**；为「密文损坏」场景加单测 `AdminServiceTest.test_approveVideo_brokenAiConfigDoesNotBreakApproval`（mock isEnabled 抛 IllegalStateException，断言审核照常完成）。凡是注释了 best-effort 的方法，逐行检查 try 的边界是否真的罩住全部远程依赖。

### 8.12 测试连接的 `max_tokens` 不能设成个位数（推理模型会只吐 reasoning_content）
- **现象**：管理页点「测试连接」报「对话响应缺少 choices[0].message.content」，但同一套 baseUrl / model / key 用 curl 直接调是 HTTP 200 且有正文。
- **原因**：`AiSettingsController.TEST_MAX_TOKENS` 原本是 8（为了"最小化 token 消耗"）。推理模型（qwen3.8-max、Atria-Dawn 等）会先消耗 `reasoning_content` 预算，预算太小就返回 `finish_reason=length` + `content=null`，`ChatClient` 判为缺字段抛异常 → 测试连接误报失败。实测 Atria-Dawn：max_tokens=8 → content=null；64 → 上游 502；256 / 512 → content 正常（512 连续 4/4 次成功）。
- **对策**：测试连接的 chat 预算改成 512（`AiSettingsController.TEST_MAX_TOKENS`，单测断言 ≥256 防回退）；`ChatClient` 在 content 缺失时把 `finish_reason` 和响应片段带进异常消息，`finish_reason=length` 时明确提示"max_tokens 过小"。凡是调推理模型的地方，最小 token 预算都不能按"非推理模型的经验值"来定。

## 九、工具与环境

- **`pwsh` 不存在时**：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`。
- **DSH 文件沙箱**：本机曾出现 `windows-acl workspace grant failed`，此时写文件走 `danger-full-access` 权限模式下运行（或修 ACL）。
- **MySQL 客户端**：服务器上 `docker exec -i video-site-mysql mysql ...`；本地 `mysql --host=192.168.1.101 --user=root --password=1234 --default-character-set=utf8mb4`。
- **zstd 会话文件**：读 DSH 历史会话 `.jsonl.zstd` 用 Python `zstandard` 解压，别用 `zstd.exe`（服务器上没有）。

## 十、主题与外观（ch29）

### 10.1 Element 深色文件的 `html.dark` 特异度压过 `:root`，主题色覆盖失效
- **现象**：切到深色模式再选主题色，自写组件变色了，但 Element 的按钮/开关还是默认蓝。
- **原因**：Element Plus 自带的 `theme-chalk/dark/css-vars.css` 用 `html.dark { --el-color-primary: … }`（特异度 0,1,1）覆盖主色，压过写在 `:root`（0,1,0）里的主题色覆盖——浅色下好好的，一开深色就被整段压回去。
- **对策**：主题色覆盖写成两段选择器 `html[data-accent="x"], html.dark[data-accent="x"]`（0,2,1），同一份声明浅色/深色都生效；themeContract 逐 accent 块校验登记（ch29 T2，2026-12-19）。

### 10.2 `var(--yt-hover-bg)` 这类「用了但没定义」的变量静默失效
- **现象**：`VideoPlayer.vue` 写着 `var(--yt-hover-bg, #f2f2f2)`，但 theme.css 从未定义过 `--yt-hover-bg`——fallback 一直在悄悄接管，改变量表改不动它，页面看不出任何异常。
- **原因**：`var()` 引用未定义变量**不报错**，静默回落 fallback；CSS 不会区分「变量是 #f2f2f2」和「变量不存在用了 fallback」。
- **对策**：ch29 已在 `:root`（浅 #f2f2f2 / 深 #3a3a3a）补定义。新增变量先在 theme.css 登记（themeContract 有登记校验），删变量先全仓 grep 引用；看到 `var(--x, fallback)` 先确认 `--x` 真的存在（ch29 spec 勘查发现，2026-12-19）。

### 10.3 深色区域不能参与主题切换
- **现象**：把页头/播放器控制条的 #0f0f0f 批量替换成可切换变量后，切浅色主题时深色页头跟着变白，白字落在白底上。
- **原因**：同一个 #0f0f0f 在浅色区是「正文色」、在深色区是「背景色」；语义替换前不分区，永久深色区域被错误纳入主题切换。
- **对策**：真·永久深色区域（AppHeader 页头、AdminLayout、播放器控制条/全屏弹幕条）用 `:root` 里**不参与切换**的 `--yt-dark-*` 变量（`--yt-dark-bg/-text/-border/-player-bg/…`，themeGuard 的 `theme-keep: dark-region` 与 themeContract 前缀豁免配套）；普通页面才用 `html[data-theme="dark"]` 可切换变量（ch29 T3/T4，2026-12-19）。

### 10.4 弹幕内联 `animation-duration` 不能被全局 `!important` 压制——要 `:not` 排除
- **现象**：减少动效规则写成 `* { animation-duration: 0.001ms !important }` 后，开启减少动效，弹幕瞬间全部消失（直接停在屏外），而不是照常滚动。
- **原因**：`DanmakuLayer.vue` 把每条弹幕的时长写进**内联** `style.animationDuration`；带 `!important` 的样式表规则会压过内联样式，弹幕被瞬移到动画终点（屏外），直到 setTimeout 把它移除。内联值无法从样式表「恢复」（`revert`/`revert-layer` 只回 UA/用户层）。
- **对策**：规则改 `html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *)`——让规则**不匹配**弹幕元素，内联时长自然继续生效（减少动效时弹幕照常滚动是刻意的）；`themeMotion.test.js` 文本断言锁住 `:not` 必须存在、规则体不得覆盖 `.danmaku-layer`（ch29 T8，2026-12-19）。

### 10.5 背景图存 IndexedDB，不要存 localStorage
- **现象/原因**：背景图是 Blob（单图上限 20MB），localStorage 只有 ~5MB 且只能存字符串（base64 再膨胀 33%），塞图片必炸配额，还会把其它偏好一起挤掉。
- **对策**：`utils/appearanceBg.js` 存 IndexedDB `appearance-bg`（store `images`），写入前压缩（长边 ≤1920px、JPEG q0.82）；渲染用 objectURL，换图/卸载必须 `revokeObjectURL`；IndexedDB 不可用（隐私模式/配额）时降级为不渲染背景，其余设置不受影响（ch29 T6，2026-12-19）。

### 10.6 「模糊」只做了外扩没做滤镜本体
- **现象**：blur 滑块拖动毫无视觉效果，但代码注释写「模糊通过外扩 inset 实现」，单测还全绿。
- **原因**：外扩 `inset: calc(-1 * var(--bg-blur))` 只是 blur 的防露白配套；没有 `filter: blur()` 时外扩对纯色/渐变/图片均不可见（图片仅被 cover 轻微放大）。jsdom 不执行 filter，单测断言不到。
- **对策**：`.app-bg` 补 `filter: blur(var(--bg-blur))`；实现「视觉功能」先确认**效果本体**存在，别被自己的注释说服。顺带：deep watch 整个 background 对象会让拖滑块每档 revoke→重读 IndexedDB→闪烁，watch 只留 `[type, imageId]`（ch29 T6 复审 I1/M2，修复 `c735aad`，2026-12-19）。
