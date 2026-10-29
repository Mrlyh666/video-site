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
            <el-form-item label="头像">
              <div class="avatar-edit-section">
                <el-tabs v-model="avatarTab">
                  <el-tab-pane label="上传照片" name="upload">
                    <el-upload
                      :show-file-list="false"
                      :auto-upload="true"
                      :http-request="handleAvatarUpload"
                      :before-upload="beforeAvatarUpload"
                      accept="image/*"
                    >
                      <div class="avatar-upload-area">
                        <el-avatar :size="64" :src="editForm.avatar" />
                        <div class="upload-hint">点击上传新头像</div>
                      </div>
                    </el-upload>
                  </el-tab-pane>
                  <el-tab-pane label="链接输入" name="url">
                    <el-input
                      v-model="editForm.avatar"
                      placeholder="https://example.com/avatar.png"
                      clearable
                    />
                  </el-tab-pane>
                </el-tabs>
                <div class="avatar-preview">
                  <el-avatar :size="64" :src="editForm.avatar" />
                  <span class="preview-label">预览</span>
                </div>
              </div>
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
const avatarTab = ref('upload')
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
  avatarTab.value = 'upload'
  editing.value = true
}

function goMessages() {
  router.push(`/messages?to=${route.params.id}`)
}

function beforeAvatarUpload(file) {
  const isImage = file.type.startsWith('image/')
  if (!isImage) {
    ElMessage.error('只能上传图片文件')
    return false
  }
  const isLt5M = file.size / 1024 / 1024 < 5
  if (!isLt5M) {
    ElMessage.error('图片大小不能超过5MB')
    return false
  }
  return true
}

async function handleAvatarUpload(options) {
  const formData = new FormData()
  formData.append('file', options.file)
  try {
    const res = await request.post('/users/avatar', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    editForm.avatar = res.data
    ElMessage.success('头像上传成功')
  } catch (err) {
    ElMessage.error('头像上传失败')
  }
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

/* Avatar edit section */
.avatar-edit-section {
  width: 100%;
}
.avatar-upload-area {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  border: 1px dashed #d9d9d9;
  border-radius: 8px;
  padding: 16px;
  transition: border-color 0.2s;
}
.avatar-upload-area:hover {
  border-color: #fb7299;
}
.upload-hint {
  font-size: 12px;
  color: #999;
}
.avatar-preview {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}
.preview-label {
  font-size: 13px;
  color: #999;
}
</style>
