# YouTube 风格前端改造记录

## 2026-10-30

### 背景
前端原本是 B站风格（粉色 #fb7299 主题），用户要求改为 YouTube 风格。同时安装了 frontend-design 插件（claude-plugins-official 市场，v1.1.1）提供设计指导原则。

### 插件安装
```bash
claude plugin marketplace add anthropics/skills
claude plugin install frontend-design
```
插件提供 SKILL.md，核心原则：以主题内容为基础做设计、排版承载个性、视觉结构即信息、克制使用动效、先规划再构建、边做边自我审视。

### 关键改动

#### 1. 全局主题（src/styles/theme.css）
- 定义 CSS 变量：`--yt-red`(#FF0000)、`--yt-bg`(#0f0f0f)、`--yt-text-primary`(#0f0f0f) 等
- 覆盖 Element Plus 主色：`--el-color-primary: #FF0000`，一次性统一所有 `type="primary"` 按钮
- 在 main.js 中引入

#### 2. 新建 AppHeader.vue（YouTube 黑色顶栏）
- 黑色背景 #0f0f0f，白色文字
- YouTube Logo（红色播放按钮 + "视频站"）
- 圆角搜索框（黑底输入 + 灰色搜索按钮，聚焦时蓝色边框）
- 右侧：投稿按钮、通知铃铛（el-badge）、用户头像、退出
- 未登录：登录文字按钮 + 注册胶囊按钮
- 搜索框与路由参数同步（搜索页时显示当前关键词）

#### 3. 新建 AppSidebar.vue（左侧导航栏）
- 迷你模式（首页）：72px 宽，仅图标 + 小标签
- 完整模式（其他页）：240px 宽，图标 + 文字
- 导航项：首页、搜索、投稿、私信、通知
- 底部用户信息区域（头像 + 用户名）

#### 4. 新建 AppLayout.vue（布局框架）
- 包裹 AppHeader + AppSidebar + 内容区
- 首页用迷你侧边栏，其他页用完整侧边栏
- onMounted 统一连接 WebSocket（替代各页面分别连接）

#### 5. 更新 App.vue
- 登录/注册页独立显示（不套布局）
- 其他页面统一用 AppLayout 包裹

#### 6. 改造 VideoCard.vue（YouTube 风格卡片）
- 16:9 缩略图 + 圆角
- 信息区域横向布局：频道头像(36px) + 标题(2行截断) + 频道名 + 播放量·时间
- hover 时 scale(1.02)
- 搜索高亮改为红色 #FF0000

#### 7. 页面改造
- **Home.vue**：移除重复 header，内容区用 CSS Grid 响应式布局 `repeat(auto-fill, minmax(280px, 1fr))`
- **Search.vue**：移除重复 header，YouTube 风格结果卡片
- **Notifications.vue**：移除重复 header，通知卡片圆角 + 未读红点
- **VideoPlayer.vue**：互动按钮改为 YouTube 药丸按钮，相关推荐侧栏缩略图放大，评论用户名改深色
- **UserProfile.vue**：banner 渐变改为红色系，Tab 下划线改黑色，视频网格改 CSS Grid
- **Messages.vue**：消息气泡改 YouTube 风格（自己消息黑底白字右对齐，对方白底黑字左对齐），未读徽标改红色
- **Upload.vue**：卡片圆角 + 间距调整
- **Login/Register.vue**：白底居中卡片 + YouTube Logo + 红色按钮，移除 el-card header

### 颜色映射（B站 → YouTube）
| 用途 | 原 B站 | YouTube |
|------|--------|---------|
| 主色 | #fb7299 (粉) | #FF0000 (红) |
| 顶栏背景 | #fff (白) | #0f0f0f (黑) |
| 文字主色 | #18191c | #0f0f0f |
| 文字次要 | #9499a0 | #606060 |
| 边框 | #e3e5e7 | #e5e5e5 |
| 页面背景 | #f4f5f7 | #f9f9f9 |
| 浅色底 | #fff0f3 (浅粉) | #f2f2f2 (浅灰) |

### 验证
- 前端构建：`npm run build` → ✓ built in 15.40s，无错误
- 开发服务器：Vite v5.4.21 ready in 1145ms，端口 3001
- 后端：健康检查 /api/health → 200
