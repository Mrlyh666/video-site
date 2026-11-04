<template>
  <div class="yt-layout" :class="{ 'sidebar-open': isMobile && sidebarOpen }">
    <AppHeader @toggle-sidebar="toggleSidebar" @navigate="navigate" />
    <div class="yt-layout-body">
      <AppSidebar :mini="miniSidebar" @navigate="navigate" />
      <main class="yt-content">
        <slot />
      </main>
    </div>
    <!-- 移动端侧边栏遮罩 -->
    <div v-if="isMobile && sidebarOpen" class="sidebar-backdrop" @click="sidebarOpen = false" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import AppHeader from './AppHeader.vue'
import AppSidebar from './AppSidebar.vue'
import { useWsStore } from '../stores/ws'

const router = useRouter()
const route = useRoute()
const wsStore = useWsStore()

// 首页用迷你侧边栏，其他页面用完整侧边栏
const miniSidebar = computed(() => route.path === '/')

// 移动端检测
const isMobile = ref(window.innerWidth < 768)
const sidebarOpen = ref(false)

function handleResize() {
  isMobile.value = window.innerWidth < 768
  if (!isMobile.value) sidebarOpen.value = false
}

function toggleSidebar() {
  if (isMobile.value) {
    sidebarOpen.value = !sidebarOpen.value
  } else if (!miniSidebar.value) {
    router.push('/')
  }
}

function navigate(path) {
  sidebarOpen.value = false
  router.push(path)
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  wsStore.connect()
  wsStore.refreshUnread()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
})
</script>

<style scoped>
.yt-layout {
  min-height: 100vh;
  background: #f9f9f9;
}
.yt-layout-body {
  display: flex;
}
.yt-content {
  flex: 1;
  min-width: 0;
  overflow-x: hidden;
}

/* 移动端侧边栏遮罩 */
.sidebar-backdrop {
  display: none;
}

/* ===== 移动端适配 ===== */
@media (max-width: 767px) {
  .sidebar-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    top: 56px;
    background: rgba(0, 0, 0, 0.5);
    z-index: 98;
    animation: fade-in 0.2s;
  }

  .yt-layout-body {
    position: relative;
  }

  /* 侧边栏在移动端变为抽屉 */
  .yt-layout-body :deep(.yt-sidebar-mini),
  .yt-layout-body :deep(.yt-sidebar-full) {
    position: fixed;
    top: 56px;
    left: 0;
    height: calc(100vh - 56px);
    z-index: 99;
    transform: translateX(-100%);
    transition: transform 0.3s ease;
    box-shadow: 2px 0 8px rgba(0, 0, 0, 0.15);
  }

  .sidebar-open .yt-layout-body :deep(.yt-sidebar-mini),
  .sidebar-open .yt-layout-body :deep(.yt-sidebar-full) {
    transform: translateX(0);
  }
}

@keyframes fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}
</style>
