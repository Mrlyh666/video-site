<template>
  <router-view v-if="isStandalone" />
  <AppLayout v-else>
    <router-view />
  </AppLayout>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from './components/AppLayout.vue'

const route = useRoute()

// 登录/注册/管理员后台页面独立显示，不套用前台布局框架
const isStandalone = computed(() =>
  route.name === 'Login' || route.name === 'Register' || route.path.startsWith('/admin')
)
</script>
