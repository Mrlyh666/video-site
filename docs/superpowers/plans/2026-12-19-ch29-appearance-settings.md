# ch29 外观与偏好设置中心 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 给前端加一个长期可用的偏好中心：浅/深/跟随系统主题、主题色、页面背景（纯色/渐变/本机图片）、减少动效、侧边栏默认形态与卡片密度，全部即时生效并刷新保持。

**Architecture:** 纯前端、零后端改动（方案 A）。设置存 localStorage 单键 `appearance-settings`，背景图存 IndexedDB；`useAppearance` 是模块级单例，读写与 `<html>` 属性应用都收在这一个文件里，将来接后端只改它。颜色改造分两步：先把 `theme.css` 扩成"浅色 + 深色 + 5 套主题色 + 状态色 + 深色区域专用变量"的完整变量集，再把 19 个 `.vue` 里约 370 处十六进制按语义替换成变量——浅色下变量值必须等于被替换的字面量，所以浅色外观不变。两道自动化闸门守着这次改造：`themeContract`（用到的变量必须已定义且深色有值）与 `themeGuard`（`.vue` 里不许再出现十六进制，除非带 `theme-keep` 标注）。

**Tech Stack:** Vue 3.5 + Vite 5 + Element Plus 2.14.7（自带 `theme-chalk/dark/css-vars.css`，选择器 `html.dark`）+ Vitest 2 / jsdom 24 / @vue/test-utils 2。不新增任何 npm 依赖。

**Spec:** `docs/superpowers/specs/2026-12-19-appearance-settings-design.md`

## Global Constraints

- **零后端改动**：不建表、不加接口、不动 `schema.sql` 与 `VideoSchemaMigration`。
- **不新增 npm 依赖**：`package.json` 的 dependencies / devDependencies 一行不改。
- **不改 `useDanmakuSettings.js` 与 `useVideoVolume.js`**：播放偏好仍以 `danmaku-settings` / `video-volume` 两个 key 为唯一来源，设置页直接调它们暴露的方法，**不得**在 `appearance-settings` 里存副本。
- **浅色外观必须零变化**：每个新变量的浅色值必须等于它替换掉的字面量（例如 `--yt-text-secondary: #606060`）。深色值按 YouTube Dark 取。
- **存储键名固定**：`appearance-settings`（localStorage）、`appearance-bg`（IndexedDB 库名）/ `images`（objectStore）。
- **`/settings` 路由必须 `meta: { requiresAuth: false }`**：外观改坏时未登录也能自救。站点其余页面仍需登录。
- **背景层不在 `/admin/*` 渲染**；`/admin/*` 内容区仍需适配深色。
- **深色区域不参与主题切换**：`AppHeader` 页头、`AdminLayout` 侧栏与页头、播放器黑底区一律用 `--yt-dark-*` / `--yt-player-bg`（只在 `:root` 定义，深色块里不覆盖）。
- **减少动效必须豁免弹幕**（spec §4.7）：不得用会压过内联 `animation-duration` 的全局规则。
- **不做字号缩放、不做播放自动下一集**（spec §7）；模型里不出现 `fontScale` 字段。
- 验收门禁：仓库根目录 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`（本机无 `pwsh`）必须 EXIT=0；报告贴真实汇总行。
- 实测造的设置数据与背景图必须清理并写进汇报（AGENTS.md §6）。

## Review Focus

1. **存储损坏或不可用**（localStorage 里是坏 JSON、被写坏字段、隐私模式下 `setItem` 抛异常）：不得白屏、不得抛未捕获异常，必须回退默认值并照常应用主题。
2. **系统主题 / 系统动效偏好在运行中变化**（用户切系统深色、打开系统"减少动态效果"）：`theme: 'system'` 与 `reduceMotion: 'system'` 必须实时跟随；显式选 `light`/`dark`/`on`/`off` 时不得跟随。
3. **弹幕在"减少动效"下仍要正常滚动**：全局 `!important` 会压过 `DanmakuLayer.vue:69` 的内联 `animationDuration`，弹幕会瞬间播完并停在屏外。规则必须从选择器层面排除 `.danmaku-layer`。
4. **背景图失败路径**：文件 >20MB、非图片、IndexedDB 不可用、blob 已被清库——要有明确提示或回退到"无背景"，不白屏；换图/重置后必须 `revokeObjectURL` 释放旧图。
5. **深色下 Element Plus 主题色被官方深色文件覆盖**：`element-plus/theme-chalk/dark/css-vars.css` 用 `html.dark`（特异度 0,1,1），高于 `:root`（0,1,0）。主题色与 `--el-color-primary*` 必须在 `html.dark[data-accent=…]` 下再声明一遍，否则深色下按钮变默认蓝。

---

### Task 1: 纯函数 `appearanceAttrs` + 单例 `useAppearance`

**Files:**
- Create: `frontend/src/utils/appearanceAttrs.js`
- Create: `frontend/src/composables/useAppearance.js`
- Test: `frontend/src/utils/__tests__/appearanceAttrs.test.js`
- Test: `frontend/src/composables/__tests__/useAppearance.test.js`

**Interfaces:**
- Consumes: nothing（第一个任务）。
- Produces:
  - `appearanceAttrs.js` 导出 `APPEARANCE_STORAGE_KEY = 'appearance-settings'`、`THEMES = ['light','dark','system']`、`ACCENTS = ['red','blue','pink','green','purple']`、`REDUCE_MOTION_MODES = ['system','on','off']`、`BG_TYPES = ['none','solid','gradient','image']`、`GRADIENTS = ['dawn','dusk','forest','ocean','mono']`、`BG_SCOPES = ['all','home']`、`SIDEBAR_MODES = ['auto','expanded','mini']`、`DENSITIES = ['comfortable','compact']`、`DEFAULT_APPEARANCE`（结构见 spec §4.1，去掉 `fontScale`）、`sanitize(raw) -> settings`（逐字段校验，非法值回退默认，深合并 `background` 与 `layout` 两个子树）、`computeHtmlAttrs(settings, { prefersDark, prefersReducedMotion }) -> { 'data-theme': 'light'|'dark', dark: boolean, 'data-accent': string, 'data-motion': 'reduce'|null, 'data-density': string }`、`clampBlur(v) -> 0..24 整数`、`clampDim(v) -> 0..0.9`、`isHexColor(v) -> boolean`。
  - `useAppearance.js` 导出 `useAppearance() -> { settings, update(path, value) -> boolean, reset(), resetGroup(group), apply() }`（模块级单例，`settings` 是 `ref`；`group ∈ 'appearance'|'background'|'layout'`）与 `initAppearance() -> void`（首次调用时应用一次并挂上 `matchMedia` 监听，重复调用不重复挂）。`update` 的 `path` 支持点号路径（如 `'background.blur'`），非法值**不写入**并返回 `false`；每次成功写入后 `persist` + `apply`。`persist` 必须 `try/catch`（存储不可用时静默失败，内存态仍生效）。

- [ ] **Step 1: 写 `appearanceAttrs.test.js`（失败态）**

覆盖：`DEFAULT_APPEARANCE` 的字段与取值（`theme: 'system'`、`accent: 'red'`、`reduceMotion: 'system'`、`background.type: 'none'`、`background.blur: 8`、`background.dim: 0.55`、`background.scope: 'all'`、`layout.sidebar: 'auto'`、`layout.density: 'comfortable'`）；`sanitize` 对坏 JSON 字符串、`null`、数组、缺字段、字段类型错（`theme: 'purple'`、`background.blur: 'abc'`、`layout: 5`）分别回退默认且保留合法兄弟字段（例如 `{ theme: 'dark', background: { type: 'solid', solid: 'red' } }` → `theme` 保留 `'dark'`、`background.solid` 回退 `'#f9f9f9'`、`background.blur` 回退 `8`）；`clampBlur(-5)=0`、`clampBlur(99)=24`、`clampBlur(7.6)=8`；`clampDim(2)=0.9`、`clampDim(-1)=0`；`isHexColor('#f9f9f9')=true`、`isHexColor('red')=false`、`isHexColor('#fff')=false`；`computeHtmlAttrs` 的六种组合（`system`+`prefersDark` 真/假、`light`+`prefersDark` 真、`dark`+`prefersDark` 假、`reduceMotion: 'system'`+`prefersReducedMotion` 真、`'on'`+假、`'off'`+真）——断言显式取值时不跟随系统，且 `dark` 布尔与 `data-theme` 一致。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceAttrs.test.js`
Expected: FAIL（`appearanceAttrs.js` 不存在）。

- [ ] **Step 3: 实现 `appearanceAttrs.js`**

`DEFAULT_APPEARANCE` 与 spec §4.1 一致，`background.solid` 默认 `'#f9f9f9'`、`background.gradient` 默认 `'dawn'`、`background.imageId` 默认 `null`。`sanitize` 先判 `typeof raw === 'object' && raw && !Array.isArray(raw)`，再逐字段白名单校验。`computeHtmlAttrs` 不碰 DOM。

- [ ] **Step 4: 运行确认通过**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceAttrs.test.js`
Expected: PASS。

- [ ] **Step 5: 写 `useAppearance.test.js`（失败态）**

必须用 `globalThis.localStorage` Map mock（照抄 `useDanmakuSettings.test.js:3-11` 的写法），且每个用例前 `vi.resetModules()` 后 `await import('../useAppearance')`——因为是模块级单例，不重置模块会串状态。用例：
  - 无存档时 `settings.value` 等于 `DEFAULT_APPEARANCE`。
  - 有存档时加载；存档坏 JSON 时回退默认且不抛。
  - **Review Focus 1**：`localStorage.setItem` 抛异常（mock 成 `vi.fn(() => { throw new Error('QuotaExceeded') })`）时 `update('theme','dark')` 不抛、`settings.value.theme === 'dark'`、`apply()` 仍把 `data-theme` 写到 `document.documentElement`。
  - `update('theme','dark')` 返回 `true` 并持久化（`JSON.parse(storage.get('appearance-settings')).theme === 'dark'`）；`update('theme','purple')` 返回 `false` 且存档不变。
  - `update('background.blur', 30)` 写入 `24`；`update('layout.sidebar','mini')` 写入子树。
  - 单例：两次 `useAppearance()` 返回的 `settings` 是同一个 ref（`===`）。
  - `reset()` 恢复默认并持久化；`resetGroup('background')` 只重置 `background` 子树、`theme` 保持 `'dark'`。
  - `apply()` 写入 `data-theme` / `data-accent` / `data-density` / `data-motion`，深色时加 `class="dark"`、浅色时移除。
  - **Review Focus 2**：`initAppearance()` 后触发 `matchMedia('(prefers-color-scheme: dark)')` 的 change（用 `vi.fn` 假 `matchMedia`，保存 `addEventListener` 回调手动调用，`matches` 改真）→ `data-theme` 变 `dark`；把 `theme` 显式设为 `light` 后再触发 change → 仍为 `light`。
  - `reset()` / `resetGroup('background')` 在 `background.imageId` 非空时调用 `deleteBgImage`（`vi.mock('../../utils/appearanceBg')` 断言被调用）。

- [ ] **Step 6: 运行确认失败**

Run: `cd frontend && npx vitest run src/composables/__tests__/useAppearance.test.js`
Expected: FAIL。

- [ ] **Step 7: 实现 `useAppearance.js`**

模块级 `const settings = ref(sanitize(readRaw()))`。`update` 解析点号路径 → 校验（枚举走 `includes`，`blur`/`dim` 走 clamp，`solid` 走 `isHexColor`，`imageId` 允许 `string|null`）→ 非法返回 `false` 不写；合法则写、`persist()`、`apply()`、返回 `true`。`apply()` 用 `computeHtmlAttrs(settings.value, { prefersDark: mqlDark.matches, prefersReducedMotion: mqlMotion.matches })` 写 `document.documentElement`（`data-motion` 为 `null` 时 `removeAttribute`）。`initAppearance()` 用 `apply()` + 两个 `matchMedia` 的 `change` 监听，模块级 `initialized` 标志防重复。

- [ ] **Step 8: 运行两个测试文件确认通过**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceAttrs.test.js src/composables/__tests__/useAppearance.test.js`
Expected: PASS。

- [ ] **Step 9: 提交**

```bash
git add frontend/src/utils/appearanceAttrs.js frontend/src/composables/useAppearance.js frontend/src/utils/__tests__/appearanceAttrs.test.js frontend/src/composables/__tests__/useAppearance.test.js
git commit -m "feat: ch29 外观设置模型与单例 composable"
```

---

### Task 2: 主题变量体系 + 防首屏闪烁

**Files:**
- Modify: `frontend/src/styles/theme.css`（现有 127 行，`:root` 在 `:2-47`）
- Modify: `frontend/src/main.js:4-5`
- Modify: `frontend/index.html:3-8`
- Test: `frontend/src/utils/__tests__/themeContract.test.js`

**Interfaces:**
- Consumes: Task 1 的 `APPEARANCE_STORAGE_KEY`、枚举、`computeHtmlAttrs` 的属性名（`data-theme` / `data-accent` / `data-motion` / `data-density`）。
- Produces: `theme.css` 中的完整变量集（下面 Step 3 列全名），后续所有颜色替换任务只能引用这些名字；`main.js` 的 CSS 引入顺序；`index.html` 的内联预置脚本。

- [ ] **Step 1: 写 `themeContract.test.js`（失败态）**

用 `fs.readFileSync` 读 `src/styles/theme.css` 与全部 `src/**/*.vue`（排除 `__tests__`），纯文本解析：
  - 收集 `.vue` 里所有 `var(--yt-[a-z0-9-]+`，断言每个都在 `theme.css` 的 `:root` 块里出现过（**这条现在就会失败**：`VideoPlayer.vue:1331` 用了 `--yt-hover-bg`，theme.css 里没有）。
  - 定义深色区域白名单 `DARK_REGION_VARS = ['--yt-dark-bg','--yt-dark-elevated','--yt-dark-border','--yt-dark-text','--yt-dark-text-secondary','--yt-player-bg','--yt-bg','--yt-bg-elevated','--yt-text-on-dark','--yt-text-on-dark-secondary','--yt-border-dark']` 与非颜色白名单 `NON_COLOR_VARS = ['--yt-header-height','--yt-sidebar-width','--yt-sidebar-mini-width','--yt-content-max-width','--yt-radius-sm','--yt-radius-md','--yt-radius-pill','--yt-font','--yt-grid-min','--yt-grid-gap']`；断言其余每个被用到的 `--yt-*` 都在 `html[data-theme="dark"]` 块里出现过。
  - 断言 `theme.css` 含 `html.dark[data-accent="red"]`（Review Focus 5 的锚点）。
  - 断言 `main.js` 里 `element-plus/theme-chalk/dark/css-vars.css` 的引入行在 `./styles/theme.css` 之前。
  - 断言 `index.html` 含 `appearance-settings`、`data-theme`、`data-accent`，且这段 `<script>` 不带 `type="module"`。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeContract.test.js`
Expected: FAIL（`--yt-hover-bg` 未定义；深色块与 accent 块不存在）。

- [ ] **Step 3: 扩写 `theme.css` 的 `:root`**

保留现有全部变量与取值不动，新增：
  - 颜色：`--yt-text-muted: #909090`、`--yt-bg-inset: #f5f5f5`、`--yt-hover-bg: #f2f2f2`、`--yt-link: #065fd4`、`--yt-focus-ring: #3ea6ff`。
  - 深色区域专用（不参与主题切换）：`--yt-dark-bg: #0f0f0f`、`--yt-dark-elevated: #212121`、`--yt-dark-border: #303030`、`--yt-dark-text: #ffffff`、`--yt-dark-text-secondary: #aaaaaa`、`--yt-player-bg: #000000`。
  - 网格密度：`--yt-grid-min: 280px`、`--yt-grid-gap: 16px`。
  - 状态色：`--yt-status-warn-bg/-fg/-border`、`--yt-status-info-bg/-fg/-border`、`--yt-status-danger-bg/-fg/-border`、`--yt-status-success-bg/-fg/-border`。浅色值**必须取自现有字面量**（`#fff7e6` / `#b26a00` / `#ffe0a3`、`#f0f5ff` / `#1c4dbd` / `#c6d9ff`、`#fdecec` / `#a8071a` / `#ffccc7`、`#f0f9eb` / `#4caf50`）；若某处用的字面量与上表不同（如 danger 背景还有 `#fff1f0`、成功色还有 `#67c23a`），**再加一个 `-alt` 变量**，不要改上表的值。
  - `body` 规则（`:56-61`）保持 `background: var(--yt-bg-page)`。

- [ ] **Step 4: 加深色块与主题色块**

```css
html[data-theme="dark"] { /* 上面所有非白名单 --yt-* 颜色变量的深色值 */ }
html[data-density="compact"] { --yt-grid-min: 240px; --yt-grid-gap: 12px; }
```

深色锚点值（其余由实现者按 YouTube Dark 取）：`--yt-bg-page: #0f0f0f`、`--yt-bg-surface: #212121`、`--yt-bg-surface-hover: #3a3a3a`、`--yt-bg-inset: #272727`、`--yt-border: #303030`、`--yt-text-primary: #f1f1f1`、`--yt-text-secondary: #aaaaaa`、`--yt-text-muted: #909090`、`--yt-hover-bg: #3a3a3a`、`--yt-link: #3ea6ff`；状态色换成深底亮字。主题色 5 套，锚点：`red` 保持现状（`#FF0000` / `#CC0000` / `rgba(255,0,0,0.1)`）、`blue #065fd4`、`pink #fb7299`、`green #2ba640`、`purple #7c4dff`；每套必须同时覆盖 `--yt-red` / `--yt-red-hover` / `--yt-red-light` 与 `--el-color-primary` + `light-3/5/7/8/9` + `dark-2`。**每个 accent 块的选择器必须写成两段**：`html[data-accent="x"], html.dark[data-accent="x"]`（后者特异度 0,2,1，压过 Element 的 `html.dark`）。`red` 也要写成块，不能只留 `:root` 里的旧声明。

- [ ] **Step 5: 改 `main.js` 引入顺序**

在 `import 'element-plus/dist/index.css'` 之后、`import './styles/theme.css'` 之前插入 `import 'element-plus/theme-chalk/dark/css-vars.css'`。

- [ ] **Step 6: `index.html` 加内联预置脚本**

放在 `<meta name="viewport">` 之后、`<title>` 之前，同步执行（无 `type`、无 `defer`）：读 `localStorage['appearance-settings']`（`try/catch` 全包），算出 `data-theme`（`system` 时用 `matchMedia('(prefers-color-scheme: dark)').matches`）、`class="dark"`、`data-accent`、`data-motion`（`system` 时用 `matchMedia('(prefers-reduced-motion: reduce)').matches`）、`data-density`，写到 `document.documentElement`。逻辑与 `computeHtmlAttrs` 一一对应，注释里写明"改这里必须同步改 `src/utils/appearanceAttrs.js`"。

- [ ] **Step 7: 运行契约测试 + 现有测试**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeContract.test.js`
Expected: PASS（`--yt-hover-bg` 已被定义，深色块与 accent 块齐备）。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + `vite build` 成功（`--yt-hover-bg` 从"靠 fallback"变成真变量，不应改变任何像素）。

- [ ] **Step 8: 提交**

```bash
git add frontend/src/styles/theme.css frontend/src/main.js frontend/index.html frontend/src/utils/__tests__/themeContract.test.js
git commit -m "feat: ch29 主题变量体系（深色/主题色/状态色）与首屏预置"
```

---

### Task 3: 颜色闸门 + 共享组件与布局层替换

**Files:**
- Create: `frontend/src/utils/__tests__/themeGuard.test.js`
- Modify: `frontend/src/components/AppHeader.vue`（21 处十六进制；Logo `fill="#FF0000"` 在 `:13`；页头 `:162` 附近 `#0f0f0f` 是深色页头背景）
- Modify: `frontend/src/components/AppSidebar.vue`（17 处；`.yt-sidebar-mini` / `.yt-sidebar-full` 背景 `#fff`；`.mini-item` `#606060`；hover `#f2f2f2`；active `#e5e5e5`；`.sidebar-footer` 边框 `#e5e5e5`；焦点环 `#3ea6ff`）
- Modify: `frontend/src/components/AppLayout.vue`（`.yt-layout` 背景 `#f9f9f9` 在 `:100`）
- Modify: `frontend/src/components/VideoCard.vue`（16 处；缩略图底 `#e5e5e5`、`.title` `#0f0f0f`、`.channel-name`/`.desc-snippet`/`.stats` `#606060`、`.card-tag` 底 `#f2f2f2`、`.dot` `#909090`、`:deep(.search-highlight)` `#FF0000`、占位渐变 `#e5e5e5→#d0d0d0`）
- Modify: `frontend/src/components/DanmakuLayer.vue`（1 处）

**Interfaces:**
- Consumes: Task 2 的变量集。
- Produces: `themeGuard.test.js` 导出/维护的 `CONVERTED_FILES` 常量（后续任务往里追加，最后一个任务断言它等于 `src` 下全部 `.vue`）。

- [ ] **Step 1: 写 `themeGuard.test.js`（失败态）**

读 `src/**/*.vue`（排除 `__tests__`）的原文，对每个文件抽出 `<style>` 块与 `<template>` 块，逐行检查：
  - 命中 `#[0-9a-fA-F]{3,8}` 且该行**不以** `/* theme-keep: <category> */` 结尾 → 失败。合法 category 只有三个：`dark-region`（本就属于深色区域）、`brand`（品牌/装饰色，浅深都可见）、`decor`（渐变端点等纯装饰）。
  - 带 `theme-keep` 的行里若出现保留色（`#0f0f0f #ffffff #fff #606060 #909090 #e5e5e5 #f2f2f2 #f9f9f9 #f5f5f5 #fafafa #ff0000 #fb7299 #00aeec #065fd4 #3ea6ff #fff7e6 #f0f5ff #fdecec #f0f9eb #fff1f0 #ffccc7`）→ 失败（高频语义色必须变量化，不许标注保留）。
  - 只对 `CONVERTED_FILES` 里的文件做上述断言（Task 3 只放本任务的 5 个文件）；另有一个用例断言 `CONVERTED_FILES` 里每个路径真实存在。
  - 失败信息里必须打印 `文件:行号: 原文`，便于定位。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js`
Expected: FAIL（5 个文件里大量未替换的十六进制）。

- [ ] **Step 3: 替换 5 个文件**

语义映射（按上下文判断，不是按字面量）：
  - 正文/标题色 → `var(--yt-text-primary)`；次要文字 → `var(--yt-text-secondary)`；弱化文字（`#909090`）→ `var(--yt-text-muted)`。
  - 卡片/面板底 → `var(--yt-bg-surface)`；hover 底 → `var(--yt-bg-surface-hover)`；页面底 → `var(--yt-bg-page)`；内嵌块底（`#f5f5f5`/`#fafafa`）→ `var(--yt-bg-inset)`。
  - 边框/分隔线 → `var(--yt-border)`；深色区域内的边框 → `var(--yt-dark-border)`。
  - 主题色 → `var(--yt-red)` / `var(--yt-red-hover)`；链接蓝 → `var(--yt-link)`；焦点环 → `var(--yt-focus-ring)`。
  - `AppHeader` 的页头底色、搜索框（`#121212` / `#303030` / focus `#3ea6ff`）、图标白字、Logo → 属于深色区域：底色用 `var(--yt-dark-bg)` / `var(--yt-dark-elevated)`，白字用 `var(--yt-dark-text)`，边框用 `var(--yt-dark-border)`。Logo `<rect fill="#FF0000">` 改 `fill="currentColor"` 并给 `.logo-icon` 加 `color: var(--yt-red)`（主题色要跟着换）。
  - `VideoCard` 占位渐变 `#e5e5e5→#d0d0d0`：两端都换成变量（`--yt-border` → `--yt-text-muted` 之类），不许留字面量。
  - `DanmakuLayer` 唯一那处若在 `.danmaku-item` 的 `text-shadow` 里且是 rgba，不受影响；若是十六进制且属于弹幕自身可读性，标 `/* theme-keep: brand */` 并在汇报里列出。
  - 确实需要保留的长尾值标 `/* theme-keep: <category> */` 并写清理由。

- [ ] **Step 4: 运行两道闸门 + 全量前端验收**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js src/utils/__tests__/themeContract.test.js`
Expected: PASS。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/utils/__tests__/themeGuard.test.js frontend/src/components
git commit -m "refactor: ch29 共享组件颜色变量化（AppHeader/AppSidebar/AppLayout/VideoCard/DanmakuLayer）"
```

---

### Task 4: 视图层替换（前台 10 个页面）

**Files:**
- Modify: `frontend/src/views/VideoPlayer.vue`（98 处；`:1331` 已用 `var(--yt-hover-bg, #f2f2f2)`，去掉 fallback）
- Modify: `frontend/src/views/Messages.vue`（47 处）
- Modify: `frontend/src/views/UserProfile.vue`（45 处）
- Modify: `frontend/src/views/Search.vue`（32 处）
- Modify: `frontend/src/views/Upload.vue`（18 处）
- Modify: `frontend/src/views/Notifications.vue`（16 处）
- Modify: `frontend/src/views/Home.vue`（16 处；`.shuffle-fab` `#fb7299` / hover `#f25c88` 是主题色）
- Modify: `frontend/src/views/Collection.vue`（8 处）
- Modify: `frontend/src/views/Login.vue`（8 处；Logo `fill="#FF0000"` 在 `:7`）
- Modify: `frontend/src/views/Register.vue`（8 处；Logo `fill="#FF0000"` 在 `:7`）
- Modify: `frontend/src/utils/__tests__/themeGuard.test.js`（`CONVERTED_FILES` 追加这 10 个）

**Interfaces:**
- Consumes: Task 2 变量集、Task 3 的 `CONVERTED_FILES` 约定。
- Produces: 网格密度变量落地——`Home.vue:430`、`Search.vue:425`、`UserProfile.vue:862`、`Collection.vue:181` 的 `repeat(auto-fill, minmax(280px, 1fr))` 改为 `minmax(var(--yt-grid-min), 1fr)`，对应 `gap: 16px` 改为 `var(--yt-grid-gap)`。媒体查询里的 `repeat(2, 1fr)`（`Home.vue:511,517`）与 `Search.vue:535` 的 `minmax(240px, 1fr)` **保持字面量不动**（窄屏规则优先于密度偏好）。

- [ ] **Step 1: `CONVERTED_FILES` 追加 10 个视图，运行闸门确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js`
Expected: FAIL（这 10 个文件仍有十六进制）。

- [ ] **Step 2: 按文件逐个替换（建议顺序：Home → Collection → Search → Notifications → Upload → Login → Register → Messages → UserProfile → VideoPlayer）**

沿用 Task 3 的语义映射，额外注意：
  - `VideoPlayer.vue`：播放器黑底区（视频容器、控制条、全屏弹幕条）用 `var(--yt-player-bg)` / `var(--yt-dark-*)`，标为深色区域；下方评论、简介、推荐区按普通语义替换。`:1331` 的 `var(--yt-hover-bg, #f2f2f2)` 去掉 fallback。
  - `Home.vue`：`.shuffle-fab` 的 `#fb7299` / `#f25c88` → `var(--yt-red)` / `var(--yt-red-hover)`（主题色要跟着换），它的 `box-shadow` 里的 rgba 保持不动。
  - `Login.vue` / `Register.vue`：Logo 同 Task 3 的 `currentColor` 做法。
  - 状态色（`#fff7e6` / `#f0f5ff` / `#fdecec` / `#f0f9eb` / `#fff1f0` / `#ffccc7` 等）→ 对应 `--yt-status-*`；同一语义出现第二种字面量时用 Task 2 预留的 `-alt` 变量，不要改已有变量值。

- [ ] **Step 3: 运行两道闸门 + 全量前端验收**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js src/utils/__tests__/themeContract.test.js`
Expected: PASS。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 4: 提交**

```bash
git add frontend/src/views frontend/src/utils/__tests__/themeGuard.test.js
git commit -m "refactor: ch29 前台视图颜色变量化（10 个页面）"
```

---

### Task 5: 管理后台替换 + 闸门收口

**Files:**
- Modify: `frontend/src/components/AdminLayout.vue`（13 处；`.admin-layout` 底 `#f0f0f0` 在 `:73`；侧栏 `#0f0f0f` / 页头 `#0f0f0f` / `#303030` / `#aaa` / `#fff` / active 边框 `#FF0000`）
- Modify: `frontend/src/views/admin/AdminDashboard.vue`（6 处）
- Modify: `frontend/src/views/admin/AdminLogin.vue`（6 处）
- Modify: `frontend/src/views/admin/AdminVideos.vue`（3 处）
- Modify: `frontend/src/utils/__tests__/themeGuard.test.js`（`CONVERTED_FILES` 追加 + 完整性用例）

**Interfaces:**
- Consumes: Task 3/4 的闸门与映射约定。
- Produces: `themeGuard.test.js` 里的完整性断言——`CONVERTED_FILES` 排序后必须等于 `src` 下全部 `.vue`（排除 `__tests__`）排序后；此后任何新增 `.vue` 不加入清单就会让闸门失败。

- [ ] **Step 1: `CONVERTED_FILES` 追加 4 个后台文件 + 加完整性用例，运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js`
Expected: FAIL（后台文件未替换）。

- [ ] **Step 2: 替换 4 个后台文件**

`AdminLayout.vue` 的侧栏与页头是深色区域：底色 `var(--yt-dark-bg)`、分隔线 `var(--yt-dark-border)`、白字 `var(--yt-dark-text)`、次要字 `var(--yt-dark-text-secondary)`、active 左边框 `var(--yt-red)`；内容区 `#f0f0f0` → `var(--yt-bg-page)`（后台内容区要跟随深色）。`AdminDashboard` / `AdminLogin` / `AdminVideos` 按普通语义替换。

- [ ] **Step 3: 运行两道闸门 + 全量验收**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeGuard.test.js src/utils/__tests__/themeContract.test.js`
Expected: PASS（含完整性用例）。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 4: 浏览器抽查浅色零变化**

在 1280 宽下打开首页、播放页、消息页、后台概览，与改造前截图对比：不应出现任何颜色差异（变量浅色值等于原字面量）。有差异说明某个变量取值写错，回到对应文件修。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/components/AdminLayout.vue frontend/src/views/admin frontend/src/utils/__tests__/themeGuard.test.js
git commit -m "refactor: ch29 管理后台颜色变量化并收口颜色闸门"
```

---

### Task 6: 背景图存储 + `AppBackground` 组件

**Files:**
- Create: `frontend/src/utils/appearanceBg.js`
- Create: `frontend/src/components/AppBackground.vue`
- Modify: `frontend/src/App.vue`（19 行）
- Modify: `frontend/src/components/AppLayout.vue:98-101`（`.yt-layout` 背景改 `transparent`）
- Test: `frontend/src/utils/__tests__/appearanceBg.test.js`
- Test: `frontend/src/components/__tests__/AppBackground.test.js`

**Interfaces:**
- Consumes: Task 1 的 `useAppearance()`（`settings`）、`DEFAULT_APPEARANCE`；Task 2 的 `--yt-bg-page`。
- Produces:
  - `appearanceBg.js` 导出 `BG_DB_NAME = 'appearance-bg'`、`BG_STORE = 'images'`、`BG_MAX_BYTES = 20 * 1024 * 1024`、`BG_MAX_SIDE = 1920`、`BG_JPEG_QUALITY = 0.82`、`openBgDb(idbFactory = globalThis.indexedDB) -> Promise<IDBDatabase>`、`saveBgImage(blob, idbFactory?) -> Promise<string /* id */>`、`loadBgImage(id, idbFactory?) -> Promise<Blob|null>`、`deleteBgImage(id, idbFactory?) -> Promise<void>`、`compressImage(file, { maxSide, quality } = {}) -> Promise<Blob>`、`revokeBgUrl(url)`。
  - `AppBackground.vue`：无 props；`position: fixed; inset: calc(-1 * var(--bg-blur)); z-index: -1; pointer-events: none`；内部按 `settings.background.type` 渲染 none / 纯色 / 渐变 / 图片，图片之上叠一层 `background: var(--yt-bg-page); opacity: dim` 的遮罩；`scope === 'home'` 时仅 `route.path === '/'` 渲染。

- [ ] **Step 1: 写 `appearanceBg.test.js`（失败态）**

jsdom 没有 IndexedDB，所以模块的所有 IO 函数都接受可注入的 `idbFactory`；测试里写一个 30 行内的假实现（`open` 返回带 `transaction/objectStore/put/get/delete` 的对象，用 Map 存值，`put` 记录 key）。用例：
  - `saveBgImage` 后 `loadBgImage` 拿回同一个 Blob；`deleteBgImage` 后 `loadBgImage` 返回 `null`。
  - `openBgDb` 在 `idbFactory` 为 `undefined` 时 reject（错误信息含 `IndexedDB 不可用`）。
  - **Review Focus 4**：`saveBgImage` 传入 `> BG_MAX_BYTES` 的 Blob 时 reject，错误信息含 `20MB`，且假实现里没有写入任何记录。
  - `compressImage` 传入非图片（`new Blob(['x'], { type: 'text/plain' })`）时 reject，错误信息含 `不是图片`；传入 `> BG_MAX_BYTES` 的 File 时 reject 且信息含 `20MB`。
  - `revokeBgUrl` 调用 `URL.revokeObjectURL`（`vi.spyOn(URL, 'revokeObjectURL')`）。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceBg.test.js`
Expected: FAIL。

- [ ] **Step 3: 实现 `appearanceBg.js`**

`openBgDb` 用 `indexedDB.open(BG_DB_NAME, 1)`，`onupgradeneeded` 里 `createObjectStore(BG_STORE)`；三个 IO 函数都 `try/catch` 包住事务并 reject 出中文错误。`compressImage` 用 `createImageBitmap` + `OffscreenCanvas`（不可用时回退 `document.createElement('canvas')`）等比缩到最长边 `BG_MAX_SIDE`，`canvas.toBlob('image/jpeg', BG_JPEG_QUALITY)`；先校验 `file.type.startsWith('image/')` 与 `file.size`。

- [ ] **Step 4: 运行确认通过**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceBg.test.js`
Expected: PASS。

- [ ] **Step 5: 写 `AppBackground.test.js`（失败态）**

`mount(AppBackground, { global: { mocks: { $route: { path: '/' } } } })`（或 `global: { stubs: { RouterLink: true } }` + `vi.mock('vue-router', () => ({ useRoute: () => ({ path: routePath }) }))`）。用例：
  - `type: 'none'` 时不渲染背景层元素（`wrapper.find('.app-bg').exists() === false`）。
  - `type: 'solid'` 时渲染且内联 `background-color` 为所选颜色；`type: 'gradient'` 时渲染渐变层。
  - `type: 'image'` 且 `loadBgImage` 返回 Blob 时渲染 `<img>`，`src` 以 `blob:` 开头；**Review Focus 4**：把 `imageId` 换成另一个后，断言 `URL.revokeObjectURL` 被调用过一次（旧图释放）。
  - **Review Focus 4**：`loadBgImage` reject 时组件不抛、`wrapper.find('.app-bg').exists() === false`、`console.warn` 被调用（`vi.spyOn(console, 'warn')`）。
  - `scope: 'home'` + `route.path === '/search'` 时不渲染；`route.path === '/'` 时渲染。
  - 遮罩层 `opacity` 等于 `settings.background.dim`。

- [ ] **Step 6: 运行确认失败**

Run: `cd frontend && npx vitest run src/components/__tests__/AppBackground.test.js`
Expected: FAIL。

- [ ] **Step 7: 实现 `AppBackground.vue` 并接线**

组件内 `watch(() => settings.value.background, applyBackground, { immediate: true, deep: true })`；`applyBackground` 负责：算 `blur`/`dim` 写 CSS 变量、释放旧 objectURL、异步 `loadBgImage` 后 `URL.createObjectURL`（用请求序号防竞态，过期结果丢弃）、失败时 `console.warn` 并渲染 none。`onUnmounted` 释放 objectURL。
  - `App.vue`：在 `<router-view v-if="isStandalone" />` 与 `<AppLayout v-else>` 之外渲染 `<AppBackground v-if="!isAdmin" />`（`isAdmin = route.path.startsWith('/admin')`；登录/注册页要背景，后台不要）。
  - `AppLayout.vue`：`.yt-layout { background: transparent }`（背景由 `body` 的 `--yt-bg-page` 与背景层负责）。
  - `main.js`：在 `app.mount('#app')` 之前调用 `initAppearance()`。

- [ ] **Step 8: 运行新测试 + 全量验收**

Run: `cd frontend && npx vitest run src/utils/__tests__/appearanceBg.test.js src/components/__tests__/AppBackground.test.js`
Expected: PASS。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 9: 提交**

```bash
git add frontend/src/utils/appearanceBg.js frontend/src/components/AppBackground.vue frontend/src/App.vue frontend/src/components/AppLayout.vue frontend/src/main.js frontend/src/utils/__tests__/appearanceBg.test.js frontend/src/components/__tests__/AppBackground.test.js
git commit -m "feat: ch29 背景层（纯色/渐变/本机图片 + 模糊与遮罩）"
```

---

### Task 7: 侧边栏偏好与汉堡按钮

**Files:**
- Modify: `frontend/src/components/AppLayout.vue:26-71`（`miniSidebar` computed、`toggleSidebar`）
- Test: `frontend/src/components/__tests__/AppLayout.test.js`

**Interfaces:**
- Consumes: Task 1 的 `useAppearance()`（`settings.value.layout.sidebar`）。
- Produces: `AppLayout` 的桌面端汉堡行为改为切换侧边栏形态（不再 `router.push('/')`），切换只改会话临时状态、不写回 `appearance-settings`；移动端行为不变。`miniSidebar` 判定优先级：移动端（<768）恒 `false` → 768–1023 恒 `true` → ≥1024 走偏好（`auto` 复刻 `route.path === '/'`；`expanded`/`mini` 忽略 `route.path`）。

- [ ] **Step 1: 写 `AppLayout.test.js`（失败态）**

`mount(AppLayout, { global: { stubs: { AppHeader: true, AppSidebar: true, RouterLink: true } } })`，`vi.mock('vue-router')` 提供可变的 `route.path` 与 `push` spy，`vi.mock('../../stores/ws')` 提供 `connect/refreshUnread/refreshMessagesUnread` 空实现，`window.innerWidth` 用 `Object.defineProperty` 改写后 `dispatchEvent(new Event('resize'))`。用例：
  - 1280 宽 + `auto`：首页 `AppSidebar` 的 `mini` prop 为 `true`，`/search` 为 `false`（与改造前一致）。
  - 1280 宽 + `expanded`：首页 `mini` 为 `false`。
  - 1280 宽 + `mini`：`/search` 的 `mini` 为 `true`。
  - 900 宽 + `expanded`：仍为 `true`（约束 2 优先于偏好）。
  - 430 宽 + `mini`：仍为 `false`（移动端恒完整栏）。
  - 汉堡：1280 宽 + `auto` 在 `/search`（`mini=false`）点 `toggle-sidebar` → `mini` 变 `true` 且 `router.push` **未被调用**（不再跳首页）。
  - 临时状态跨路由：切换后把 `route.path` 从 `/search` 改成 `/`，`mini` 不被重置。
  - 临时状态不写回：`localStorage['appearance-settings']` 内容在切换前后完全相同；刷新（重新 mount）后回到偏好值。
  - 偏好变更重置临时状态：切换后 `update('layout.sidebar', 'expanded')` → `mini` 变 `false`。
  - 移动端：430 宽点 `toggle-sidebar` → 根节点带 `sidebar-open` 类；再点一次移除。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/components/__tests__/AppLayout.test.js`
Expected: FAIL。

- [ ] **Step 3: 改 `AppLayout.vue`**

把 `miniSidebar` 从纯 computed 改成"偏好 + 会话临时覆盖"：
  - 新增 `const sidebarOverride = ref(null)`（`null | 'expanded' | 'mini'`）。
  - `miniSidebar` computed 按上面的优先级求值；≥1024 时 `const pref = sidebarOverride.value ?? settings.value.layout.sidebar`，`expanded → false`、`mini → true`、`auto → route.path === '/'`。
  - `toggleSidebar()`：移动端分支不变；桌面端改为 `sidebarOverride.value = miniSidebar.value ? 'expanded' : 'mini'`，**删掉 `router.push('/')`**（`navigate()` 仍用 `router`，不要删 import）。
  - `watch(() => settings.value.layout.sidebar, () => { sidebarOverride.value = null })`。
  - 在 `miniSidebar` 上方保留原注释并补一句：三条约束（移动端恒完整栏 / 768–1023 恒迷你栏 / 首页默认迷你栏）里，前两条优先于偏好，第三条在显式偏好下让位。

- [ ] **Step 4: 运行测试 + 全量验收**

Run: `cd frontend && npx vitest run src/components/__tests__/AppLayout.test.js`
Expected: PASS。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/components/AppLayout.vue frontend/src/components/__tests__/AppLayout.test.js
git commit -m "feat: ch29 侧边栏默认形态偏好与汉堡展开收起"
```

---

### Task 8: 减少动效（弹幕豁免）

**Files:**
- Modify: `frontend/src/styles/theme.css`（追加 `data-motion` 规则块）
- Test: `frontend/src/utils/__tests__/themeMotion.test.js`

**Interfaces:**
- Consumes: Task 1 的 `data-motion="reduce"` 属性（`apply()` 已写）、Task 2 的 `theme.css` 结构。
- Produces: `theme.css` 里的减少动效规则块，选择器必须从匹配集合里排除 `.danmaku-layer` 及其后代。

- [ ] **Step 1: 写 `themeMotion.test.js`（失败态）**

读 `theme.css` 原文断言：
  - 存在 `html[data-motion="reduce"]` 规则块，且块内出现 `animation-duration`、`animation-iteration-count`、`transition-duration`。
  - **Review Focus 3**：该块的选择器里必须出现 `:not(.danmaku-layer)` 与 `:not(.danmaku-layer *)`（即弹幕被排除在匹配集合之外），且块内**不得**出现 `!important` 作用于 `.danmaku-layer` 的规则。
  - 块内不得出现裸 `* {` 形式的无排除选择器（防止回退成全局压制）。
  - 断言 `.danmaku-layer` 字样在文件中出现次数 ≥ 1（豁免规则确实存在）。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeMotion.test.js`
Expected: FAIL。

- [ ] **Step 3: 在 `theme.css` 追加规则**

```css
html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *),
html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *)::before,
html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *)::after {
  animation-duration: 0.001ms !important;
  animation-iteration-count: 1 !important;
  transition-duration: 0.001ms !important;
  scroll-behavior: auto !important;
}
```

用 `:not()` 排除而不是"之后再写一条更高特异度的覆盖"：内联 `animationDuration` 无法从样式表恢复（`revert`/`revert-layer` 回到的是 UA/用户层，不是内联），只有让规则**不匹配**弹幕元素，内联值才生效。注释里写清这个原因。`Home.vue` 的 `shuffle-spin ... infinite` 属于装饰性动画，被这条规则停掉是预期行为。

- [ ] **Step 4: 运行测试 + 全量验收**

Run: `cd frontend && npx vitest run src/utils/__tests__/themeMotion.test.js`
Expected: PASS。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/styles/theme.css frontend/src/utils/__tests__/themeMotion.test.js
git commit -m "feat: ch29 减少动效（弹幕滚动豁免）"
```

---

### Task 9: 设置页、路由与入口

**Files:**
- Create: `frontend/src/views/Settings.vue`
- Modify: `frontend/src/router/index.js`（在 `/notifications` 之后、`/admin/login` 之前插入）
- Modify: `frontend/src/components/AppHeader.vue`（右侧通知铃铛旁加齿轮按钮，`:61-68` 附近）
- Test: `frontend/src/views/__tests__/Settings.test.js`

**Interfaces:**
- Consumes: Task 1 的 `useAppearance()`（`settings` / `update` / `reset` / `resetGroup`）、`ACCENTS` / `THEMES` / `REDUCE_MOTION_MODES` / `GRADIENTS` / `BG_SCOPES` / `SIDEBAR_MODES` / `DENSITIES`；Task 6 的 `compressImage` / `saveBgImage` / `deleteBgImage` / `BG_MAX_BYTES`；既有的 `useDanmakuSettings()`（`settings` / `update` / `reset`）与 `useVideoVolume()`（`settings` / `setVolume` / `toggleMute` / `reset`）。
- Produces: 路由 `{ path: '/settings', name: 'Settings', component: () => import('../views/Settings.vue'), meta: { requiresAuth: false } }`；`AppHeader` 新增齿轮按钮 `@click="$emit('navigate', '/settings')"`、`aria-label="设置"`。

- [ ] **Step 1: 写 `Settings.test.js`（失败态）**

`mount(Settings, { global: { plugins: [ElementPlus] } })`（若 Element 组件在 jsdom 下挂载异常，退化为 `stubs` 掉表单控件、只断言分组导航与关键文案）。用例：
  - 四个分组导航项存在：`外观`、`背景`、`播放`、`布局`。
  - **不出现**字号缩放控件（断言 `wrapper.text()` 不含 `字号`，且不存在 `fontScale` 相关输入）。
  - 外观分组：把主题选成 `dark` → `localStorage['appearance-settings'].theme === 'dark'`；主题色选 `blue` → `accent === 'blue'`；减少动效选 `on` → `reduceMotion === 'on'`。
  - 布局分组：侧边栏选 `expanded` → `layout.sidebar === 'expanded'`；密度选 `compact` → `layout.density === 'compact'`；分组文案含"窄窗口与移动端不受影响"。
  - 播放分组：改弹幕开关 → 写入的是 `danmaku-settings`（不是 `appearance-settings`）；改音量 → 写入 `video-volume`；`appearance-settings` 里**不出现** `enabled` / `volume` / `muted` 字段。
  - 播放分组"恢复默认"→ 两个既有 key 回到 `DEFAULT_DANMAKU_SETTINGS` / `DEFAULT_VIDEO_VOLUME`。
  - 背景分组：选 >20MB 的文件 → `ElMessage.error` 被调用（`vi.mock('element-plus')` 部分 mock 或 spy）且 `appearance-settings.background.type` 仍为 `none`；选合法图片 → `type === 'image'` 且 `imageId` 非空。
  - 每个分组底部有"恢复默认"按钮；点外观分组的 → `theme` 回 `'system'` 且 `accent` 回 `'red'`。
  - 路由：`router.getRoutes()` 里存在 `name === 'Settings'` 且 `meta.requiresAuth === false`（在用例里 `await import('../../router/index.js')`）。

- [ ] **Step 2: 运行确认失败**

Run: `cd frontend && npx vitest run src/views/__tests__/Settings.test.js`
Expected: FAIL。

- [ ] **Step 3: 实现 `Settings.vue`**

单文件、Element Plus 表单控件。左侧分组导航（`外观` / `背景` / `播放` / `布局`），移动端（`@media (max-width: 768px)`）改为顶部横向滚动 tabs。每个分组底部一个"恢复默认"按钮：外观/背景/布局调 `resetGroup(...)`，播放调两个既有 composable 的 `reset()`。
  - 外观：主题三选一（浅色/深色/跟随系统）、主题色 5 个色块、减少动效三选一。
  - 背景：类型四选一（无/纯色/渐变/图片）、纯色取色（`el-color-picker`）、渐变预设 5 选 1、图片选择（`<input type="file" accept="image/*">` → `compressImage` → `saveBgImage` → `update('background.imageId', id)`；先 `deleteBgImage` 旧 id）、模糊 0–24 滑块、遮罩 0–0.9 滑块、作用范围（全部页面/仅首页）。失败统一 `ElMessage.error(中文提示)`，不改设置。
  - 播放：直接绑定 `useDanmakuSettings()` 的 `settings` + `update`（开关/透明度/速度/密度/颜色）与 `useVideoVolume()` 的 `settings` + `setVolume` / `toggleMute`。**不得**把播放字段写进 `appearance-settings`。
  - 布局：侧边栏三选一（自动/始终展开/始终收起）+ 卡片密度二选一（舒适/紧凑），下方注明"窄窗口（768–1023）与移动端不受影响"。
  - 页面自身全部用 `--yt-*` 变量（它是深色适配的验收样板），不引入任何十六进制（`themeGuard` 会拦）。

- [ ] **Step 4: 加路由与入口**

`router/index.js` 插入 `/settings` 路由（`meta: { requiresAuth: false }`）；`AppHeader.vue` 在通知铃铛按钮旁加齿轮按钮，`@click="$emit('navigate', '/settings')"`、`aria-label="设置"`，放在已登录分支内（游客看不到 header，spec §4.9 已确认不加登录页入口）。

- [ ] **Step 5: 运行新测试 + 两道闸门 + 全量验收**

Run: `cd frontend && npx vitest run src/views/__tests__/Settings.test.js src/utils/__tests__/themeGuard.test.js src/utils/__tests__/themeContract.test.js`
Expected: PASS（`Settings.vue` 也必须在 `CONVERTED_FILES` 里——本步把它加进去）。

Run: `cd frontend && npm run verify`
Expected: 测试全绿 + build 成功。

- [ ] **Step 6: 提交**

```bash
git add frontend/src/views/Settings.vue frontend/src/router/index.js frontend/src/components/AppHeader.vue frontend/src/views/__tests__/Settings.test.js frontend/src/utils/__tests__/themeGuard.test.js
git commit -m "feat: ch29 设置页（外观/背景/播放/布局）与入口"
```

---

### Task 10: 文档、全量验收与浏览器实测

**Files:**
- Create: `dev-notes/ch29-appearance-settings.md`
- Modify: `docs/architecture.md`（前端结构 + 关键链路补"主题与外观"一节）
- Modify: `docs/pitfalls.md`（新增一节：颜色变量化与深色适配的坑）
- Modify: `docs/data-model.md`（说明本轮无表结构变更；如该文件有"前端本地存储"小节则补三个 key）
- Modify: `AGENTS.md`（章节列表补到 ch29）

**Interfaces:**
- Consumes: 前 9 个任务全部产出。
- Produces: 可交付状态（工作树干净、验收通过、实测数据已清理）。

- [ ] **Step 1: 写 `dev-notes/ch29-appearance-settings.md`**

按既有章节笔记格式：动机、方案取舍（为什么纯前端、为什么不改播放 composable、为什么字号不做）、实现要点（变量体系、两道闸门、背景层、侧边栏优先级、弹幕豁免）、踩坑、验收结果、遗留。

- [ ] **Step 2: 更新三份项目地图文档与 `AGENTS.md`**

`docs/architecture.md` 补前端结构里的新文件（`composables/useAppearance.js`、`utils/appearanceAttrs.js`、`utils/appearanceBg.js`、`components/AppBackground.vue`、`views/Settings.vue`）与"主题与外观"链路（`index.html` 预置 → `initAppearance()` → `apply()` 写 `<html>` 属性 → `theme.css` 变量 → 组件引用）。`docs/pitfalls.md` 新增一节，至少包含：Element `html.dark` 特异度压过 `:root`、`--yt-hover-bg` 这类"用了但没定义"的变量、深色区域不能参与主题切换、弹幕内联 `animation-duration` 不能被全局 `!important` 压制、IndexedDB 存背景图而非 localStorage。`AGENTS.md` 的章节列表补 ch29。

- [ ] **Step 3: 全量验收**

Run: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`（仓库根目录）
Expected: 末行 `验收全部通过 ✔`、EXIT=0；贴出前端测试文件数/用例数与后端 `Tests run: N, Failures: 0, Errors: 0` 真实汇总行。

- [ ] **Step 4: 浏览器实测（按 spec §6 逐条）**

逐条记录结果，未实测的明确写"未实测"：
  1. 浅/深/跟随系统三态在首页、搜索、播放页、消息、通知、上传、个人主页、合集、后台概览逐页切换，无浅色残块、文字可读。
  2. 刷新后保持；首屏无白闪（刷新时观察 `<html>` 属性是否在首帧前就位）。
  3. 背景图：选图 → 生效 → 模糊/遮罩滑块有效 → 刷新后仍在 → 换图后旧图释放（DevTools Memory 面板或 `URL.revokeObjectURL` 计数）；`scope: home` 仅首页生效；`/admin/*` 无背景层。
  4. 播放偏好：设置页改弹幕/音量 → 播放页生效；播放器里改音量 → 重开设置页显示新值。
  5. 失败路径：把 `appearance-settings` 写成坏 JSON、把 IndexedDB 清空、选 >20MB 图片，各有提示或回退，不白屏。
  6. 移动端 430 宽：设置页可用、背景层正常、`document.documentElement.scrollWidth <= window.innerWidth`（无横向溢出）。
  7. 侧边栏：1280 宽下 `auto` / `expanded` / `mini` 三态；汉堡展开收起不跳路由、刷新回到偏好值；768–1023 恒迷你栏、<768 恒抽屉；切路由形态不重置。
  8. 减少动效：开启后 `Home` 的换一换图标不再无限旋转，**弹幕仍正常滚动**（Review Focus 3 的真机验证）。
  9. **Review Focus 5**：深色 + 切换主题色，检查 `el-button type="primary"`、`el-tag`、分页高亮是否跟随主题色（不是默认蓝）。

- [ ] **Step 5: 清理实测数据**

删除实测上传的背景图（IndexedDB `appearance-bg`）与 `appearance-settings`、`danmaku-settings`、`video-volume` 的测试值，恢复到实测前状态；在汇报里写明清理结果。

- [ ] **Step 6: 提交**

```bash
git add dev-notes/ch29-appearance-settings.md docs AGENTS.md
git commit -m "docs: ch29 外观与偏好设置中心开发笔记与项目地图更新"
```

---

## 自检记录（写计划时已核对）

- **spec 覆盖**：§4.1 设置模型 → Task 1；§4.2 主题机制与首屏预置 → Task 2；§4.3 颜色语义替换 → Task 3/4/5；§4.4 背景层 → Task 6；§4.5 侧边栏与汉堡 → Task 7；§4.6 主题色 → Task 2（变量）+ Task 3/4（替换）；§4.7 减少动效 → Task 8；§4.8 覆盖范围 → Task 3/4/5；§4.9 设置页与入口 → Task 9；§5 留给实现者的取色/渐变命名/压缩参数 → Task 2、Task 6、Task 9；§6 验收 → Task 10；§7 不做项 → Global Constraints。
- **类型一致**：`useAppearance()` 的返回形状在 Task 1 定义，Task 6/7/9 只用 `settings` / `update` / `reset` / `resetGroup`；`appearanceBg` 的函数名在 Task 6 定义，Task 1 的 `reset` 对 `deleteBgImage` 的依赖用 `vi.mock` 断言（Task 1 只声明调用点，Task 6 落地实现——若 Task 1 早于 Task 6 执行，`vi.mock` 一个尚不存在的模块会失败，**因此 Task 1 的 `reset` 里对 `deleteBgImage` 的调用先留 TODO 注释并把该断言标 `it.skip`，Task 6 Step 8 取消 skip**）。
- **Review Focus 落点**：1 → Task 1 Step 5、Task 9 Step 1、Task 10 Step 4.5；2 → Task 1 Step 5；3 → Task 8 Step 1 + Task 10 Step 4.8；4 → Task 6 Step 1/5 + Task 10 Step 4.5；5 → Task 2 Step 1/4 + Task 10 Step 4.9。
- **比例**：本计划约 480 行，对应约 1200 行实现与 8 个测试文件；代码块只出现在"选择器写法""测试必须断言的形状"这类签名定不下来的地方。
