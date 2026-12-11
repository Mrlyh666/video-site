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

### 2.4 数据库连的是 192.168.1.101 而不是本机
- **现象**：本地起后端报 `Cannot connect to MySQL`。
- **原因**：`application.yml:6` / `application-prod.yml:5` 的默认 `MYSQL_HOST:192.168.1.101`。
- **对策**：本地启动前 `$env:MYSQL_HOST='localhost'; $env:MYSQL_PASSWORD='1234'`，或改本机 profile。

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

## 八、工具与环境

- **`pwsh` 不存在时**：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`。
- **DSH 文件沙箱**：本机曾出现 `windows-acl workspace grant failed`，此时写文件走 `danger-full-access` 权限模式下运行（或修 ACL）。
- **MySQL 客户端**：服务器上 `docker exec -i video-site-mysql mysql ...`；本地 `mysql --host=192.168.1.101 --user=root --password=1234 --default-character-set=utf8mb4`。
- **zstd 会话文件**：读 DSH 历史会话 `.jsonl.zstd` 用 Python `zstandard` 解压，别用 `zstd.exe`（服务器上没有）。