# iOS 自签 App（个人真机使用）

> 目标：**不上架、不公开**，只给自己 iPhone 安装一个原生 App 外壳（Capacitor + WKWebView）。
> App 不打包业务前端，启动时加载远程 Docker 站点（`http://100.90.173.118:8080` 等），因此**改前端/后端无需重装 App**。

## 结构

| 路径 | 作用 |
|---|---|
| `frontend/capacitor-shell/` | 本地启动页：自动探测 / 手动填写服务器地址，再跳转到远程站点 |
| `frontend/capacitor.config.json` | Capacitor 配置（`appId: com.mrlyh.videosite`、`webDir: capacitor-shell`、`allowNavigation: ['*']`） |
| `frontend/ios/` | 生成的 Xcode 工程（已改好 `Info.plist`：ATS、本地网络、相册权限；已换图标/启动图） |
| `.github/workflows/ios-build.yml` | GitHub Actions macOS 云构建，产出未签名 `.ipa` |

## 服务器地址（自动 / 手动）

启动页 `frontend/capacitor-shell/index.html` 顶部有默认配置：

```js
var DEFAULT_MANUAL = 'http://100.90.173.118:8080' // Tailscale IP
var AUTO_CANDIDATES = [
  'http://100.90.173.118:8080',               // Tailscale IP（推荐）
  'http://192.168.1.101:8080',                // 家里局域网
  'http://dsh-server.tailacfa11.ts.net:8080'  // Tailscale MagicDNS
]
```

- **自动探测**（默认）：启动时按顺序探测候选地址，使用第一个能连上的（先 fetch `/api/health`，失败再用 `/ws` WebSocket 握手兜底），探测失败弹出设置页。
- **手动填写**：设置页输入完整服务器地址（`http://` / `https://`）。
- **App 内入口**：登录页「服务器设置」、设置页 → App →「修改服务器地址」，会回到启动页的设置界面。
- 配置保存在 App 本地（`localStorage` 的 `vs_server_mode` / `vs_server_url`），重启保留；设置页「恢复默认设置」可重置。

> 出门使用需在 iPhone 上打开 Tailscale（服务器地址用 `100.90.173.118`）；在家连 Wi-Fi 时局域网地址也可达。

## 构建未签名 IPA（无 Mac）

1. 把仓库推到 GitHub（`github` remote）
2. 打开仓库 **Actions → Build iOS unsigned IPA → Run workflow**
3. 等 macOS runner 构建完（首次约 5–10 分钟），在 run 页面下载 `VideoSite-unsigned-ipa` artifact，解压得到 `VideoSite-unsigned.ipa`

也可以在本地有 Mac 的机器上直接：

```bash
cd frontend
npm ci
npx cap sync ios
open ios/App/App.xcworkspace   # Xcode 选自己的 Apple ID Team，连接 iPhone 后 Run
```

## 用免费 Apple ID 签名安装（Windows）

1. 安装 [Sideloadly](https://sideloadly.io/)（或 AltStore），Windows 需装 Apple Mobile Device 驱动（iTunes 组件）
2. iPhone 用数据线连电脑，Sideloadly 里选择 `VideoSite-unsigned.ipa`、填入自己的 Apple ID → Start 签名安装
3. iPhone「设置 → 隐私与安全性 → 开发者模式」开启并重启
4. 「设置 → 通用 → VPN与设备管理」信任你的 Apple ID 证书
5. 首次打开 App 弹「本地网络」权限 → 允许；选视频上传时弹「相册」权限 → 允许

## 注意

- **免费 Apple ID 签名 7 天过期**：过期后重签（AltStore + 同 Wi-Fi 的 AltServer 可自动续签；重签覆盖安装数据一般保留）
- 免费签名不支持 Push Notifications（APNs），后台收不到通知；WebSocket 前台正常
- 切到后台时 WebView 挂起：上传会暂停，回到前台靠断点续传继续；上传时保持 App 前台
- iPhone 相机的 HEVC/`.mov` 视频后端 JCodec 可能无法生成缩略图/时长：相机 → 格式选「最兼容」（H.264）
- `Info.plist` 中 `NSAllowsArbitraryLoads=true` 是为了允许 http 局域网/Tailscale 地址，仅自签自用可接受
- 更新前端/服务器地址列表后，只需重新构建并部署到 ARM 主机；App 端无需重装（改启动页/原生配置才需要重新打包）
