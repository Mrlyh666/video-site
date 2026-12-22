# ch32 液态玻璃（header / 播放器控制条 / 弹幕面板）

> 目标：把浮在内容之上的深色浮层（页头、播放器控制条、全屏弹幕条、弹幕设置面板）从实色改成**实时高斯模糊**（backdrop-filter），视觉上更接近 YouTube 2025 的玻璃拟态。
> 定位：纯 CSS 章节，不动任何业务逻辑与接口；唯一的行为变化是控制条隐藏时顺带 `visibility: hidden`，停止无谓的 GPU 合成。
> 一句话原则：**`@supports (backdrop-filter: blur(1px))` 包住一切玻璃规则**——Safari 用 `-webkit-` 前缀；不支持的浏览器（旧 Firefox/秋季内核 Edge 之外的老浏览器）自动回落到原有实色，一行 JS 都不用写。

## 1. 设计决定（和 spec 的偏差）

| 项 | spec 原案 | 实际实现 | 为什么改 |
|---|---|---|---|
| token 文件 | 新建 `styles/glass.css` | 直接放进 `styles/theme.css` 的 `:root`（+6 行） | 玻璃 token 是主题变量体系的一员，分文件反而要多一次 import；themeContract 测试正好统一管辖 |
| 玻璃范围 | header/控制条/面板/全屏条四处 | 同四处，全部 `@supports` 包裹 | 不变的点：颜色只用一次、深浅主题同值（浮层永远是深色玻璃） |
| 控制条隐藏 | 仅 opacity 过渡 | opacity + `visibility` 一起过渡 | 玻璃层常驻合成很耗 GPU；隐藏时 `visibility:hidden` 让浏览器停止合成。显示时立即可见（visibility 与 opacity 同步过渡，无延迟） |

## 2. 改动清单

| 文件 | 改了什么 |
|---|---|
| `frontend/src/styles/theme.css:125-129` | 4 个玻璃 token：`--yt-glass-bg: rgba(15,15,15,0.55)`、`--yt-glass-border: rgba(255,255,255,0.12)`、`--yt-glass-blur: 16px`、`--yt-glass-saturate: 1.5` |
| `frontend/src/utils/__tests__/themeContract.test.js` | token 登记（bg/border 进 DARK_REGION_VARS，blur/saturate 进 NON_COLOR_VARS）+ 新测试「玻璃 token 在 :root 有定义且取值固定」——防止后人误改玻璃观感而不自知 |
| `frontend/src/components/AppHeader.vue:356-365` | sticky 页头玻璃化：`background: var(--yt-glass-bg)` + `backdrop-filter: blur(16px) saturate(1.5)` + `box-shadow: inset 0 -1px 0 var(--yt-glass-border)`（底部 1px 高光描边，玻璃厚度的视觉暗示） |
| `frontend/src/views/VideoPlayer.vue:1471-1502` | 控制条：visibility 过渡（见上表）；玻璃只作用于 `::before` 背景层（`inset:0; z-index:-1`），按钮/进度条不受模糊影响；`mask-image: linear-gradient(transparent, black)` 让模糊度随渐变淡出，玻璃顶端无硬边 |
| `frontend/src/views/VideoPlayer.vue:1735-1760` | 弹幕设置面板玻璃化（保留原投影）；全屏弹幕条玻璃化 |

## 3. 关键实现点

- **玻璃只上背景层**：控制条原来就是 `linear-gradient(transparent, rgba(0,0,0,.7))`，直接在整条上加 backdrop-filter 会把按钮背后的文字也一起糊掉。`::before` 铺满整条（`inset:0`）承担模糊，内容 `z-index` 在其上，按钮和进度条保持锐利。
- **mask 解决硬边**：backdrop-filter 的区域边缘是一条肉眼可见的直线。用 `mask-image: linear-gradient(transparent, black)` 让模糊强度沿原渐变方向淡入，玻璃区域顶端自然融入画面。
- **性能**：`box-shadow: inset` 代替 `border`（不触发 layout）；玻璃区域不叠加 `border-radius`（header 是全宽矩形，圆角会露出四角内容）；滚动/播放实测满帧（见下）。
- **降级**：所有玻璃规则都在 `@supports (backdrop-filter: blur(1px))` 内，原实色样式原样保留在supports 外——旧浏览器零差异。

## 4. 验收（2026-12-22 实测）

- 单测：前端 263 passed（含新的玻璃 token 契约测试）；后端 mvn test 全绿；`scripts/verify.ps1` ALL CHECKS PASSED（SCRIPT_OK，脚本未 throw）。
- 无头 Chrome（puppeteer-core + 系统 Chrome 1440×900 与 430×812）跑全流程：
  - header：`supports-backdrop: true`、`backdropFilter: blur(16px) saturate(1.5)`、`background: rgba(15,15,15,0.55)`；
  - 控制条：初始 `visibility:hidden` → hover `visible` → mouseleave `hidden`；渐变保留；`::before` 的 backdrop 与 mask 均按预期；
  - 弹幕面板/全屏条：backdrop 同 token，背景 0.55；
  - 播放 FPS：1080p 视频播放中 rAF 计数 120fps（满帧，无合成惩罚）；首页滚动 FPS 121（满帧）；
  - 移动端（430 宽）：轻点画面 → `controls-visible` + visible；再点 → 收起；
  - `prefers-reduce-motion: reduce` 设置后无报错。
- 像素统计（canvas 读截图）：header 区域在浅色主题 stddev=52.1 / 深色 37.3（内容透出＝玻璃生效；实色应≈0）；控制条区 30.2；弹幕面板区 80.2。
- 已知残留 404：favicon（dev 常态）+ 3 个服务器上本就不存在的死缩略图——与本章改动无关。

## 5. 踩坑

- **PS5.1 的 `2>&1` 假 exit 1**：`powershell -File scripts\verify.ps1 2>&1 | Select-String ...` 在脚本通过时也可能报 exit 1——vite 的 chunk 大小警告写 stderr，被 2>&1 合并成错误记录。脚本内部 `Invoke-Checked` 非零即 throw，所以用 `try { & verify.ps1 } catch { ... }` 捕获是否 throw 才是可靠信号（本次 SCRIPT_OK）。
- **无头测试的登录墙**：ch29 之后页面有登录墙，puppeteer 必须 `localStorage.setItem('token', ...)` 后再 `page.goto`，且 goto 会重新加载、token 要在目标域的页面上设置（先 goto /login 再 set 再 goto 目标页）。
- **测试视频**：本地 `backend/uploads/videos` 默认是空的，播放器测试需要从服务器拉一个真实 mp4（含缩略图放到 `uploads/videos/thumbnails/`，注意 WebConfig 把 `/thumbnails/**` 映射到 `upload-path` 下的 `thumbnails` 子目录，不是 `uploads/thumbnails`）。
