<template>
  <header class="yt-header">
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
          <rect width="28" height="20" rx="5" fill="#FF0000"/>
          <path d="M11 6L18 10L11 14V6z" fill="#fff"/>
        </svg>
        <span class="logo-text">视频站</span>
      </div>
    </div>

    <!-- 搜索栏 - YouTube 风格圆角搜索框 -->
    <div class="header-center">
      <div class="yt-search-container">
        <input
          v-model="searchQuery"
          type="text"
          class="yt-search-input"
          placeholder="搜索"
          @keyup.enter="handleSearch"
        />
        <button class="yt-search-btn" @click="handleSearch" aria-label="搜索">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor">
            <path d="M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z"/>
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
        <el-badge :value="wsStore.unreadCount" :hidden="wsStore.unreadCount === 0" class="notif-badge">
          <button class="yt-icon-btn" @click="$emit('navigate', '/notifications')" aria-label="通知">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
              <path d="M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"/>
            </svg>
          </button>
        </el-badge>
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
import { ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'

defineEmits(['toggle-sidebar', 'navigate'])

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const wsStore = useWsStore()
const searchQuery = ref('')

// 同步搜索框与路由参数（搜索页时显示当前关键词）
watch(() => route.query.keyword, (kw) => {
  if (kw && route.name === 'Search') {
    searchQuery.value = kw
  }
}, { immediate: true })

function handleSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) return
  router.push({ path: '/search', query: { keyword: kw } })
}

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
  height: 56px;
  background: #0f0f0f;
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
}
.logo-text {
  color: #fff;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -1px;
}

/* 通用图标按钮 */
.yt-icon-btn {
  background: none;
  border: none;
  color: #fff;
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

/* 搜索栏 */
.header-center {
  flex: 1;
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
  height: 40px;
  padding: 0 16px 0 16px;
  border: 1px solid #303030;
  border-right: none;
  border-radius: 40px 0 0 40px;
  background: #121212;
  color: #fff;
  font-size: 16px;
  outline: none;
  transition: border-color 0.2s;
}
.yt-search-input:focus {
  border-color: #3ea6ff;
}
.yt-search-input::placeholder {
  color: #888;
}
.yt-search-btn {
  width: 64px;
  height: 40px;
  border: 1px solid #303030;
  border-radius: 0 40px 40px 0;
  background: #303030;
  color: #fff;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.2s;
}
.yt-search-btn:hover {
  background: #3a3a3a;
}

/* 右侧操作区 */
.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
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

/* 通知徽标 */
.notif-badge :deep(.el-badge__content) {
  background: #FF0000;
  border: none;
}
.notif-badge :deep(.el-badge__content) {
  z-index: 1;
}

/* 用户头像 */
.yt-avatar {
  cursor: pointer;
  border-radius: 50%;
  background-color: #C0C4CC;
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
  color: #fff;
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
  background: #fff;
  color: #0f0f0f;
  border: none;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  padding: 8px 16px;
  border-radius: 18px;
  transition: background 0.2s;
}
.yt-pill-btn:hover {
  background: #e5e5e5;
}

/* 响应式 */
@media (max-width: 640px) {
  .create-text {
    display: none;
  }
  .header-center {
    max-width: none;
  }
  .yt-search-input {
    height: 36px;
    font-size: 14px;
    padding: 0 12px;
  }
  .yt-search-btn {
    width: 48px;
    height: 36px;
  }
  .logo-text {
    font-size: 16px;
  }
  .logout-btn {
    display: none;
  }
}
@media (max-width: 400px) {
  .header-center {
    display: none;
  }
}
</style>
