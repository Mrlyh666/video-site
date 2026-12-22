<template>
  <div class="admin-layout">
    <aside class="admin-sidebar">
      <div class="admin-logo">管理后台</div>
      <nav class="admin-nav">
        <div
          v-for="item in navItems"
          :key="item.path"
          :class="['admin-nav-item', { active: isActive(item.path) }]"
          @click="$router.push(item.path)"
        >
          {{ item.label }}
        </div>
      </nav>
      <div class="admin-sidebar-footer">
        <div class="admin-nav-item" @click="$router.push('/')">返回前台</div>
      </div>
    </aside>
    <div class="admin-main">
      <header class="admin-header">
        <div class="admin-header-title">{{ currentTitle }}</div>
        <div class="admin-header-right">
          <span class="admin-username">{{ adminStore.username }}</span>
          <el-button type="primary" size="small" @click="handleLogout">退出登录</el-button>
        </div>
      </header>
      <main class="admin-content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAdminStore } from '../stores/admin'

const route = useRoute()
const router = useRouter()
const adminStore = useAdminStore()

const navItems = [
  { path: '/admin/dashboard', label: '概览' },
  { path: '/admin/users', label: '用户管理' },
  { path: '/admin/videos', label: '视频管理' },
  { path: '/admin/comments', label: '评论管理' },
  { path: '/admin/audit-rules', label: '审核规则' },
  { path: '/admin/ai-settings', label: 'AI 设置' },
]

const currentTitle = computed(() => {
  const item = navItems.find(i => route.path.startsWith(i.path))
  return item ? item.label : '管理后台'
})

function isActive(path) {
  return route.path === path
}

function handleLogout() {
  adminStore.logout()
  ElMessage.success('已退出登录')
  router.push('/admin/login')
}
</script>

<style scoped>
.admin-layout {
  display: flex;
  min-height: 100vh;
  min-height: 100svh;
  background: var(--yt-bg-page);
}

/* 侧边栏 */
.admin-sidebar {
  width: 200px;
  flex-shrink: 0;
  background: var(--yt-dark-bg);
  color: var(--yt-dark-text);
  display: flex;
  flex-direction: column;
  position: sticky;
  top: 0;
  height: 100vh;
  height: 100dvh;
  overflow-y: auto;
}

.admin-logo {
  font-size: 18px;
  font-weight: 700;
  padding: 20px 24px;
  color: var(--yt-dark-text);
  border-bottom: 1px solid var(--yt-dark-border);
}

.admin-nav {
  flex: 1;
  padding: 12px 0;
}

.admin-nav-item {
  padding: 12px 24px;
  cursor: pointer;
  color: var(--yt-dark-text-secondary);
  font-size: 14px;
  transition: all 0.2s;
}

.admin-nav-item:hover {
  background: rgba(255, 255, 255, 0.1);
  color: var(--yt-dark-text);
}

.admin-nav-item.active {
  background: rgba(255, 255, 255, 0.15);
  color: var(--yt-dark-text);
  font-weight: 500;
  border-left: 3px solid var(--yt-red);
}

.admin-sidebar-footer {
  border-top: 1px solid var(--yt-dark-border);
  padding: 12px 0;
}

/* 主区域 */
.admin-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

/* 顶栏 */
.admin-header {
  height: 56px;
  background: var(--yt-dark-bg);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
  position: sticky;
  top: 0;
  z-index: 100;
}

.admin-header-title {
  color: var(--yt-dark-text);
  font-size: 18px;
  font-weight: 500;
}

.admin-header-right {
  display: flex;
  align-items: center;
  gap: 16px;
}

.admin-username {
  color: var(--yt-dark-text-secondary);
  font-size: 14px;
}

/* 内容区 */
.admin-content {
  flex: 1;
  padding: 24px;
  overflow-y: auto;
}
</style>
