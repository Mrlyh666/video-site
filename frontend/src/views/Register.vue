<template>
  <div class="register-page">
    <div class="register-card">
      <!-- YouTube Logo -->
      <div class="logo">
        <svg class="logo-icon" width="28" height="20" viewBox="0 0 28 20" fill="none">
          <rect width="28" height="20" rx="5" fill="currentColor"/>
          <path d="M11 6L18 10L11 14V6z" style="fill: var(--yt-text-on-dark)"/>
        </svg>
        <span class="logo-text">视频站</span>
      </div>
      <h2 class="title">注册</h2>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="0" @submit.prevent="handleRegister">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名 (3-20字符)" size="large" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" type="password" placeholder="密码 (至少6字符)" size="large" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" placeholder="确认密码" size="large" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-form-item prop="email">
          <el-input v-model="form.email" placeholder="邮箱 (可选)" size="large" :prefix-icon="Message" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" size="large" style="width: 100%;" @click="handleRegister">注册</el-button>
        </el-form-item>
      </el-form>
      <div class="link-row">
        <span>已有账号？</span>
        <a href="#" @click.prevent="router.push('/login')">去登录</a>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { User, Lock, Message } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'

const router = useRouter()
const userStore = useUserStore()
const formRef = ref()

const form = reactive({
  username: '',
  password: '',
  confirmPassword: '',
  email: ''
})

const validateConfirmPassword = (rule, value, callback) => {
  if (value !== form.password) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度为3-20字符', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少6字符', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请确认密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' }
  ],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }]
}

const handleRegister = async () => {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
    await userStore.register({
      username: form.username,
      password: form.password,
      email: form.email || undefined
    })
    ElMessage.success('注册成功，请登录')
    router.push('/login')
  } catch (err) {
    if (err && err.message) {
      ElMessage.error(err.message)
    }
  }
}
</script>

<style scoped>
.register-page {
  min-height: 100vh;
  min-height: 100svh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--yt-bg-surface);
  padding: 20px;
}
.register-card {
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
  color: var(--yt-red);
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
</style>
