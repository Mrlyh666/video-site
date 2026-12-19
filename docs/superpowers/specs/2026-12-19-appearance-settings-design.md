# 外观与偏好设置中心（ch29）设计稿

日期：2026-12-19
状态：待批准（已按 builder check 修订；字号缩放已定为不做；侧边栏默认状态已按用户决定纳入）

## 1. 意图与背景

用户要一个**自己长期使用**的前端设置页，用来定制外观（背景等），参考市面主流做法。
不是演示用的换肤开关，而是一个真能天天用的偏好中心。

已勘查的现状（决定了工作量与做法）：

| 事实 | 出处 | 影响 |
|---|---|---|
| 颜色已抽成 CSS 变量，但没有暗色分支 | `frontend/src/styles/theme.css:2-47` | 深色模式是"加一组变量 + 替换写死值"，不是重新设计 |
| 全项目 380 处十六进制颜色，60 种取值，前 8 种占 77% | 全部 `*.vue` 的 `<style>` | 主体是机械替换，但有语义陷阱（见 §4.3） |
| 路由守卫只放行 `meta.requiresAuth === false` 的页面，其余一律要求 token | `router/index.js:136-150` | 站点实际是"全站需登录"：游客只能看到登录/注册页，而这两页不渲染 AppHeader |
| `VideoPlayer.vue:1331` 用了 `var(--yt-hover-bg, #f2f2f2)`，该变量在 theme.css 里并不存在 | `views/VideoPlayer.vue` | 新变量集里要补 `--yt-hover-bg`，不能留着靠 fallback |
| `AppLayout.vue` 背景写死 `#f9f9f9` | `components/AppLayout.vue` | 背景图功能必须先改这里 |
| Element Plus 2.14.7 自带 `theme-chalk/dark/css-vars.css`，选择器是 `html.dark` | `node_modules/element-plus/theme-chalk/dark/css-vars.css` | 深色下 Element 组件可直接复用官方变量，无需自己写 |
| 没有任何 rem/em 字号，182 处 `font-size` 全是 px | 全部 `*.vue` | 字号缩放本轮不做（见 §7）；也说明不必为它引入 rem 改造 |
| `index.html` 没有任何主题预置脚本 | `frontend/index.html` | 首屏闪烁需要新增内联脚本 |
| 播放偏好已有两个 composable，各自独立 localStorage key、每次调用各建一份状态 | `composables/useDanmakuSettings.js:18`、`composables/useVideoVolume.js:13` | 设置页可以直接写同一 key，不需要改播放器 |
| `AppHeader.vue` 没有下拉菜单，头像直接跳个人主页 | `components/AppHeader.vue:70` | 设置入口要新增一个按钮 |
| 登录/注册/后台走独立布局（不套 AppLayout） | `App.vue:16-18` | 设置页应放在 AppLayout 内；后台是否跟随主题见 §4.8 |

## 2. 目标 / 非目标 / 反目标

**目标**
1. 全站（含播放页评论区、管理后台）支持浅色 / 深色 / 跟随系统
2. 主题色可切换（预设若干）
3. 页面背景可自定义：纯色 / 渐变预设 / 本机图片，配模糊度与遮罩透明度
4. 减少动效（弹幕滚动豁免，见 §4.7）
5. 播放与布局偏好集中到同一页（默认弹幕、默认音量、侧边栏默认状态、卡片密度）
6. 设置即时生效、刷新后保持；`/settings` 本身不要求登录（外观改坏时还能自救）

**非目标**
- 不做后端存储、不做跨设备同步（方案 A，见 §3）
- 不做背景图云端上传、不做付费装扮/主题商店
- 不做自定义 CSS / 任意颜色取色器（只给预设）

**反目标（做成这样算失败）**
- 切到深色后有浅色残块、文字看不清
- 刷新或切路由时闪一下白
- 背景图把正文对比度压到看不清
- 改设置要刷新页面才生效

## 3. 方案与取舍

| 方案 | 做法 | 取舍 | 结论 |
|---|---|---|---|
| **A（选定）** | 纯前端：设置存 localStorage，背景图存 IndexedDB；`<html>` 上挂 `data-theme` / `class="dark"` / `data-accent` | 零后端改动、游客可用、即时生效；换浏览器/清缓存设置丢失 | 采用 |
| B | A + 后端 `user_preferences` 表 | 多设备一致；多一张表、两个接口、一套本地与云端冲突合并规则；背景图还要走上传接口 | 不做，但结构留出升级口（见 §4.1） |
| C | 纯后端 | 游客无设置，体验割裂 | 排除 |

选 A 的理由：用户是单人长期使用，多设备同步收益低；A 的读写全部收在一个 composable 里，将来要升级 B 只改这一个文件。

## 4. 设计

### 4.1 设置模型

新增 `frontend/src/composables/useAppearance.js`，导出单例（模块级 state，所有调用方共享同一份）：

```js
DEFAULT_APPEARANCE = {
  theme: 'system',        // 'light' | 'dark' | 'system'
  accent: 'red',          // 'red' | 'blue' | 'pink' | 'green' | 'purple'
  reduceMotion: 'system', // 'system' | 'on' | 'off'
  background: {
    type: 'none',         // 'none' | 'solid' | 'gradient' | 'image'
    solid: '#f9f9f9',
    gradient: 'dawn',     // 预设名
    imageId: null,        // IndexedDB 主键
    blur: 8,              // 0~24 px
    dim: 0.55,            // 遮罩不透明度 0~0.9
    scope: 'all'          // 'all' | 'home'
  },
  layout: { sidebar: 'auto', density: 'comfortable' }  // sidebar: 'auto'|'expanded'|'mini'；density: 'comfortable'|'compact'
}
```

- 存储：localStorage key `appearance-settings`，JSON；读取失败/字段缺失回退默认值（沿用现有 composable 的容错写法）。
- 背景图：IndexedDB 库 `appearance-bg`，objectStore `images`，存 Blob（前端 canvas 压缩到最长边 1920、JPEG q=0.82）。不存 localStorage（5MB 上限）。
- 对外只暴露 `settings`、`update(path, value)`、`reset()`、`apply()`；将来接后端只改此文件。
- 播放偏好**不进**本模型：仍以既有的 `danmaku-settings` / `video-volume` 两个 key 为唯一来源。播放器每次改动都会写这两个 key，若在 `appearance-settings` 里再存一份副本，必然出现"播放器里改了、设置页显示旧值"，且反向同步无处可挂。设置页的"播放"分组直接调用 `useDanmakuSettings()` / `useVideoVolume()` 暴露的 `update` / `setVolume` / `toggleMute`，字段与播放器一致（含弹幕透明度/速度/密度/颜色），不改动这两个 composable 的实现，也不新增存储。

### 4.2 主题机制

- `<html>` 上同时挂三个钩子：`data-theme="light|dark"`（自用变量）、`class="dark"`（Element Plus 官方深色变量）、`data-accent="red|..."`。
- `theme.css` 新增 `html[data-theme="dark"] { ... }` 一组 `--yt-*` 深色值；`main.js` 引入 `element-plus/theme-chalk/dark/css-vars.css`。
- **优先级陷阱**：Element 的深色文件用 `html.dark`（特异度 0,1,1），高于现有 `:root`（0,1,0）里的 `--el-color-primary: #FF0000` 覆盖。必须把主题色覆盖改写成 `:root, html.dark`（或在 `html.dark` 下再声明一遍），否则深色模式下 Element 按钮会变成默认蓝。主题色同理要按 accent 覆盖 light-3/5/7/8/9 与 dark-2。
- `theme: 'system'` 时监听 `matchMedia('(prefers-color-scheme: dark)')` 的 change 事件实时切换。
- **防首屏闪烁**：`index.html` 的 `<head>` 内联一段同步脚本，读 `appearance-settings` 算出实际主题并写 `<html>` 属性，早于 Vue 挂载。背景图无法同步预置（IndexedDB 异步），允许背景在首帧后淡入。

### 4.3 颜色语义替换（关键风险点）

前 8 个高频值**不能按字面批量替换**，因为同一个值在不同上下文里语义相反：

| 值 | 出现 | 陷阱 |
|---|---|---|
| `#0f0f0f` | 84（color 64 / background 9 / border-color 8） | 浅色下是"正文色"，但在 `AppHeader.vue:162`、`AdminLayout.vue:80,139` 里是**深色页头的背景**，本就该保持深色 |
| `#fff` | 72（color 38 / background 29） | 浅色下是"卡片底"，但在深色页头里是"白字"，不能变 |
| `#606060` | 58（全是 color） | 一律 → `--yt-text-secondary` |
| `#e5e5e5` | 33（background 6 + border） | 需区分 border 与 background |

做法：逐文件、逐条按**语义**替换成对应变量（`--yt-text-primary` / `--yt-bg-surface` / `--yt-border` / `--yt-bg-surface-hover` / `--yt-text-muted`），保留"本就属于深色区域"的写法不动。深色区域（`AppHeader`、`AdminLayout` 侧栏、播放器黑底）显式标注，不参与主题切换。

新增变量：`--yt-text-muted`（对应 `#909090`）、`--yt-bg-inset`（对应 `#f5f5f5`/`#fafafa`）、`--yt-hover-bg`（`VideoPlayer.vue:1331` 已在引用，theme.css 里目前没有这个变量）。

状态色（警告黄 `#fff7e6`、信息蓝 `#f0f5ff`、危险红 `#fdecec`、成功绿 `#f0f9eb`，共约 30 处）做成成对的 `--yt-status-*-bg` / `--yt-status-*-fg` / `--yt-status-*-border`，深色下换一组深底亮字值。

### 4.4 背景层

- `AppLayout.vue` 根节点背景改为 `transparent` + 变量 `--yt-bg-page`；新增一个 `position: fixed; inset: 0; z-index: -1` 的背景层组件（`components/AppBackground.vue`），在 **`App.vue`** 里渲染一次（不是 `AppLayout`），这样登录/注册这类独立布局页也有背景。`/admin/*` 不渲染：后台是自带不透明侧栏与页头的独立布局，背景图会与之打架。
- 三种类型：`none`（纯 `--yt-bg-page`）/ `solid` / `gradient`（5 个预设渐变）/ `image`（IndexedDB 取 Blob → `URL.createObjectURL`，`object-fit: cover`）。
- 模糊：`filter: blur(Npx)`，为避免边缘露白，背景层比视口四周各外扩 `blur` 值。
- 遮罩：背景层上叠一层 `background: rgba(bg, dim)`，颜色取当前主题的页面底色，保证正文对比度。
- `scope: 'home'` 时仅在 `/` 生效，其他路由退回纯色。
- 背景层不拦截事件（`pointer-events: none`）；切换图片时释放旧 objectURL。

### 4.5 侧边栏默认状态与汉堡按钮

现状（`AppLayout.vue:35-37`）是纯派生值，没有存储：

```js
const miniSidebar = computed(
  () => !isMobile.value && (route.path === '/' || viewportWidth.value < 1024)
)
```

三条约束（注释里写明了原因，不能推翻）：

1. 移动端（<768）恒为完整栏——抽屉若在首页是图标版、搜索页是图文版，同一个抽屉会有两套样式。
2. 768–1023 恒为迷你栏——240px 完整栏会把内容区压到只剩 1–2 列卡片。
3. 首页默认迷你栏——完整栏会把 `Home.vue:430` 的 `minmax(280px, 1fr)` 网格从 4 列挤成 2 列。

**做法（用户 2026-12-19 决定）**：`layout.sidebar` 取 `auto | expanded | mini`，`auto` 完全复刻现有派生规则（默认，保持现状不变）。

- 生效范围：仅 `viewportWidth >= 1024` 的桌面端。移动端恒完整栏、768–1023 恒迷你栏，这两条**优先于偏好**（约束 1、2 不可推翻）。
- `expanded` / `mini` 生效时**忽略 `route.path`**，即首页也可以是完整栏（约束 3 让位给用户显式偏好）。
- **汉堡按钮改为真正的展开/收起**（桌面端）。现状 `toggleSidebar()`（`AppLayout.vue:65-71`）在非迷你态时是 `router.push('/')`——那是因为"首页是唯一迷你栏页面"，展开等价于回首页。有了偏好之后这个等价关系不成立，必须改成切换侧边栏形态。
  - 切换只改当前会话的临时状态，**不写回 `appearance-settings`**；刷新后回到偏好值。
  - 移动端行为不变：仍然是开/关抽屉。
  - 临时状态要跨路由保持（现在 `miniSidebar` 是 computed，切路由会重算；改完后要 `ref` + `watch` 偏好变化时重置）。
- 设置页改动 `layout.sidebar` 后立即生效（重置临时状态）。
- 副作用（需在验收里确认）：`expanded` 下首页网格列数会减少；侧边栏宽度本身仍由 `--yt-sidebar-width` / `--yt-sidebar-mini-width`（`theme.css:36-37`）决定，不随偏好变。

### 4.6 主题色

`data-accent` 决定一组值，覆盖 `--yt-red` / `--yt-red-hover` / `--yt-red-light` 与 `--el-color-primary` 系列。
写死的主题色一并替换：`#ff0000`（19 处）、`#fb7299`（3 处，B 站粉）、`#00aeec`（1 处）、`#065fd4` / `#3ea6ff`（链接蓝）。
Logo SVG 里的 `fill="#FF0000"`（`AppHeader.vue:13`、`Login.vue:7`、`Register.vue:7`）改用 `currentColor` + CSS 变量。

### 4.7 减少动效

`reduceMotion: 'on' | 'off' | 'system'` → `html[data-motion="reduce"]`；CSS 里对该属性下关闭装饰性 transition/animation，**但必须豁免弹幕滚动**：`DanmakuLayer.vue:69` 用内联 `style.animationDuration` 驱动滚动，`DanmakuLayer.vue:94-99` 的移除靠 `setTimeout`；全局 `* { animation-duration: .001ms !important }` 会压过内联样式，弹幕会瞬间播完并停在屏外直到被移除。豁免选择器需比特异度 `*` 高（按 `.danmaku-layer` 及其子元素写规则，并让其 `animation-duration` 保持内联值）。同理 `Home.vue:483` 的 `shuffle-spin ... infinite` 属于装饰性加载动画，可以停。`system` 时跟随 `prefers-reduced-motion`。

### 4.8 覆盖范围（全站）

| 区域 | 处理 |
|---|---|
| 首页 / 搜索 / 个人主页 / 合集 / 消息 / 通知 / 上传 / 登录 / 注册 / 新增设置页 | 全量适配 |
| 播放页 `VideoPlayer.vue`（98 处） | 播放器黑底区不动；下方评论、简介、推荐区适配；页面内 Element 弹窗（弹幕设置、收藏夹）跟随 `html.dark` |
| 管理后台（`AdminLayout` + 5 个页面） | 侧栏本就深色，保持；内容区 `#f0f0f0`（`AdminLayout.vue:73`）与表格/弹窗适配 |
| 共享组件 `VideoCard` / `AppSidebar` / `AppHeader` / `DanmakuLayer` | 全量适配 |

### 4.9 设置页与入口

- 新增路由 `/settings`（`router/index.js`），`meta.requiresAuth: false`（未登录也能改外观），渲染在 AppLayout 内。
- 页面 `views/Settings.vue`：左侧分组导航（外观 / 背景 / 播放 / 布局），右侧表单；移动端改为顶部横向滚动 tabs。每个分组底部有"恢复默认"。分组里不出现字号缩放控件（§7）。"布局"分组里侧边栏给三选一（自动 / 始终展开 / 始终收起），并注明窄窗口与移动端不受影响。
- 入口：`AppHeader.vue` 右侧新增齿轮图标按钮（在通知铃铛旁），点击 `navigate('/settings')`。由于站点全站需登录（`router/index.js:136-150` 只放行 `meta.requiresAuth === false`），游客看不到 AppHeader，游客只能直接访问 `/settings` URL（该路由保留 `meta.requiresAuth: false`）；不在登录/注册页另加入口。
- 设置页自身必须在两种主题下都可读（它是深色适配的验收样板）。

## 5. 留给实现者

- 变量具体色值（深色一套）由实现者按 YouTube Dark 取色，保持与现有 `--yt-bg #0f0f0f` / `--yt-bg-elevated #212121` 一致。
- 渐变预设的具体配色与命名。
- 背景图压缩的具体参数与失败回退提示文案。
- 设置页的细节排版（Element Plus 表单组件即可）。
- 单元测试范围：`useAppearance` 的读写/容错/默认值合并、主题解析（system→实际）、`reset()`；背景图 IndexedDB 读写用假实现验证。

## 6. 验收

1. `cd frontend && npm run verify` 通过（测试 + 构建）。
2. 浏览器实测：浅/深/跟随系统三态逐页切换无浅色残块；刷新后保持；首屏无白闪。
3. 背景图：选图 → 生效 → 模糊/遮罩滑块有效 → 刷新后仍在 → 换图后旧图释放；`scope: home` 仅首页生效。
4. 播放偏好：设置页改弹幕/音量 → 打开播放页生效；反过来在播放器里改音量 → 重开设置页显示新值（单一来源，无副本）。
5. 失败路径：localStorage 被写坏、IndexedDB 不可用、超大图片（>20MB）各有明确提示或回退，不白屏。
6. 移动端 430 宽：设置页可用、背景层正常、无横向溢出。
7. 侧边栏：偏好三态在 1280 宽下逐一验证（`auto` 与改动前一致 / `expanded` 首页完整栏 / `mini` 搜索页图标栏）；汉堡按钮能展开收起且不跳路由、刷新后回到偏好值；768–1023 与 <768 下偏好不生效（仍分别是迷你栏、抽屉）；切换路由时形态不被重置。
8. 实测产生的背景图与设置数据在汇报前清理。

## 7. 本轮不做（明确排除）

- **字号缩放**（用户 2026-12-19 决定不做）。全部 182 处 `font-size` 是 px、无 rem，改根字号无效，只能用 `html { zoom }`；而 zoom 会连 `vh` 派生的布局一起缩放，这些布局是承重的：`AppSidebar.vue:164,208` 与 `Messages.vue:511` 的 `height: calc(100vh - var(--yt-header-height))`、`AdminLayout.vue:86` 的 `100vh`、`AppLayout.vue:99,138` 的 `min-height/calc`，以及固定定位元素（`Home.vue:449` 悬浮按钮、`AppLayout.vue:120,135` 移动端抽屉与遮罩、`VideoPlayer.vue:1741` 全屏弹幕条）。放大后侧栏与消息面板会比视口更高而出现内部滚动条，固定元素偏离锚点，430px 窄屏"无横向溢出"的验收有风险。模型里不留 `fontScale` 字段，设置页也不出现该控件。需要放大时用浏览器自带缩放。
- **播放自动下一集**：播放器没有任何"下一个"逻辑（`VideoPlayer.vue` 无 next 处理，仅有 `PLAYBACK_RATES` :1188-1192），合集页也只是详情页。这个开关现在会是死开关，做成真功能等于新增播放器连播，属于另一件事。
