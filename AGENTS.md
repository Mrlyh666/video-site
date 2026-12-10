# 交付前自检（所有 AI agent / 开发者都必须遵守）

本文件记录的是"踩过的坑"，每条都对应一次真实事故。改代码前后各看一眼，能省掉大半返工。

## 0. 最短路径：一条命令做完前后端验收

```powershell
# 仓库根目录
pwsh scripts/verify.ps1
# 如果机器上只有 Windows PowerShell（找不到 pwsh）：
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1
```

等价于「后端 `mvn test` + 前端 `npm run test && npm run build`」，任一步失败即退出码非 0。
不想跑全量时，至少遵守下面各条里对应改动范围的那一条。

## 1. 前端改完必须 `npm run verify`

`npm run verify` = `npm run test && npm run build`（前端目录下执行）。

**只跑 `npm run test` 不够**：Vitest 只加载测试文件 import 到的模块，`src/views/` 下没被测试引用的页面根本不会被编译。2026-12-10 的真实事故：给 `views/UserProfile.vue` 加"改头像后同步全局 store"时漏了一个 `}`，单测 60 个全绿，但个人主页整页白屏（Vite 对该文件返回 500）。

- 前端改动（尤其 `.vue` 的 template/script）→ `npm run verify`
- 只看测试数字、不看 build 结果，等于没验证

## 2. 后端改完必须跑全量测试

```powershell
cd backend
$env:MYSQL_PASSWORD='1234'   # 单测用 mock 不连库，但编译期需要该环境变量存在
mvn -gs settings.xml test
```

报告结果时贴 Maven 输出的真实汇总行（如 `Tests run: 193, Failures: 0, Errors: 0`），不要凭印象说"全部通过"。

## 3. 数据库结构变更：`schema.sql` 和 `VideoSchemaMigration` 必须同步改

项目没有 Flyway，幂等迁移靠 `backend/src/main/java/com/videosite/config/VideoSchemaMigration.java` 在启动时执行（加列、回填、加索引都写在这里）。只改 `schema.sql` 的话，已存在的库不会变——2026-12-10 就出现过"代码已上线、库里还没列"的情况。

改完在本地库确认：`SHOW COLUMNS FROM video_site.videos LIKE 'review%';`

## 4. 接口改完要 curl 实测，至少覆盖一条失败路径

成功路径 + 一个失败路径（越权、参数非法、资源不存在）都要点一遍。单测覆盖的是 mock 逻辑，不覆盖序列化/路由/权限。

```powershell
curl.exe -s "http://localhost:8080/api/videos?pageNum=1&pageSize=3"
```

## 5. 浏览器实测的已知陷阱

- **后台标签页会被节流**：非激活标签页的 `setTimeout` 延迟到 ~1s，`browser_click` 要等合成表面（每个事件 ~5s）。操作前先 activate 那个标签页。
- **`browser_evaluate` 默认超时 100ms**，跑异步脚本必须显式传 `timeoutMs`（如 20000）。
- **别用 `page.evaluate` 的返回值判断"没渲染"**：先确认选择器对（今天 `.video-card` 选不中，实际卡片类名不同，但 `.status-tag` 选得中）。
- 读长日志用 `Select-String` 过滤，别整段贴出来——中文日志在不同编码下会乱码，必要时加 `-Encoding utf8`。

## 6. 实测造的测试数据必须清理

接口/页面实测经常要造数据（pending 视频、通知、私信）。测完立刻删干净，并在汇报里写明清理结果。2026-12-10 造过 4 条视频 + 3 条通知，已清理。

## 7. 汇报格式

- 先说结论，再给证据（数字、日志行、文件:行号）
- 自己引入的 bug 要明说"这是我写坏的"，不要混在"顺手修的问题"里
- 未验证的部分明确写"未实测"，不要写成已验证