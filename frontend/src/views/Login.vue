<template>
  <div class="login-page">
    <div class="login-card">
      <!-- YouTube Logo -->
      <div class="logo">
        <img class="logo-icon" src="/logo.png" alt="视频站" />
        <span class="logo-text">视频站</span>
      </div>
      <h2 class="title">登录</h2>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="0" @submit.prevent="handleLogin">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" size="large" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码" size="large" show-password :prefix-icon="Lock" @keyup.enter="handleLogin" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" size="large" style="width: 100%;" @click="handleLogin">登录</el-button>
        </el-form-item>
      </el-form>
      <div class="link-row">
        <span>没有账号？</span>
        <a href="#" @click.prevent="router.push('/register')">去注册</a>
      </div>
      <div v-if="isNative" class="native-server-row">
        <a href="#" @click.prevent="openServerSettings">服务器设置</a>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { User, Lock } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { Capacitor } from '@capacitor/core'
import { useUserStore } from '../stores/user'

const router = useRouter()
const userStore = useUserStore()
const formRef = ref()

const isNative = Capacitor.isNativePlatform()
function openServerSettings() {
  window.location.href = 'capacitor://localhost/index.html?settings=1'
}

const form = reactive({
  username: '',
  password: ''
})

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const handleLogin = async () => {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
    await userStore.login({ username: form.username, password: form.password })
    ElMessage.success('登录成功')
    router.push('/')
  } catch (err) {
    if (err && err.message) {
      ElMessage.error(err.message)
    }
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  min-height: 100svh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--yt-bg-surface);
  padding: 20px;
}
.login-card {
  width: 400px;
  max-width: 100%;
  padding: 40px 36px;
  background: var(--yt-bg-surface);
  border-radius: 16px;
  box-shadow: 0 1px 6px rgba(0,0,0,0.08);
}
.logo {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  margin-bottom: 24px;
}
.logo-icon {
  flex-shrink: 0;
  width: 28px;
  height: 28px;
  object-fit: contain;
  display: block;
}
.logo-text {
  font-size: 20px;
  font-weight: 700;
  color: var(--yt-text-primary);
  letter-spacing: -1px;
}
.title {
  text-align: center;
  font-size: 24px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0 0 24px 0;
}
.link-row {
  text-align: center;
  font-size: 14px;
  color: var(--yt-text-secondary);
  margin-top: 16px;
}
.link-row a {
  color: var(--yt-text-primary);
  font-weight: 500;
  text-decoration: none;
  margin-left: 4px;
}
.link-row a:hover {
  text-decoration: underline;
}
.native-server-row {
  text-align: center;
  margin-top: 14px;
  font-size: 12px;
}
.native-server-row a {
  color: var(--yt-text-secondary);
  text-decoration: underline;
}
</style>
