<template>
  <!-- 迷你侧边栏（首页 / 768–1023px 中等宽度）：仅图标，72px 宽 -->
  <aside v-if="mini" class="yt-sidebar-mini" aria-label="主导航">
    <nav class="sidebar-nav">
      <router-link
        v-for="item in visibleItems"
        :key="item.path"
        :to="item.path"
        class="mini-item"
        :class="{ active: isActive(item.path) }"
        :aria-current="isActive(item.path) ? 'page' : undefined"
        @click="$emit('navigate', item.path)"
      >
        <span class="yt-icon-wrapper">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path :d="item.icon" /></svg>
          <span v-if="badgeValue(item)" class="yt-badge">{{ badgeValue(item) }}</span>
        </span>
        <span class="mini-label">{{ item.label }}</span>
      </router-link>
    </nav>
  </aside>

  <!-- 完整侧边栏（其余页面 / 移动端抽屉）：图标 + 文字，240px 宽 -->
  <aside v-else class="yt-sidebar-full" aria-label="主导航">
    <nav class="sidebar-nav">
      <div v-for="group in visibleGroups" :key="group.title || 'main'" class="nav-section">
        <div v-if="group.title" class="nav-section-title">{{ group.title }}</div>
        <router-link
          v-for="item in group.items"
          :key="item.path"
          :to="item.path"
          class="nav-item"
          :class="{ active: isActive(item.path) }"
          :aria-current="isActive(item.path) ? 'page' : undefined"
          @click="$emit('navigate', item.path)"
        >
          <span class="yt-icon-wrapper">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path :d="item.icon" /></svg>
            <span v-if="badgeValue(item)" class="yt-badge">{{ badgeValue(item) }}</span>
          </span>
          <span class="nav-label">{{ item.label }}</span>
        </router-link>
      </div>
    </nav>

    <!-- 用户信息区域（贴底） -->
    <div class="sidebar-footer" v-if="userStore.isLoggedIn">
      <router-link class="user-info" :to="`/user/${userStore.userId}`" @click="$emit('navigate', `/user/${userStore.userId}`)">
        <el-avatar :size="24" :src="userStore.avatar || undefined" class="sidebar-avatar">
          {{ userStore.username.charAt(0).toUpperCase() }}
        </el-avatar>
        <span class="user-name">{{ userStore.username }}</span>
      </router-link>
      <button class="logout-item" @click="handleLogout">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path :d="ICONS.logout" /></svg>
        <span>退出登录</span>
      </button>
    </div>
  </aside>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'

defineProps({
  mini: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['navigate'])

const route = useRoute()
const userStore = useUserStore()
const wsStore = useWsStore()



// 导航项只有这一处定义：迷你栏与完整栏都从这里渲染，
// 新增入口只需往 NAV_GROUPS 里加一条（以前是 mini/full 两套模板各抄一遍）。
const ICONS = {
  home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z',
  search: 'M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z',
  messages: 'M20 2H4c-1.1 0-2 .9-2 2v18l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm0 14H6.17L4 18.17V4h16v12z',
  notifications: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z',
  upload: 'M14 13h-3v3H9v-3H6v-2h3V8h2v3h3v2zm-2-10C6.48 3 2 7.48 2 13s4.48 10 10 10 10-4.48 10-10S17.52 3 12 3zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z',
  logout: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z'
}

// auth: 仅登录后显示；badge: 角标数据源
const NAV_GROUPS = [
  {
    title: '',
    items: [
      { path: '/', label: '首页', icon: ICONS.home },
      { path: '/search', label: '搜索', icon: ICONS.search }
    ]
  },
  {
    title: '我的',
    items: [
      { path: '/upload', label: '投稿', icon: ICONS.upload, auth: true },
      { path: '/messages', label: '私信', icon: ICONS.messages, auth: true, badge: 'messages' },
      { path: '/notifications', label: '通知', icon: ICONS.notifications, auth: true, badge: 'notifications' }
    ]
  }
]

// 迷你栏取所有可见项的扁平列表
const visibleItems = computed(() =>
  NAV_GROUPS.flatMap(g => g.items).filter(i => !i.auth || userStore.isLoggedIn)
)

const visibleGroups = computed(() =>
  NAV_GROUPS.map(g => ({
    title: g.title,
    items: g.items.filter(i => !i.auth || userStore.isLoggedIn)
  })).filter(g => g.items.length)
)

function badgeValue(item) {
  if (!item.badge) return ''
  const n = item.badge === 'messages' ? wsStore.messagesUnread : wsStore.unreadCount
  if (!n || n <= 0) return ''
  return n > 99 ? '99+' : n
}

// 当前页高亮：'/' 走精确匹配，其余允许子路由（/user/:id 之类）
function isActive(path) {
  if (path === '/') return route.path === '/'
  return route.path === path || route.path.startsWith(path + '/')
}

onMounted(() => {
  // 私信未读数统一由 ws store 维护：这里只触发一次拉取，
  // 进入会话读完消息后由 Messages 页面调 refreshMessagesUnread() 清角标。
  wsStore.refreshMessagesUnread()
})

function handleLogout() {
  wsStore.disconnect()
  userStore.logout()
  ElMessage.success('已退出登录')
  // 走 navigate 事件：AppLayout 会把移动端抽屉一并关掉
  emit('navigate', '/')
}


</script>

<style scoped>
/* 迷你侧边栏 */
.yt-sidebar-mini {
  width: var(--yt-sidebar-mini-width, 72px);
  flex-shrink: 0;
  background: var(--yt-bg-surface);
  position: sticky;
  top: var(--yt-header-height, 56px);
  height: calc(100vh - var(--yt-header-height, 56px));
  height: calc(100dvh - var(--yt-header-height, 56px));
  padding: 8px 0;
  overflow-y: auto;
}
.sidebar-nav {
  flex: 1;
  min-height: 0;
  padding: 0 12px;
}
.yt-sidebar-mini .sidebar-nav {
  padding: 0;
}
.mini-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 16px 0;
  cursor: pointer;
  color: var(--yt-text-secondary);
  text-decoration: none;
  transition: background 0.2s;
  border-radius: 10px;
  margin: 0 4px;
}
.mini-item:hover {
  background: var(--yt-bg-surface-hover);
}
.mini-item.active {
  background: var(--yt-border);
}
.mini-label {
  font-size: 10px;
  margin-top: 4px;
  white-space: nowrap;
}

/* 完整侧边栏 */
.yt-sidebar-full {
  width: var(--yt-sidebar-width, 240px);
  flex-shrink: 0;
  background: var(--yt-bg-surface);
  position: sticky;
  top: var(--yt-header-height, 56px);
  height: calc(100vh - var(--yt-header-height, 56px));
  height: calc(100dvh - var(--yt-header-height, 56px));
  display: flex;
  flex-direction: column;
  padding: 12px 0;
}
/* 导航区自己滚，底部用户区固定在下方 */
.yt-sidebar-full .sidebar-nav {
  overflow-y: auto;
}
.nav-section {
  margin-bottom: 12px;
}
.nav-section-title {
  font-size: 16px;
  font-weight: 500;
  color: var(--yt-text-secondary);
  padding: 8px 12px;
}
.nav-item {
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 10px 12px;
  cursor: pointer;
  color: var(--yt-text-primary);
  text-decoration: none;
  border-radius: 10px;
  transition: background 0.2s;
  font-size: 14px;
}
.nav-item:hover {
  background: var(--yt-bg-surface-hover);
}
.nav-item.active {
  background: var(--yt-border);
  font-weight: 500;
}
.nav-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 侧边栏底部用户信息（flex 布局下 margin-top:auto 才生效） */
.sidebar-footer {
  flex-shrink: 0;
  margin-top: auto;
  padding: 12px;
  /* iPhone 底部 home 横条避让（viewport-fit=cover 后 env 才非零） */
  padding-bottom: calc(12px + env(safe-area-inset-bottom));
  border-top: 1px solid var(--yt-border);
}
.user-info {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 8px;
  border-radius: 8px;
  transition: background 0.2s;
  color: var(--yt-text-primary);
  text-decoration: none;
}
.user-info:hover {
  background: var(--yt-bg-surface-hover);
}
.sidebar-avatar {
  flex-shrink: 0;
}
.user-name {
  font-size: 14px;
  color: var(--yt-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.logout-item {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  margin-top: 4px;
  padding: 10px 12px;
  border: none;
  background: none;
  border-radius: 10px;
  color: var(--yt-text-primary);
  font-size: 14px;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.2s;
}
.logout-item:hover {
  background: var(--yt-bg-surface-hover);
}

/* 键盘焦点可见 */
.mini-item:focus-visible,
.nav-item:focus-visible,
.user-info:focus-visible,
.logout-item:focus-visible {
  outline: 2px solid var(--yt-focus-ring);
  outline-offset: -2px;
}

/* 移动端侧边栏抽屉适配 */
@media (max-width: 768px) {
  /* 移动端只会渲染完整栏（mini 恒为 false），抽屉固定 260px */
  .yt-sidebar-full {
    width: 260px;
  }
  /* 抽屉内容超一屏时给出滚动提示 */
  .yt-sidebar-full .sidebar-nav::-webkit-scrollbar {
    width: 6px;
  }
  .yt-sidebar-full .sidebar-nav::-webkit-scrollbar-thumb {
    background: #ccc; /* theme-keep: decor */
    border-radius: 3px;
  }
}
</style>
