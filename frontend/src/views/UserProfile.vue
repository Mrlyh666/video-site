<template>
  <div class="user-space" v-if="user">
    <!-- 头部区域 -->
    <div class="space-header">
      <div class="header-bg"></div>
      <div class="header-content">
        <div class="avatar-wrap">
          <el-avatar :size="120" :src="user.avatar" class="space-avatar" />
        </div>
        <div class="header-info">
          <div class="name-row">
            <h1 class="username">{{ user.username }}</h1>
            <el-button
              v-if="isOwner"
              type="primary"
              round
              size="small"
              @click="startEdit"
            >编辑资料</el-button>
            <div v-else class="action-buttons">
              <el-button type="primary" round size="small" @click="goMessages">私信</el-button>
            </div>
          </div>
          <p class="bio" v-if="!editing">{{ user.bio || '这个人很懒，什么都没写' }}</p>
          <div class="stats">
            <span class="stat-item">
              <strong>{{ totalVideos }}</strong> 投稿
            </span>
            <span class="stat-item">
              <strong>{{ formatJoinDate(user.createdAt) }}</strong> 加入
            </span>
          </div>
        </div>
      </div>
    </div>

    <!-- Tab 栏 -->
    <div class="tab-bar">
      <div
        v-for="tab in tabs"
        :key="tab.key"
        :class="['tab-item', { active: activeTab === tab.key }]"
        @click="activeTab = tab.key"
      >
        {{ tab.label }}
      </div>
    </div>

    <!-- 投稿视频 -->
    <div v-if="activeTab === 'videos'" class="video-section">
      <div v-if="videos.length === 0" class="empty-state">
        <div class="empty-icon">📹</div>
        <p v-if="isOwner">还没有投稿视频，<a href="#" @click.prevent="$router.push('/upload')">去投稿</a></p>
        <p v-else>该用户还没有投稿视频</p>
      </div>
      <div v-else class="video-grid">
        <VideoCard
          v-for="video in videos"
          :key="video.id"
          :video="video"
        />
      </div>
      <div v-if="videos.length > 0" class="pagination-wrap">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :total="totalVideos"
          layout="prev, pager, next"
          @current-change="fetchVideos"
        />
      </div>
    </div>

    <!-- 编辑资料弹窗 -->
    <el-dialog v-model="editing" title="编辑资料" width="500px" :close-on-click-modal="false">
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
    </el-dialog>
  </div>
  <div v-else class="loading">
    <el-skeleton :rows="5" animated />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import VideoCard from '../components/VideoCard.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const user = ref(null)
const videos = ref([])
const totalVideos = ref(0)
const pageNum = ref(1)
const pageSize = ref(12)
const editing = ref(false)
const avatarTab = ref('upload')
const editForm = reactive({
  avatar: '',
  bio: ''
})

const activeTab = ref('videos')
const tabs = [
  { key: 'videos', label: '投稿视频' },
  { key: 'favorites', label: '收藏' },
  { key: 'following', label: '关注' },
  { key: 'followers', label: '粉丝' },
]

const isOwner = computed(() => userStore.userId === Number(route.params.id))

async function fetchUser() {
  try {
    const res = await request.get(`/users/${route.params.id}`)
    user.value = res.data
  } catch (err) {
    ElMessage.error(err.message || '获取用户信息失败')
  }
}

async function fetchVideos() {
  try {
    const res = await request.get(`/users/${route.params.id}/videos`, {
      params: { pageNum: pageNum.value, pageSize: pageSize.value }
    })
    videos.value = res.data.records || []
    totalVideos.value = res.data.total || 0
  } catch (err) {
    videos.value = []
    totalVideos.value = 0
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

function formatJoinDate(createdAt) {
  if (!createdAt) return ''
  const date = new Date(createdAt)
  return `${date.getFullYear()}-${(date.getMonth() + 1).toString().padStart(2, '0')}`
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

onMounted(() => {
  fetchUser()
  fetchVideos()
})

watch(() => route.params.id, () => {
  pageNum.value = 1
  fetchUser()
  fetchVideos()
})
</script>

<style scoped>
.user-space {
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 16px 40px;
}

/* 头部区域 */
.space-header {
  position: relative;
  margin-bottom: 24px;
}
.header-bg {
  position: absolute;
  top: 0; left: 0; right: 0;
  height: 180px;
  background: linear-gradient(135deg, #fb7299 0%, #f06292 50%, #f48fb1 100%);
  border-radius: 0 0 12px 12px;
}
.header-content {
  position: relative;
  display: flex;
  align-items: flex-end;
  gap: 24px;
  padding: 0 20px;
  padding-top: 60px;
}
.avatar-wrap {
  flex-shrink: 0;
  border: 4px solid #fff;
  border-radius: 50%;
  overflow: hidden;
  box-shadow: 0 2px 8px rgba(0,0,0,0.15);
  z-index: 1;
}
.space-avatar {
  width: 120px !important;
  height: 120px !important;
  font-size: 40px;
}
.header-info {
  flex: 1;
  padding-bottom: 8px;
}
.name-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.username {
  font-size: 22px;
  font-weight: 700;
  color: #18191c;
  margin: 0;
}
.action-buttons {
  display: flex;
  gap: 8px;
}
.bio {
  font-size: 14px;
  color: #61666d;
  margin: 0 0 12px 0;
  line-height: 1.5;
}
.stats {
  display: flex;
  gap: 24px;
}
.stat-item {
  font-size: 14px;
  color: #9499a0;
}
.stat-item strong {
  font-size: 16px;
  color: #18191c;
  font-weight: 600;
}

/* Tab 栏 */
.tab-bar {
  display: flex;
  gap: 32px;
  border-bottom: 1px solid #e3e5e7;
  margin-bottom: 24px;
}
.tab-item {
  padding: 10px 0;
  font-size: 15px;
  color: #61666d;
  cursor: pointer;
  border-bottom: 2px solid transparent;
  transition: color 0.2s;
}
.tab-item:hover {
  color: #fb7299;
}
.tab-item.active {
  color: #fb7299;
  font-weight: 600;
  border-bottom-color: #fb7299;
}

/* 视频网格 */
.video-section {
  min-height: 300px;
}
.video-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}
.video-grid :deep(.video-card) {
  width: calc(25% - 12px);
  margin: 0;
}

/* 空状态 */
.empty-state {
  text-align: center;
  padding: 60px 0;
  color: #9499a0;
}
.empty-icon {
  font-size: 48px;
  margin-bottom: 12px;
}
.empty-state a {
  color: #fb7299;
  text-decoration: none;
}

/* 分页 */
.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 24px;
}

/* 加载 */
.loading {
  max-width: 600px;
  margin: 50px auto;
  padding: 0 20px;
}

/* 头像编辑 */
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

@media (max-width: 768px) {
  .header-content {
    flex-direction: column;
    align-items: center;
    text-align: center;
  }
  .name-row {
    flex-direction: column;
    gap: 8px;
  }
  .video-grid :deep(.video-card) {
    width: calc(50% - 8px);
  }
}
</style>
