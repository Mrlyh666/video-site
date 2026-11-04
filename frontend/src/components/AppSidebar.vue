<template>
  <!-- 迷你侧边栏（首页模式）：仅图标，72px 宽 -->
  <aside v-if="mini" class="yt-sidebar-mini">
    <div class="mini-item" :class="{ active: isActive('/') }" @click="$emit('navigate', '/')">
      <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z"/></svg>
      <span class="mini-label">首页</span>
    </div>
    <div class="mini-item" :class="{ active: isActive('/search') }" @click="$emit('navigate', '/search')">
      <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z"/></svg>
      <span class="mini-label">搜索</span>
    </div>
    <div class="mini-item" v-if="userStore.isLoggedIn" :class="{ active: isActive('/messages') }" @click="$emit('navigate', '/messages')">
      <div class="icon-wrapper">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M20 2H4c-1.1 0-2 .9-2 2v18l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm0 14H6.17L4 18.17V4h16v12z"/></svg>
        <span class="badge" v-if="unreadCount > 0">{{ unreadCount > 99 ? '99+' : unreadCount }}</span>
      </div>
      <span class="mini-label">私信</span>
    </div>
    <div class="mini-item" v-if="userStore.isLoggedIn" :class="{ active: isActive('/notifications') }" @click="$emit('navigate', '/notifications')">
      <div class="icon-wrapper">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"/></svg>
        <span class="badge" v-if="wsStore.unreadCount > 0">{{ wsStore.unreadCount > 99 ? '99+' : wsStore.unreadCount }}</span>
      </div>
      <span class="mini-label">通知</span>
    </div>
    <div class="mini-item" v-if="userStore.isLoggedIn" :class="{ active: isActive('/upload') }" @click="$emit('navigate', '/upload')">
      <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M14 13h-3v3H9v-3H6v-2h3V8h2v3h3v2zm-2-10C6.48 3 2 7.48 2 13s4.48 10 10 10 10-4.48 10-10S17.52 3 12 3zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z"/></svg>
      <span class="mini-label">投稿</span>
    </div>
  </aside>

  <!-- 完整侧边栏（非首页）：图标 + 文字，240px 宽 -->
  <aside v-else class="yt-sidebar-full">
    <nav class="sidebar-nav">
      <div class="nav-section">
        <div class="nav-item" :class="{ active: isActive('/') }" @click="$emit('navigate', '/')">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z"/></svg>
          <span>首页</span>
        </div>
        <div class="nav-item" :class="{ active: isActive('/search') }" @click="$emit('navigate', '/search')">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M20.87 20.17l-5.59-5.59C16.35 13.35 17 11.75 17 10c0-3.87-3.13-7-7-7s-7 3.13-7 7 3.13 7 7 7c1.75 0 3.35-.65 4.58-1.71l5.59 5.59.7-.71zM10 16c-3.31 0-6-2.69-6-6s2.69-6 6-6 6 2.69 6 6-2.69 6-6 6z"/></svg>
          <span>搜索</span>
        </div>
      </div>

      <div class="nav-section" v-if="userStore.isLoggedIn">
        <div class="nav-section-title">订阅</div>
        <div class="nav-item" :class="{ active: isActive('/upload') }" @click="$emit('navigate', '/upload')">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M14 13h-3v3H9v-3H6v-2h3V8h2v3h3v2zm-2-10C6.48 3 2 7.48 2 13s4.48 10 10 10 10-4.48 10-10S17.52 3 12 3zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z"/></svg>
          <span>投稿</span>
        </div>
        <div class="nav-item" :class="{ active: isActive('/messages') }" @click="$emit('navigate', '/messages')">
          <div class="icon-wrapper">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M20 2H4c-1.1 0-2 .9-2 2v18l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2z"/></svg>
            <span class="badge" v-if="unreadCount > 0">{{ unreadCount > 99 ? '99+' : unreadCount }}</span>
          </div>
          <span>私信</span>
        </div>
        <div class="nav-item" :class="{ active: isActive('/notifications') }" @click="$emit('navigate', '/notifications')">
          <div class="icon-wrapper">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z"/></svg>
            <span class="badge" v-if="wsStore.unreadCount > 0">{{ wsStore.unreadCount > 99 ? '99+' : wsStore.unreadCount }}</span>
          </div>
          <span>通知</span>
        </div>
      </div>

      <!-- 用户信息区域 -->
      <div class="sidebar-footer" v-if="userStore.isLoggedIn">
        <div class="user-info" @click="$emit('navigate', `/user/${userStore.userId}`)">
          <el-avatar :size="24" :src="userStore.avatar || undefined" class="sidebar-avatar">
            {{ userStore.username.charAt(0).toUpperCase() }}
          </el-avatar>
          <span class="user-name">{{ userStore.username }}</span>
        </div>
      </div>
    </nav>
  </aside>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'
import request from '../api/request'

defineProps({
  mini: {
    type: Boolean,
    default: false
  }
})

defineEmits(['navigate'])

const route = useRoute()
const userStore = useUserStore()
const wsStore = useWsStore()

const unreadCount = ref(0)
let offChatMessage = null

function isActive(path) {
  return route.path === path
}

async function fetchUnread() {
  if (!userStore.isLoggedIn) return
  try {
    const res = await request.get('/messages/unread')
    unreadCount.value = res.data || 0
  } catch (e) {
    // ignore
  }
}

onMounted(() => {
  fetchUnread()
  // 实时私信到达时更新未读数
  offChatMessage = wsStore.onChatMessage(() => {
    fetchUnread()
  })
})

onUnmounted(() => {
  if (offChatMessage) offChatMessage()
})
</script>

<style scoped>
/* 迷你侧边栏 */
.yt-sidebar-mini {
  width: 72px;
  flex-shrink: 0;
  background: #fff;
  position: sticky;
  top: 56px;
  height: calc(100vh - 56px);
  overflow-y: auto;
  padding: 8px 0;
}
.mini-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 16px 0;
  cursor: pointer;
  color: #606060;
  transition: background 0.2s;
  border-radius: 10px;
  margin: 0 4px;
}
.mini-item:hover {
  background: #f2f2f2;
}
.mini-item.active {
  background: #e5e5e5;
}
.mini-label {
  font-size: 10px;
  margin-top: 4px;
  white-space: nowrap;
}

/* 图标包装 + 徽标 */
.icon-wrapper {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
}
.badge {
  position: absolute;
  top: -4px;
  right: -8px;
  background: #FF0000;
  color: #fff;
  font-size: 10px;
  min-width: 16px;
  height: 16px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 4px;
  font-weight: 600;
}

/* 完整侧边栏 */
.yt-sidebar-full {
  width: 240px;
  flex-shrink: 0;
  background: #fff;
  position: sticky;
  top: 56px;
  height: calc(100vh - 56px);
  overflow-y: auto;
  padding: 12px 0;
}
.sidebar-nav {
  padding: 0 12px;
}
.nav-section {
  margin-bottom: 12px;
}
.nav-section-title {
  font-size: 16px;
  font-weight: 500;
  color: #606060;
  padding: 8px 12px;
}
.nav-item {
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 10px 12px;
  cursor: pointer;
  color: #0f0f0f;
  border-radius: 10px;
  transition: background 0.2s;
  font-size: 14px;
}
.nav-item:hover {
  background: #f2f2f2;
}
.nav-item.active {
  background: #e5e5e5;
  font-weight: 500;
}

/* 侧边栏底部用户信息 */
.sidebar-footer {
  margin-top: auto;
  padding: 12px;
  border-top: 1px solid #e5e5e5;
}
.user-info {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 8px;
  border-radius: 8px;
  transition: background 0.2s;
}
.user-info:hover {
  background: #f2f2f2;
}
.sidebar-avatar {
  flex-shrink: 0;
}
.user-name {
  font-size: 14px;
  color: #0f0f0f;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 滚动条样式 */
.yt-sidebar-mini::-webkit-scrollbar,
.yt-sidebar-full::-webkit-scrollbar {
  width: 0;
}

/* 移动端侧边栏抽屉适配 */
@media (max-width: 767px) {
  .yt-sidebar-mini,
  .yt-sidebar-full {
    width: 260px;
  }
  .yt-sidebar-mini {
    padding: 8px 0;
  }
  .yt-sidebar-full {
    padding: 12px 0;
  }
}
</style>
