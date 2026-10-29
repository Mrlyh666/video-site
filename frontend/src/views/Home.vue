<template>
  <div class="home">
    <div class="header">
      <h1>视频网站</h1>
      <div class="nav">
        <template v-if="userStore.isLoggedIn">
          <span class="welcome">欢迎, {{ userStore.username }}</span>
          <el-button size="small" type="success" @click="router.push('/upload')">上传视频</el-button>
          <el-button size="small" @click="router.push(`/user/${userStore.userId}`)">个人主页</el-button>
          <el-button size="small" type="danger" @click="handleLogout">退出</el-button>
        </template>
        <template v-else>
          <el-button size="small" @click="router.push('/login')">登录</el-button>
          <el-button size="small" type="primary" @click="router.push('/register')">注册</el-button>
        </template>
      </div>
    </div>
    <div class="content">
      <h2>视频网站首页</h2>
      <el-button type="primary" @click="checkHealth">测试后端连接</el-button>
      <p v-if="healthMsg" class="health-msg">{{ healthMsg }}</p>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'

const router = useRouter()
const userStore = useUserStore()
const healthMsg = ref('')

async function checkHealth() {
  try {
    const res = await request.get('/health')
    healthMsg.value = `后端状态：${res.data}`
  } catch (e) {
    healthMsg.value = '后端连接失败'
  }
}

function handleLogout() {
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/')
}
</script>

<style scoped>
.home {
  max-width: 800px;
  margin: 0 auto;
  padding: 20px;
}
.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 20px;
  border-bottom: 1px solid #eee;
  margin-bottom: 30px;
}
.header h1 {
  margin: 0;
}
.nav {
  display: flex;
  align-items: center;
  gap: 10px;
}
.welcome {
  color: #666;
  margin-right: 10px;
}
.content {
  text-align: center;
  padding-top: 50px;
}
.health-msg {
  margin-top: 20px;
  color: #666;
}
</style>
