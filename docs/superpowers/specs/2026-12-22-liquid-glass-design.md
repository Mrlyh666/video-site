# ch32 液态玻璃（浮层玻璃化）设计稿

日期：2026-12-22 ｜ 状态：已批准（用户选定"CSS 毛玻璃近似 + 只给浮层"方案）

## 1. 目标

给"浮在内容之上"的四类元素加液态玻璃质感（Apple Liquid Glass 的 Web 近似，A 档：backdrop-filter blur+saturate+高光描边），不改任何业务逻辑，不追求 WebGL 折射。

## 2. 范围（四个玻璃目标，全部"永远深色"区域）

| 元素 | 位置 | 现状 |
|---|---|---|
| 顶部 header | `frontend/src/components/AppHeader.vue:163` `.yt-header` | sticky、z-100、实色 `var(--yt-dark-bg)`（#0f0f0f，两主题同色） |
| 播放器控制条 | `frontend/src/views/VideoPlayer.vue:1461` `.video-controls` | 底部渐变 `linear-gradient(transparent, rgba(0,0,0,0.7))` |
| 弹幕设置面板 | `frontend/src/views/VideoPlayer.vue:1704` `.danmaku-settings-panel` | 实色 rgba(0,0,0,0.85) |
| 全屏弹幕输入条 | `frontend/src/views/VideoPlayer.vue:1741` `.danmaku-fullscreen-bar` | 实色 rgba(0,0,0,0.7) 圆角 pill |

**不上玻璃**（内容不从其下穿过或属于内容本身）：视频卡片网格、侧边栏（含移动端抽屉）、Messages 输入条、后台全部页面、el-dialog（v1 不动）、搜索展开态。

## 3. 技术方案

### 3.1 token（theme.css `:root` 尾部新增）

```css
--yt-glass-bg: rgba(15, 15, 15, 0.55);      /* 玻璃底色：四个目标都在深色区，两主题同值 */
--yt-glass-border: rgba(255, 255, 255, 0.12); /* 1px 内描边高光 */
--yt-glass-blur: 16px;
--yt-glass-saturate: 1.5;
```

### 3.2 契约测试登记（`frontend/src/utils/__tests__/themeContract.test.js`）

- `--yt-glass-bg` / `--yt-glass-border` 加入 `DARK_REGION_VARS`（永远深色，不要求深色块取值）
- `--yt-glass-blur` / `--yt-glass-saturate` 加入 `NON_COLOR_VARS`

### 3.3 渐进增强

所有玻璃样式包在 `@supports (backdrop-filter: blur(1px))` 里；不支持的浏览器保持现状实色，零回归。每处同时写 `-webkit-backdrop-filter`（iOS Safari）。

### 3.4 各元素处理

- **header**：`background` 换 `var(--yt-glass-bg)` + backdrop-filter。sticky 固定条，内容从下穿过。
- **video-controls**：渐变保留（保证底部文字对比度），backdrop-filter 用 `mask-image: linear-gradient(transparent, black)` 裁剪，避免渐变顶端出现硬边；控件隐藏时加 `visibility: hidden`（与 opacity 一起 transition），不在播放时白白合成。
- **两个面板**：背景 alpha 降到 0.55 + blur + 描边。

## 4. 性能红线

1. 播放器玻璃只在控件可见时合成（visibility hidden）。
2. header 玻璃必须实测首页滚动 FPS；肉眼可见掉帧 → header 回退实色，只保留播放器三处。
3. blur ≤ 16px；不加 `will-change`。

## 5. 无障碍 / 兼容

- 玻璃是静态模糊，无动画，`data-motion="reduce"` 无需豁免。
- iOS Safari：写 `-webkit-backdrop-filter`；我们只用 `blur()`，不碰 Safari 不支持的 `backdrop-filter: url()`。

## 6. 验收

- `npm run verify` 全绿（契约测试登记后必须过）。
- 两主题 + 5 accent 截图核对玻璃观感。
- 播放器 1080p 播放、控件展开，无明显掉帧。
- 首页滚动 FPS 实测。
- iOS 真机标注未实测。