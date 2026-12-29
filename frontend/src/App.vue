<template>
  <AppBackground v-if="!isAdmin" />
  <router-view v-if="isStandalone" />
  <AppLayout v-else>
    <router-view />
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from './components/AppLayout.vue'
import AppBackground from './components/AppBackground.vue'
import { startKeyboardFollow, stopKeyboardFollow } from './utils/keyboardFollow'

const route = useRoute()

// 登录/注册/管理员后台页面独立显示，不套用前台布局框架
const isStandalone = computed(() =>
  route.name === 'Login' || route.name === 'Register' || route.path.startsWith('/admin')
)

// 管理员后台不渲染背景层；登录/注册保留背景
const isAdmin = computed(() => route.path.startsWith('/admin'))

// 全局键盘跟随：--vvh / --keyboard-inset / html.keyboard-open（iOS 键盘不压缩布局视口）
onMounted(() => {
  startKeyboardFollow()
})
onUnmounted(() => {
  stopKeyboardFollow()
})
</script>
