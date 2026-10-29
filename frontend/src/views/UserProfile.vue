<template>
  <div class="user-profile" v-if="user">
    <div class="header">
      <h1>用户主页</h1>
      <div>
        <el-button v-if="!isOwner" type="primary" size="small" @click="goMessages">发送私信</el-button>
        <el-button size="small" @click="router.push('/')">返回首页</el-button>
      </div>
    </div>
    <el-card class="profile-card">
      <template #header>
        <div class="card-header">
          <el-avatar :size="80" :src="user.avatar" />
          <div class="user-info">
            <h2>{{ user.username }}</h2>
            <p class="email">{{ user.email || '未设置邮箱' }}</p>
            <p class="date">注册时间: {{ user.createdAt }}</p>
          </div>
        </div>
      </template>
      <div class="profile-content">
        <h3>个人简介</h3>
        <div v-if="!editing">
          <p class="bio">{{ user.bio || '这个人很懒，什么都没写' }}</p>
          <el-button v-if="isOwner" type="primary" size="small" @click="startEdit">编辑资料</el-button>
        </div>
        <div v-else>
          <el-form label-width="80px">
            <el-form-item label="头像 URL">
              <el-input v-model="editForm.avatar" placeholder="https://..." />
            </el-form-item>
            <el-form-item label="简介">
              <el-input v-model="editForm.bio" type="textarea" :rows="4" placeholder="介绍一下自己..." />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveProfile">保存</el-button>
              <el-button @click="editing = false">取消</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>
    </el-card>
  </div>
  <div v-else class="loading">
    <el-skeleton :rows="5" animated />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const user = ref(null)
const editing = ref(false)
const editForm = reactive({
  avatar: '',
  bio: ''
})

const isOwner = computed(() => userStore.userId === Number(route.params.id))

async function fetchUser() {
  try {
    const res = await request.get(`/users/${route.params.id}`)
    user.value = res.data
  } catch (err) {
    ElMessage.error(err.message || '获取用户信息失败')
  }
}

function startEdit() {
  editForm.avatar = user.value.avatar || ''
  editForm.bio = user.value.bio || ''
  editing.value = true
}

function goMessages() {
  router.push(`/messages?to=${route.params.id}`)
}

async function saveProfile() {
  try {
    await request.put('/users/profile', {
      avatar: editForm.avatar || undefined,
      bio: editForm.bio || undefined
    })
    ElMessage.success('资料更新成功')
    editing.value = false
    await fetchUser()
  } catch (err) {
    ElMessage.error(err.message || '更新失败')
  }
}

onMounted(fetchUser)
</script>

<style scoped>
.user-profile {
  max-width: 600px;
  margin: 0 auto;
  padding: 20px;
}
.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}
.card-header {
  display: flex;
  align-items: center;
  gap: 20px;
}
.user-info h2 {
  margin: 0 0 5px 0;
}
.email {
  color: #666;
  margin: 0;
}
.date {
  color: #999;
  font-size: 13px;
  margin: 5px 0 0 0;
}
.profile-content {
  padding-top: 20px;
}
.bio {
  margin-bottom: 15px;
  line-height: 1.6;
}
.loading {
  max-width: 600px;
  margin: 50px auto;
  padding: 0 20px;
}
</style>
