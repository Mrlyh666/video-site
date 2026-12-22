<template>
  <header class="yt-header" @keydown.esc="collapseSearch">
    <div class="header-left">
      <!-- 汉堡菜单按钮 - 控制侧边栏展开/收起 -->
      <button class="yt-icon-btn" @click="$emit('toggle-sidebar')" aria-label="菜单">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
          <path d="M21 6H3V5h18v1zm0 5H3v1h18v-1zm0 6H3v1h18v-1z"/>
        </svg>
      </button>
      <!-- YouTube Logo -->
      <div class="yt-logo" @click="$emit('navigate', '/')">
        <svg class="logo-icon" width="28" height="20" viewBox="0 0 28 20" fill="none">
          <rect width="28" height="20" rx="5" fill="currentColor"/>
          <path d="M11 6L18 10L11 14V6z" style="fill: var(--yt-dark-text)"/>
        </svg>
        <span class="logo-text">视频站</span>
      </div>
    </div>

    <!-- 搜索栏 - YouTube 风格圆角搜索框（≤400px 时收成一个图标，点开覆盖 header） -->
    <div class="header-center" :class="{ 'is-expanded': searchExpanded }">
      <button class="yt-icon-btn search-toggle" @click="expandSearch" aria-label="搜索">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor">
          <path d="M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z"/>
        </svg>
      </button>
      <div class="yt-search-container">
        <input
          ref="searchInput"
          v-model="searchQuery"
          type="text"
          class="yt-search-input"
          placeholder="搜索"
          maxlength="100"
          @keyup.enter="handleSearch"
        />
        <button class="yt-search-btn" @click="handleSearch" aria-label="搜索">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor">
            <path d="M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z"/>
          </svg>
        </button>
        <button class="yt-icon-btn search-close" @click="collapseSearch" aria-label="关闭搜索">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
            <path d="M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"/>
          </svg>
        </button>
      </div>
    </div>

    <!-- 右侧操作区 -->
    <div class="header-right">
      <template v-if="userStore.isLoggedIn">
        <!-- 创建/投稿按钮 -->
        <button class="yt-icon-btn create-btn" @click="$emit('navigate', '/upload')" aria-label="投稿">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
            <path d="M14 13h-3v3H9v-3H6v-2h3V8h2v3h3v2zm-2-10C6.48 3 2 7.48 2 13s4.48 10 10 10 10-4.48 10-10S17.52 3 12 3zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z"/>
          </svg>
          <span class="create-text">投稿</span>
        </button>
        <!-- 通知铃铛 -->
        <button class="yt-icon-btn notif-btn" @click="$emit('navigate', '/notifications')" aria-label="通知">
          <span class="yt-icon-wrapper">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
              <path d="M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"/>
            </svg>
            <span v-if="wsStore.unreadCount > 0" class="yt-badge">{{ wsStore.unreadCount > 99 ? '99+' : wsStore.unreadCount }}</span>
          </span>
        </button>
        <!-- 设置入口 -->
        <button class="yt-icon-btn settings-btn" @click="$emit('navigate', '/settings')" aria-label="设置">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
            <path d="M19.14 12.94c.04-.3.06-.61.06-.94s-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z"/>
          </svg>
        </button>
        <!-- 用户头像 -->
        <el-avatar :size="32" :src="userStore.avatar || undefined" class="yt-avatar" @click="$emit('navigate', `/user/${userStore.userId}`)">
          {{ userStore.username.charAt(0).toUpperCase() }}
        </el-avatar>
        <!-- 退出按钮 -->
        <button class="yt-icon-btn logout-btn" @click="handleLogout" aria-label="退出">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
            <path d="M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z"/>
          </svg>
        </button>
      </template>
      <template v-else>
        <button class="yt-text-btn" @click="$emit('navigate', '/login')">登录</button>
        <button class="yt-pill-btn" @click="$emit('navigate', '/register')">注册</button>
      </template>
    </div>
  </header>
</template>

<script setup>
import { ref, watch, nextTick, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'
import request from '../api/request'

defineEmits(['toggle-sidebar', 'navigate'])

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const wsStore = useWsStore()
const searchQuery = ref('')

// ≤400px 时搜索框收成一个图标，点开以悬浮层铺满 header
const searchExpanded = ref(false)
const searchInput = ref(null)

function expandSearch() {
  searchExpanded.value = true
  nextTick(() => searchInput.value?.focus())
}

function collapseSearch() {
  searchExpanded.value = false
}

// 路由变化后收起悬浮搜索层（点视频、点侧边栏都算）
watch(() => route.fullPath, () => {
  searchExpanded.value = false
})

// 同步搜索框与路由参数：搜索页显示当前关键词；关键词被清空时同步清空，避免残留旧词
watch(() => [route.name, route.query.keyword], ([name, kw]) => {
  if (name === 'Search') {
    searchQuery.value = kw ? String(kw) : ''
  }
}, { immediate: true })

function handleSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) return
  searchExpanded.value = false
  router.push({ path: '/search', query: { keyword: kw } })
}

// 头像可能是在别的会话里换的：挂载时拉一次自己的资料，与后端对齐
onMounted(async () => {
  if (!userStore.isLoggedIn || !userStore.userId) return
  try {
    const res = await request.get(`/users/${userStore.userId}`)
    const avatar = res.data?.avatar || ''
    if (avatar !== userStore.avatar) userStore.updateAvatar(avatar)
  } catch (e) {
    // 拉不到就沿用本地缓存，不打扰用户
  }
})

function handleLogout() {
  wsStore.disconnect()
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/')
}
</script>

<style scoped>
.yt-header {
  position: sticky;
  top: 0;
  z-index: 100;
  height: var(--yt-header-height, 56px);
  background: var(--yt-dark-bg);
  display: flex;
  align-items: center;
  padding: 0 16px;
  gap: 16px;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-shrink: 0;
}

/* YouTube Logo */
.yt-logo {
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.logo-icon {
  flex-shrink: 0;
  color: var(--yt-red);
}
.logo-text {
  color: var(--yt-dark-text);
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -1px;
}

/* 通用图标按钮 */
.yt-icon-btn {
  background: none;
  border: none;
  color: var(--yt-dark-text);
  width: 40px;
  height: 40px;
  border-radius: 50%;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.2s;
}
.yt-icon-btn:hover {
  background: rgba(255, 255, 255, 0.1);
}
.yt-icon-btn:focus-visible,
.yt-text-btn:focus-visible,
.yt-pill-btn:focus-visible {
  outline: 2px solid var(--yt-focus-ring);
  outline-offset: 2px;
}

/* 小屏搜索入口（默认隐藏，≤400px 才出现） */
.search-toggle,
.search-close {
  display: none;
}

/* 搜索栏 */
.header-center {
  flex: 1;
  min-width: 0; /* 允许收缩，否则搜索框的内禀最小宽度会把右侧按钮顶出屏幕 */
  display: flex;
  justify-content: center;
  max-width: 728px;
  margin: 0 auto;
}
.yt-search-container {
  display: flex;
  width: 100%;
  max-width: 640px;
}
.yt-search-input {
  flex: 1;
  min-width: 0; /* input 默认按 size=20 字符算最小宽度，不置 0 则无法压缩 */
  height: 40px;
  padding: 0 16px 0 16px;
  border: 1px solid var(--yt-dark-border);
  border-right: none;
  border-radius: 40px 0 0 40px;
  background: var(--yt-dark-input-bg);
  color: var(--yt-dark-text);
  font-size: 16px;
  outline: none;
  transition: border-color 0.2s;
}
.yt-search-input:focus {
  border-color: var(--yt-focus-ring);
  box-shadow: 0 0 0 2px rgba(62, 166, 255, 0.35); /* 键盘聚焦时也能看见焦点 */
}
.yt-search-input::placeholder {
  color: var(--yt-dark-placeholder);
}
.yt-search-btn {
  width: 64px;
  height: 40px;
  border: 1px solid var(--yt-dark-border);
  border-radius: 0 40px 40px 0;
  background: var(--yt-dark-btn-bg);
  color: var(--yt-dark-text);
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.2s;
}
.yt-search-btn:hover {
  background: var(--yt-dark-btn-hover);
}

/* 右侧操作区 */
.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  margin-left: auto; /* 搜索框被隐藏（≤400）时仍贴住右边，不会挤在 logo 后面 */
}

/* 投稿按钮 */
.create-btn {
  width: auto;
  border-radius: 18px;
  padding: 0 16px;
  gap: 6px;
}
.create-text {
  font-size: 14px;
  white-space: nowrap;
}

/* 通知徽标（.yt-badge 定义在 styles/theme.css，与侧边栏共用） */
.notif-btn {
  overflow: visible;
}

/* 用户头像 */
.yt-avatar {
  cursor: pointer;
  border-radius: 50%;
  background-color: var(--yt-dark-avatar-bg);
  flex-shrink: 0;
}
.yt-avatar:hover {
  opacity: 0.85;
}

/* 退出按钮 */
.logout-btn {
  width: 36px;
  height: 36px;
}

/* 文字按钮（登录） */
.yt-text-btn {
  background: none;
  border: none;
  color: var(--yt-dark-text);
  font-size: 14px;
  cursor: pointer;
  padding: 8px 12px;
  border-radius: 18px;
  transition: background 0.2s;
}
.yt-text-btn:hover {
  background: rgba(255, 255, 255, 0.1);
}

/* 胶囊按钮（注册） */
.yt-pill-btn {
  background: var(--yt-dark-pill-bg);
  color: var(--yt-dark-pill-text);
  border: none;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  padding: 8px 16px;
  border-radius: 18px;
  transition: background 0.2s;
}
.yt-pill-btn:hover {
  background: var(--yt-dark-pill-hover);
}

/* 液态玻璃：sticky 头部，内容从下方滚过（不支持 backdrop-filter 的浏览器保持实色） */
@supports (backdrop-filter: blur(1px)) {
  .yt-header {
    background: var(--yt-glass-bg);
    -webkit-backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    box-shadow: inset 0 -1px 0 var(--yt-glass-border);
  }
}

/* 响应式 */
@media (max-width: 640px) {
  .yt-header {
    padding: 0 8px;
    gap: 8px;
  }
  .header-left {
    gap: 4px;
  }
  .create-text {
    display: none;
  }
  .create-btn {
    width: 40px;
    justify-content: center;
  }
  .header-center {
    max-width: none;
  }
  .yt-search-input {
    height: 40px;
    font-size: 16px; /* 小于 16px 时 iOS 聚焦输入框会自动放大整页 */
    padding: 0 12px;
  }
  .yt-search-btn {
    width: 44px;
    height: 40px;
  }
  .logo-text {
    font-size: 16px;
  }
  .logout-btn {
    display: none;
  }
}
@media (max-width: 480px) {
  .logo-text {
    display: none; /* 只留 logo 图标，把宽度让给搜索框 */
  }
}
@media (max-width: 400px) {
  /* 窄屏不再直接隐藏搜索：收成一个图标，点开铺满 header 的悬浮层 */
  .header-center {
    flex: 0 0 auto;
    margin-left: auto;
    justify-content: flex-end;
  }
  .search-toggle {
    display: flex;
  }
  .header-center .yt-search-container {
    display: none;
  }
  .header-center.is-expanded {
    position: absolute;
    top: 0;
    left: 0;
    right: 0;
    z-index: 5;
    height: var(--yt-header-height, 56px);
    padding: 0 8px;
    gap: 4px;
    margin: 0;
    max-width: none;
    background: var(--yt-dark-bg);
    justify-content: center;
  }
  .header-center.is-expanded .search-toggle {
    display: none;
  }
  .header-center.is-expanded .yt-search-container {
    display: flex;
  }
  .header-center.is-expanded .search-close {
    display: flex;
    flex-shrink: 0;
  }
}
</style>
