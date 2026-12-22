<template>
  <div class="admin-login-page">
    <div class="admin-login-card">
      <h2 class="admin-login-title">管理员登录</h2>
      <el-form :model="form" @submit.prevent="handleLogin" label-width="0">
        <el-form-item>
          <el-input
            v-model="form.username"
            placeholder="管理员用户名"
            size="large"
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="密码"
            size="large"
            show-password
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-form-item>
          <el-button
            type="primary"
            size="large"
            class="admin-login-btn"
            :loading="loading"
            @click="handleLogin"
          >登录</el-button>
        </el-form-item>
      </el-form>
      <div class="admin-login-footer">
        <a href="/" class="back-link">返回前台</a>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAdminStore } from '../../stores/admin'

const router = useRouter()
const adminStore = useAdminStore()

const form = reactive({
  username: '',
  password: ''
})
const loading = ref(false)

async function handleLogin() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await adminStore.login({ ...form })
    ElMessage.success('登录成功')
    router.push('/admin/dashboard')
  } catch (err) {
    // 错误消息已在 request.js 拦截器中显示
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.admin-login-page {
  min-height: 100vh;
  min-height: 100svh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, var(--yt-dark-bg) 0%, var(--yt-dark-login-gradient-end) 100%);
}

.admin-login-card {
  width: 400px;
  background: var(--yt-bg-surface);
  border-radius: 12px;
  padding: 40px;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.3);
}

.admin-login-title {
  text-align: center;
  font-size: 24px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin-bottom: 32px;
}

.admin-login-btn {
  width: 100%;
}

.admin-login-footer {
  text-align: center;
  margin-top: 20px;
}

.back-link {
  color: var(--yt-text-secondary);
  font-size: 14px;
  text-decoration: none;
}

.back-link:hover {
  color: var(--yt-red);
}
</style>
