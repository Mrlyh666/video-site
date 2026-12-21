# ch29 外观与偏好设置中心（主题/背景/播放/布局）

> 目标：给长期使用的自己做一个前端设置中心——深色模式、5 种主题色、减少动效、背景层（纯色/渐变/本机图片+模糊+遮罩）、弹幕与音量播放偏好、网格密度、侧边栏形态，全部即时生效、纯前端持久化。
> 定位：纯前端章节（spec：`docs/superpowers/specs/2026-12-19-appearance-settings-design.md`，计划：`docs/superpowers/plans/2026-12-19-ch29-appearance-settings.md`）。Task 1–9 在本分支完成（提交 `1e96a77`…`c96375f`），Task 10 为文档 + 全量验收（本文）。浏览器实测由主控执行，见 §6。
> 一句话原则：**偏好只存一份、来源只有一个**——外观模型只存 `appearance-settings`；播放偏好仍归 `danmaku-settings` / `volume` 两个既有 key，谁都不做副本。

> 编号说明：`dev-notes/` 里 ch29 已被私密视频章占用（`ch29-private-videos.md`）。本章沿用计划中的 ch29 编号（文件名 `ch29-appearance-settings.md` 区分），AGENTS.md 索引已注明 ch29 含两章。

## 1. 方案取舍

### 为什么纯前端（方案 A，弃 B/C）

| 方案 | 内容 | 结论 |
|---|---|---|
| A（选定） | localStorage + IndexedDB + `<html>` 挂 `data-theme`/`class="dark"`/`data-accent` | 零后端改动、即时生效、游客/未登录也能自救（`/settings` 为 `meta.requiresAuth:false`） |
| B = A + 后端 | `user_preferences` 表 + 读写接口 + 冲突合并规则 + 背景图上传接口 | 多设备一致，但用户单人长期使用、多设备同步收益低；不做，留升级口 |
| C 纯后端 | 偏好全在服务端 | 游客无设置、每次改要落库，体验割裂，排除 |

选 A 的核心理由：**读写全收在 `useAppearance` 一个 composable 里**，将来升级 B 只改这一个文件，组件层零感知。

### 为什么播放偏好不进外观模型、不改播放 composable

播放器（`VideoPlayer.vue`）每次改弹幕/音量都写 `danmaku-settings` / `video-volume` 两个 key（`useDanmakuSettings.js` / `useVideoVolume.js` 各自独立存储、每次调用各建一份内存态）。如果 `appearance-settings` 再存一份副本，必然出现「播放器里改了、设置页显示旧值」，而且反向同步在播放器侧无处可挂。所以设置页的「播放」分组**直接调用** `useDanmakuSettings()` / `useVideoVolume()` 的 `update` / `setVolume` / `toggleMute`，不写 `appearance-settings`、不改这两个 composable、不新增存储。T9 用最严格的断言锁住这一点：播放分组操作后 `localStorage.getItem('appearance-settings') === null`。

### 为什么字号缩放不做（用户 2026-12-19 决定）

- 全站 182 处 `font-size` 全是 px、无 rem，改根字号无效；只能 `html { zoom }`。
- 但 `zoom` 会把 **vh 派生的承重布局**一起缩放：`AppSidebar.vue` / `Messages.vue` 的 `height: calc(100vh - var(--yt-header-height))`、`AdminLayout.vue` 的 `100vh`、`Home.vue` 悬浮按钮与 `AppLayout.vue` 移动抽屉等固定定位元素——放大后侧栏/消息面板比视口高出现内部滚动条、固定元素偏锚点，430px 无横向溢出的验收标准有直接风险。
- 结论：模型不留 `fontScale` 字段、设置页不出现控件；需要放大用浏览器缩放。同批砍掉的还有「播放自动下一集」（无 next 逻辑，纯死开关）。

## 2. 改动清单（Task 1–9）

| 任务 | commit | 内容 |
|---|---|---|
| T1 外观模型 + 单例 composable | `1e96a77` + 修复 `86ed0a9` | `utils/appearanceAttrs.js`（144 行纯函数：枚举/默认值/sanitize 白名单逐字段回退/computeHtmlAttrs/clamp）；`composables/useAppearance.js`（207 行模块级单例：`update(path,value)` 点号路径、非法不写不持久化不 apply 返 false；`initAppearance()` 挂 `prefers-color-scheme` / `prefers-reduced-motion` 监听） |
| T2 主题变量体系 | `f5173f0` + 修复 `bcf3af0` | `theme.css` 127→281 行：`:root` 只增不改、`html[data-theme="dark"]`、5 个 accent 块、密度 compact；`main.js` 引入 `element-plus/theme-chalk/dark/css-vars.css`；`index.html` head 内联预置脚本；`utils/__tests__/themeContract.test.js`（26 用例） |
| T3 共享组件颜色变量化 | `f93c9db` + 修复 `9bff56e` | AppHeader/AppSidebar/AppLayout/VideoCard/DanmakuLayer 五组件；`themeGuard.test.js`（12 用例，`CONVERTED_FILES` + `collectVueFiles()`）；`:root` 新增 8 个不切换的 `--yt-dark-*` 变量；修复 VideoCard 占位渐变终点（见 §4.1） |
| T4 前台视图变量化 | `4dbf974` + 修复 `1e3a7c3` | 10 个用户端视图 + 13 个切换变量（`--yt-surface-subtle` / `--yt-ai-hint-*` / `--yt-status-*` / `--yt-chip-*` 等）；网格密度 4 处接 `--yt-grid-min` / `--yt-grid-gap`；修复 13 处 `--yt-dark-text` 误用（见 §4.2） |
| T5 管理后台变量化 | `19dcf5a` | AdminLayout/AdminDashboard/AdminLogin/AdminVideos 四文件；`CONVERTED_FILES` +9=24 项并加**完整性断言** `[...CONVERTED_FILES].sort()` 等于 `collectVueFiles()`；新增 `--yt-admin-card-border` / `--yt-dark-login-gradient-end` |
| T6 背景层 | `a420e3f` + 修复 `c735aad` | `utils/appearanceBg.js`（IndexedDB `appearance-bg`：20MB 上限、长边 1920、JPEG q0.82 压缩、可注入 `idbFactory`）；`components/AppBackground.vue`（fixed + 外扩 inset + blur + dim 遮罩 + scope home + `loadSeq` 竞态护栏 + objectURL 释放）；`App.vue` 挂 `<AppBackground v-if="!isAdmin">`；`main.js` mount 前调 `initAppearance()`；补齐 T1 留下的 R1 TODO（`dropBgImage` 接 `deleteBgImage`，取消 2 个 `it.skip`） |
| T7 侧边栏形态偏好 | `fbc7c4c` | `AppLayout.vue`：`sidebarOverride`（会话内存，绝不写 localStorage）+ 优先级链 `isMobile → viewport<1024 → override ?? settings.layout.sidebar`；汉堡改真正展开/收起；`AppLayout.test.js` 10 用例 |
| T8 减少动效 | `dca4620` | `theme.css` 末尾 `html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *)` 规则（弹幕豁免，见 §3.5）；`themeMotion.test.js` 6 用例（TDD） |
| T9 设置页 + 入口 | `c96375f` | `views/Settings.vue`（631 行，外观/背景/播放/布局四组，≤768px 顶部横向 tabs + `scrollIntoView`）；路由 `/settings`（`requiresAuth:false`）；`AppHeader.vue` 已登录分支齿轮入口；`Settings.test.js` 21 用例；themeGuard 清单 +Settings.vue=26 项 |

## 3. 实现要点

### 3.1 变量体系（theme.css）

- `:root` **只增不改**（原 22 个变量一个不动），浅色模式像素级零变化；深色覆盖走 `html[data-theme="dark"]`。
- **5 个 accent 块，每块两段选择器**：`html[data-accent="x"], html.dark[data-accent="x"]`。这是深色下 Element 按钮不回默认蓝的关键——Element 自带的 `theme-chalk/dark/css-vars.css` 用 `html.dark`（特异度 0,1,1）覆盖 `--el-color-primary`，压过 `:root`（0,1,0）的覆盖；两段选择器把特异度提到 0,2,1 反压回去。每个 accent 块登记 10 个变量（`--yt-red` trio + 7 个 `--el-color-primary-*`），themeContract 逐块校验。
- **深色区域专用变量不参与主题切换**：`--yt-dark-bg / --yt-dark-elevated / --yt-dark-border / --yt-dark-text / --yt-dark-text-secondary / --yt-player-bg / --yt-dark-placeholder-end / --yt-dark-login-gradient-end` 等只在 `:root` 定义（值即深色区本色），供 AppHeader 页头、AdminLayout、播放器控制条等**永久深色区域**使用——它们不随 `data-theme` 变化，浅色模式下页头照旧是深色。
- 状态色（warn/info/danger/success）浅色/深色两套值，深色值对齐 Element dark 的 light-N 阶；`--yt-status-success-border` 是全文件唯一引用 Element token 的变量（`var(--el-color-success-light-7)`，手拍色值会深浅错）。
- 密度：`html[data-density="compact"]` 只改 `--yt-grid-min: 240px` / `--yt-grid-gap: 12px` 两个布局变量。

### 3.2 首屏预置（防白闪）

`index.html` head 里一段内联 IIFE，**早于 Vue 挂载**同步执行：读 `localStorage['appearance-settings']` → 白名单取值 → 写 `data-theme` / `data-accent` / `data-motion` / `data-density` 四个属性 + `dark` class。它和 `appearanceAttrs.js` 的 `computeHtmlAttrs` 必须逐条一致（枚举、默认值、「显式取值不跟随系统」的判定式），themeContract 有专门用例锁这个一致性——**改这里必须同步改那里**（脚本头有注释）。背景图无法同步预置（IndexedDB 异步），允许首帧后淡入。

### 3.3 两道闸门（themeGuard / themeContract）

- **themeGuard**：`CONVERTED_FILES` 必须等于 `collectVueFiles()`（完整性断言，T5 起）——新增 `.vue` 不进清单直接红；扫描范围 = `<style>` 全文的 `#hex` + `<template>` 的属性形式色（`fill|stroke|color|background="#hex"`），**不扫** `<script>`（弹幕色 props 默认值、数据表里的 hex 是合法的）和 `:style` JS 表达式；行尾 `/* theme-keep: <category> */` 只允许 `dark-region` / `brand` / `decor` 三类（全仓目前仅 2 处 decor）。失败输出带 `文件:行号: 原文 // 原因`。
- **themeContract**：纯文本解析 theme.css——`:root` 声明计数、深色块判定（接受 `html[data-theme="dark"]` 或任意 `html.dark[data-accent=…]` 块）、每个 accent 块必须登记满 10 个变量、RED accent 块 pin 死 10 个具体值、删除路径断言（预置脚本与 `computeHtmlAttrs` 一致性）。
- 两道闸门合计 60 用例（T9 后 themeGuard 34 + themeContract 26），是这一章真正的回归防线：每次颜色改动先红后绿，变异验证（故意改错一个变量）恰好打掉一条断言。

### 3.4 背景层与 IndexedDB

- 背景图是 Blob（最大 20MB），**存 IndexedDB 而非 localStorage**：localStorage 只有 ~5MB 且只能存字符串（base64 会再膨胀 33%）。库名 `appearance-bg`、store `images`、主键 `bg_<ts36>_<rand>`。
- 写入前压缩：等比缩到长边 ≤1920（只缩不放）→ OffscreenCanvas（兜底 `document.createElement('canvas')`) → JPEG q0.82。**先校验 size 再生成主键/碰库**，超限错误信息带「20MB」。
- 渲染：`AppBackground.vue` 在 `App.vue` 渲染一次（不是 AppLayout），登录/注册也有背景；`/admin/*` 不渲染（后台自带不透明侧栏页头，会打架）。`filter: blur(var(--bg-blur))` + `inset: calc(-1 * var(--bg-blur))` 外扩防边缘露白；dim 遮罩用 `var(--yt-bg-page)` 保证正文对比度；`pointer-events: none` + `z-index: -1`。
- 生命周期：每次换图先 `revokeObjectURL` 旧 URL（恰好一次）+ 卸载时释放；`loadSeq` 竞态护栏丢过期读取结果；IndexedDB 不可用/读取失败 → `console.warn` + 降级不渲染，所有 `.catch` 全链无 unhandled。
- 侧边栏优先级（详见 §3.5 前置约束）：**约束优先于偏好**——`<768` 恒完整栏（抽屉）、`768–1023` 恒迷你栏，这两条不能被用户偏好推翻；桌面 ≥1024 才看 `sidebarOverride ?? settings.layout.sidebar`（`auto` 时首页迷你）。`sidebarOverride` 只存会话内存（组件级 ref），**绝不写 localStorage**：刷新回偏好值、跨路由保持、偏好变更即重置。

### 3.5 弹幕豁免 :not 机制

减少动效规则是 `html[data-motion="reduce"] *:not(.danmaku-layer):not(.danmaku-layer *) { animation-duration: 0.001ms !important; ... }`。**为什么必须 `:not` 排除而不是覆盖**：`DanmakuLayer.vue` 把每条弹幕的时长写进内联 `style.animationDuration`（滚动 :69，top/bottom :75/:78），内联值无法从样式表恢复（`revert`/`revert-layer` 只能回 UA/用户层）——全局 `* { animation-duration: .001ms !important }` 会压过内联样式，弹幕瞬间播完并停在屏外，直到 setTimeout 把它移除，用户看到的是弹幕直接消失。只有让规则**不匹配**弹幕元素，内联时长才继续生效（减少动效开启时弹幕照常滚动，这是刻意的）。`themeMotion.test.js` 用 6 条文本断言锁住：规则存在、三属性齐全、`:not(.danmaku-layer)` 与 `:not(.danmaku-layer *)` 都在、规则体不得出现作用于 `.danmaku-layer` 的覆盖、无裸 `* {`。

## 4. 踩坑（现象 → 原因 → 对策）

### 4.1 Task 3：占位渐变终点被「等值映射」成深色变量

- **现象**：VideoCard 缩略图占位渐变 `linear-gradient(135deg, var(--yt-border), #d0d0d0)` 里，终点 `#d0d0d0` 被映射成 `var(--yt-text-muted)`（值 #909090）。浅色模式下占位图凭空变深 64 阶，违反本章「浅色零变化」的验收底线；而单测和两道闸门全绿（值合法、变量已登记）。
- **原因**：把「颜色替换」当成了「等值映射」。#d0d0d0 在这个渐变里的语义是「占位图深端的灰」，不是「次要文字」；`--yt-text-muted` 恰好同为灰但属于可切换变量，语义错位。
- **对策**：新增**不切换**变量 `--yt-dark-placeholder-end: #d0d0d0`，渐变改 `linear-gradient(135deg, var(--yt-border), var(--yt-dark-placeholder-end))`（提交 `9bff56e`）。教训：只有「深色区域专用」的色才配不切换变量；等值 ≠ 等义，逐条替换时先问「这个色在这是什么语义」。

### 4.2 Task 4：13 处 `--yt-dark-text` 误用与浅色对比度回退

- **现象**：复审发现 Home/Messages/Search/Notifications/VideoPlayer（非深色区段落）/Login/Register 共 13 处**普通浅色页面**的文字用了 `--yt-dark-text`。当时单测、闸门全绿——因为它值恰好是 #ffffff，浅色下画出来也是白的。
- **原因**：变量名编码的是「当前色值」（white），不是「使用场景」（深色区域上的字）。名字里带 dark 却用在浅色页面，是埋雷：将来任何人把 `--yt-dark-text` 改成真正的深色区专用值、或这些页面开始参与主题切换，白字就会落在白底上（浅色对比度回退），而且 git blame 都找不到「错」在哪。
- **对策**：新增语义变量 `--yt-text-on-dark`（同为 #ffffff），13 处全部改名（提交 `1e3a7c3`）；播放器真正深色区的 11 处 `--yt-dark-text` 保持不动。教训：**变量名要编码使用场景，不要编码当前色值**；同名不同义是隐性 bug，code review 时专查「名字和场景不符」的引用。
- **附带的浅色对比度回退**：T4 把 `.osb-pending` 的 #8a5300 归并到切换变量 #b26a00 等语义归并会造成浅色轻微变化。lead 裁定逐条过目，最终新增 `--yt-status-warn-fg-alt`、`--yt-osb-hidden-border/text` 等**保留原浅色值**的变量，浅色零变化才过关。

### 4.3 Task 6：缺 blur「本体」与 deep watch 闪烁

- **现象一**：`a420e3f` 实现了 blur 滑块的全部数据链路（`--bg-blur` 变量、外扩 inset），但**全树没有任何 `filter: blur()` / `backdrop-filter`**——代码注释还自称「模糊通过外扩 inset 实现」。拖模糊滑块只改变不可见的图层外扩量，图片/纯色/渐变均无可见变化；dim 遮罩正常，唯独「模糊」这半个标题功能缺失。
- **原因**：把「防边缘露白的外扩」当成了「模糊本身」。外扩只是 blur 的配套（blur 后边缘会露出透明，需外扩遮住），没有滤镜时外扩对纯色/渐变/图片均不可见。
- **对策**：`.app-bg` 补一行 `filter: blur(var(--bg-blur))`（`c735aad`，复审 I1 一行修复）。教训：实现「视觉功能」时先确认**效果本体**存在，别被自己的注释说服（注释说有 ≠ 真有）；jsdom 不执行 filter，测试只能断言字符串。
- **现象二**：`watch(() => settings.value.background, applyBackground, { deep: true })` 对整个 background 对象 deep 监听——图片模式下拖 blur/dim 滑块的**每一档**都会：revoke 旧 URL → 清空 `objectUrl`（img 消失）→ 重新 `loadBgImage` 读一次 IndexedDB → 新 URL（img 重现）。每档一次闪烁 + 一次 IDB 读。
- **原因**：blur/dim/gradient 是纯样式属性，不需要重载数据；deep watch 把它们和 `imageId` 混在一起。
- **对策**：watch 收窄为 `[() => background.value.type, () => background.value.imageId]`，blur/dim/gradient 走 computed 纯样式更新；测试断言「拖 blur 时 `loadBgImage` 仍只调 1 次、`revokeObjectURL` 未调、src 不变，同时 `--bg-blur`/`blur()`/`opacity` 已更新」。

### 4.4 并发 worktree 协作暂存（T4 修复轮 × T5）

- **现象**：T4 修复轮与 T5 在**同一个 worktree** 并行开发，双方都要改 `theme.css`（T5 要加 `--yt-admin-card-border` / `--yt-dark-login-gradient-end` 共 6 行，已落在工作区但属于另一个提交）。
- **原因**：`git add theme.css` 会把对方的 6 行一起暂存，提交就串了。
- **对策**：T4 提交时用「临时摘除法」——把对方的 6 行临时摘掉 → `git add theme.css` → 立即恢复现场（`Get-FileHash` 校验字节一致）。最终 `1e3a7c3` 里 theme.css 只有本修复的 +10 行，对方的 6 行由 T5 的 `19dcf5a` 承载。T5 反向用 `git apply --cached` 只暂存自己的 3 处插入。教训：并行任务共改一个文件时，**绝不能 `git add <整文件>` 或 `-A`**，要么 `git apply --cached` 精确暂存，要么临时摘除 + 哈希校验恢复。

## 5. 验证证据

### 5.1 各任务测试数字（来自各 task report 的真实记录）

| 任务 | 本任务用例 | 全量（该任务完成时） |
|---|---|---|
| T1 外观模型 | appearanceAttrs 21、useAppearance 22（2 个 R1 skip，T6 取消） | 修复轮 9 files / 121 passed \| 2 skipped，build 21.36s |
| T2 主题变量 | themeContract 26 | 10 files / 147 passed \| 2 skipped，build 24.49s |
| T3 共享组件 | themeGuard 12 | 11 files / 159 passed \| 2 skipped |
| T4 前台视图 | 两闸门 58 | 11 files / 179 passed \| 2 skipped |
| T5 管理后台 | 两闸门 58（含完整性断言） | 11 files / 179 passed \| 2 skipped，build 24.68s |
| T6 背景层 | appearanceBg 16 + AppBackground 14 + useAppearance 22 = 48；两闸门 59 | 14 files / 222 passed，build 16.58s |
| T7 侧边栏 | AppLayout 10 | 14 files / 218 passed，build 15.56s |
| T8 减少动效 | themeMotion 6；两闸门 59 | 15 files / 228 passed，build 20.91s |
| T9 设置页 | Settings 21；themeGuard 34 + themeContract 26 | 16 files / 250 passed，build 15.76s |

### 5.2 最终全量验收（verify.ps1，Task 10 实跑）

2026-12-20 实跑 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1`（Task 10，工作树 chapter-29-appearance-settings，HEAD `c96375f`）：

- 后端：31 个测试类，**`Tests run: 373, Failures: 0, Errors: 0, Skipped: 1`**（Skipped: 1 是 ch26 金标评测的门控用例，`AI_AUDIT_EVAL=true` 才跑，属正常；汇总行取自本次运行落盘的 surefire-reports，verify.ps1 用 `mvn -q` 不回显该行）。
- 前端：**`Test Files 16 passed (16)`**、**`Tests 250 passed (250)`**，Duration 27.92s；`vite build` ✓ built in 19.78s（1742 modules，Settings chunk 10.92 kB / gzip 3.93 kB）。
- 末行：**`ALL CHECKS PASSED`**，**EXIT=0**。（注：verify.ps1 的末行是 ASCII 的 `ALL CHECKS PASSED`，不是「验收全部通过 ✔」——GBK 控制台编不出 ✔，见 pitfalls 2.4。）

### 5.3 浏览器实测

由主控执行，结果待补录。

## 6. 已知限制与遗留

- **纯前端持久化的天然限制**：换浏览器/清缓存/换设备，偏好全部丢失（方案取舍时已接受；升级 B 的口子是 `useAppearance` 单文件）。
- **播放偏好内存态不共享**：`useDanmakuSettings` / `useVideoVolume` 每次调用各建一份内存态，同一标签页内设置页与播放器互不实时同步，靠 localStorage 持久化最终一致（刷新后一致）。这是既有 composable 的行为，本章未改。
- **IndexedDB 不可用时背景图降级**：隐私模式/配额不足时 `openBgDb` 统一报「IndexedDB 不可用」，背景图功能不可用，其余设置不受影响。
- **弹幕颜色清空回退白色**：`el-color-picker` 清空 emits `null`，`normalizeColor` 回退 `#ffffff`（既有行为，非本章引入）。
- **jsdom 无 canvas**：`compressImage` 的 DOM canvas 兜底路径无单测（环境限制），浏览器实测需覆盖背景图上传链路。
- **章节编号**：ch29 与私密视频章同号（见文首说明），后续章节编号从 ch30 继续。
