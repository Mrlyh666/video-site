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
    <div v-if="isMobile && sidebarOpen" class="sidebar-backdrop" @click="closeSidebar" />
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import AppHeader from './AppHeader.vue'
import AppSidebar from './AppSidebar.vue'
import { useWsStore } from '../stores/ws'
import { useAppearance } from '../composables/useAppearance'

const router = useRouter()
const route = useRoute()
const wsStore = useWsStore()
const { settings } = useAppearance()

// 移动端检测（宽度存 ref，768–1023 的中等宽度还要用来切迷你栏）
const viewportWidth = ref(window.innerWidth)
const isMobile = computed(() => viewportWidth.value < 768)
const sidebarOpen = ref(false)

// 首页用迷你侧边栏；中等宽度（768–1023）也用迷你栏，
// 否则 240px 完整栏会把内容区压得只剩 2 列卡片。
// 移动端抽屉只有一种形态：任何页面都渲染完整版，
// 否则「首页进抽屉」是图标版、「搜索页进抽屉」是图文版，同一个抽屉两套样式。
// ch29：桌面端形态还可由用户偏好（layout.sidebar）指定。三条约束的优先级：
// 移动端恒完整栏 / 768–1023 恒迷你栏这两条优先于偏好，首页默认迷你栏（auto）在显式偏好下让位。
// 汉堡切换只改会话临时状态 sidebarOverride，不写回偏好存储；偏好变更时临时状态作废。
const sidebarOverride = ref(null) // null | 'expanded' | 'mini'
const miniSidebar = computed(() => {
  if (isMobile.value) return false
  if (viewportWidth.value < 1024) return true
  const pref = sidebarOverride.value ?? settings.value.layout.sidebar
  if (pref === 'expanded') return false
  if (pref === 'mini') return true
  return route.path === '/'
})

// 用户在设置页改侧边栏偏好时，丢弃会话临时状态，立刻跟随新偏好
watch(() => settings.value.layout.sidebar, () => {
  sidebarOverride.value = null
})

function handleResize() {
  viewportWidth.value = window.innerWidth
}

// 从移动端切回桌面宽度时收起抽屉
watch(isMobile, (mobile) => {
  if (!mobile) sidebarOpen.value = false
})

// 抽屉打开时锁住背景滚动（否则手指划遮罩会把底层列表拖走），
// 同时把焦点移进抽屉，键盘用户可以继续操作。
watch(sidebarOpen, (open) => {
  document.body.style.overflow = open ? 'hidden' : ''
  if (open) {
    nextTick(() => {
      document.querySelector('.yt-sidebar-full, .yt-sidebar-mini')?.querySelector('a, button')?.focus()
    })
  }
})

function closeSidebar() {
  sidebarOpen.value = false
  // 关闭后把焦点还给汉堡按钮
  document.querySelector('.header-left .yt-icon-btn')?.focus()
}

function toggleSidebar() {
  if (isMobile.value) {
    sidebarOpen.value ? closeSidebar() : (sidebarOpen.value = true)
  } else {
    // 桌面端：在当前形态与另一种形态间切换（只改会话临时状态，不写回偏好）
    sidebarOverride.value = miniSidebar.value ? 'expanded' : 'mini'
  }
}

function navigate(path) {
  sidebarOpen.value = false
  // 侧边栏是 router-link，已经自己跳转过；这里只兜底 header 触发的跳转
  if (path && route.path !== path) router.push(path)
}

function onKeydown(e) {
  if (e.key === 'Escape' && sidebarOpen.value) closeSidebar()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  window.addEventListener('keydown', onKeydown)
  wsStore.connect()
  wsStore.refreshUnread()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})
</script>

<style scoped>
.yt-layout {
  min-height: 100vh;
  /* iPhone Safari 的 100vh 是地址栏收起时的高度，svh 取最小可见视口，内容不被底栏挡 */
  min-height: 100svh;
  /* 背景由 AppBackground 全局层负责（body 已涂 --yt-bg-page），这里保持透明 */
  background: transparent;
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
@media (max-width: 768px) {
  .sidebar-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    top: var(--yt-header-height, 56px);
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
    top: var(--yt-header-height, 56px);
    left: 0;
    height: calc(100vh - var(--yt-header-height, 56px));
    /* svh = 底部地址栏「展开」时的最小可见高度：抽屉底部（退出登录）永远在地址栏之上。
       不用 dvh——iOS Safari 在「先滚动收起地址栏、再点汉堡」的时序下 dvh 仍按收起态取值，
       抽屉底部会再次被底部搜索框盖住（真机复现过）。代价：地址栏收起时抽屉底部留 ~60px 空，
       抽屉本身可滚动，无功能影响。 */
    height: calc(100svh - var(--yt-header-height, 56px));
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
