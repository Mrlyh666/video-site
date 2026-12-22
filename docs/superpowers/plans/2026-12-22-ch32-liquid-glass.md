# ch32 液态玻璃 实施计划

日期：2026-12-22 ｜ 设计稿：[2026-12-22-liquid-glass-design.md](../specs/2026-12-22-liquid-glass-design.md) ｜ 分支：`chapter-32-liquid-glass`（从 master 9c0abbb 起 worktree）

目标：四类浮层元素玻璃化（header / 播放器控制条 / 弹幕设置面板 / 全屏弹幕输入条），token + @supports 渐进增强，零业务逻辑改动。预计 2–3 小时。

---

## Task 1：玻璃 token + 契约测试（TDD）

**文件**
- `frontend/src/utils/__tests__/themeContract.test.js`（先改测试）
- `frontend/src/styles/theme.css`

**步骤**
1. 先在 themeContract.test.js 的 `DARK_REGION_VARS` 加 `--yt-glass-bg`、`--yt-glass-border`；`NON_COLOR_VARS` 加 `--yt-glass-blur`、`--yt-glass-saturate`。跑 `npx vitest run src/utils/__tests__/themeContract.test.js` → 应红（token 还不存在，`.vue` 未引用时其实不报错，此步是为后续引用预登记）。
2. theme.css `:root` 尾部（`--yt-font` 之后）加 4 个 token。
3. 再跑契约测试 → 绿。

**验收**：`npx vitest run src/utils/__tests__/themeContract.test.js` 全绿。

## Task 2：播放器三处玻璃

**文件**：`frontend/src/views/VideoPlayer.vue`（纯 style 段 + controls 的 visibility）

**步骤**
1. `.video-controls`：保留渐变背景；`@supports (backdrop-filter: blur(1px))` 内加 `-webkit-backdrop-filter/backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate))` + `mask-image/-webkit-mask-image: linear-gradient(transparent, black)` + `box-shadow: inset 0 0 0 1px var(--yt-glass-border)`。
2. `.video-controls` 隐藏态：`opacity: 0` 时同时 `visibility: hidden`，三处显示规则（hover / fullscreen / .controls-visible）恢复 `visibility: visible`；transition 加 `visibility 0.3s`。
3. `.danmaku-settings-panel`：背景 rgba(0,0,0,0.85) → `var(--yt-glass-bg)`（包 @supports，回退保持 0.85），加 backdrop-filter + 内描边。
4. `.danmaku-fullscreen-bar`：同上处理（回退保持 0.7）。

**验收**：`npm run verify` 全绿；播放器页控件展开/收起正常、面板可读。

## Task 3：header 玻璃 + 性能实测

**文件**：`frontend/src/components/AppHeader.vue`

**步骤**
1. `.yt-header`：`@supports` 内 background 换 `var(--yt-glass-bg)` + backdrop-filter + 内描边。
2. 浏览器实测：首页快速滚动 10s（DevTools Performance 或 rAF 计数器），对比玻璃前后的掉帧。
3. 若肉眼可见掉帧：header 回退实色（删该处 @supports 块），播放器三处保留，并在 dev-notes 记录决策。

**验收**：滚动无明显掉帧或已按红线回退；两主题下 header 文字对比度正常。

## Task 4：全量验收 + 文档 + 提交

**步骤**
1. 浏览器实测：浅色+深色主题、5 套 accent 抽查 2 个；播放器 1080p 播放开控件观察掉帧；弹幕设置面板/全屏输入条（全屏模式）；移动端视口 430px；`data-motion=reduce` 开关各看一遍。
2. `pwsh scripts/verify.ps1` 全绿。
3. 新建 `dev-notes/ch32-liquid-glass.md`（决策：为什么只做浮层、A 档、性能实测结果、iOS 限制）。
4. 提交：`feat: ch32 液态玻璃——四类浮层 backdrop-filter 玻璃化（token+渐进增强）`。

**验收**：verify 全绿；测试数据/截图产物清理；未实测项（iOS 真机）在笔记中标注。