<template>
  <div class="video-player-page" v-loading="loading">
    <div class="main-area">
      <!-- 视频播放器 -->
      <div class="player-section">
        <video
          ref="videoPlayer"
          class="video-player"
          :src="videoUrl"
          :poster="video.thumbnail || ''"
          controls
          preload="metadata"
        ></video>
      </div>

      <!-- 视频信息 -->
      <div class="video-info">
        <h1 class="video-title">{{ video.title || '加载中...' }}</h1>
        <div class="video-stats">
          <span class="views">▶ {{ formatViews(video.views) }} 次观看</span>
          <span class="time">{{ formatTime(video.createdAt) }}</span>
        </div>

        <!-- 上传者信息 -->
        <div class="uploader-section">
          <el-avatar :size="48" class="uploader-avatar">
            <img v-if="video.uploaderAvatar" :src="video.uploaderAvatar" class="avatar-img" />
            <template v-else>{{ (video.uploaderName || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="uploader-info">
            <span class="uploader-name" @click="goUserProfile">
              {{ video.uploaderName || '未知用户' }}
            </span>
          </div>
          <el-button size="small" class="subscribe-btn" @click="goMessages">发送私信</el-button>
        </div>

        <!-- 视频简介 -->
        <div class="video-desc" v-if="video.description">
          <div class="desc-label">简介</div>
          <p class="desc-text">{{ video.description }}</p>
        </div>
      </div>
    </div>

    <!-- 侧边栏：相关推荐 -->
    <div class="sidebar">
      <h3 class="sidebar-title">相关推荐</h3>
      <div class="related-list">
        <div v-for="v in relatedVideos" :key="v.id" class="related-item" @click="goToVideo(v.id)">
          <div class="related-thumb">
            <span v-if="!v.thumbnail" class="thumb-placeholder">▶</span>
            <img v-else :src="v.thumbnail" class="thumb-img" loading="lazy" />
          </div>
          <div class="related-info">
            <span class="related-title">{{ v.title }}</span>
            <div class="related-uploader" @click.stop="goToUser(v.uploaderId)">
              <el-avatar :size="16" class="related-avatar">
                <img v-if="v.uploaderAvatar" :src="v.uploaderAvatar" class="avatar-img" />
                <template v-else>{{ (v.uploaderName || '?').charAt(0).toUpperCase() }}</template>
              </el-avatar>
              <span>{{ v.uploaderName || '未知用户' }}</span>
            </div>
            <span class="related-views">▶ {{ formatViews(v.views) }} · {{ formatTime(v.createdAt) }}</span>
          </div>
        </div>
        <div v-if="relatedVideos.length === 0" class="related-empty">暂无推荐</div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'

const route = useRoute()
const router = useRouter()

const video = ref({})
const relatedVideos = ref([])
const loading = ref(false)
const videoPlayer = ref(null)

const videoUrl = computed(() => {
  return `/api/videos/${route.params.id}/stream`
})

function formatViews(views) {
  if (!views) return 0
  if (views >= 10000) return (views / 10000).toFixed(1) + '万'
  return views
}

function formatTime(createdAt) {
  if (!createdAt) return ''
  const date = new Date(createdAt)
  const now = new Date()
  const diff = now - date
  const days = Math.floor(diff / 86400000)
  if (days === 0) return '今天'
  if (days === 1) return '昨天'
  if (days < 7) return `${days}天前`
  return `${date.getFullYear()}-${(date.getMonth() + 1).toString().padStart(2, '0')}-${date.getDate().toString().padStart(2, '0')}`
}

async function fetchVideoDetail() {
  loading.value = true
  try {
    const res = await request.get(`/videos/${route.params.id}`)
    if (res.code === 200) {
      video.value = res.data
    } else {
      ElMessage.error(res.message || '视频不存在')
    }
  } catch (e) {
    ElMessage.error('加载视频信息失败')
  } finally {
    loading.value = false
  }
}

async function fetchRelatedVideos() {
  try {
    const res = await request.get('/videos', { params: { pageNum: 1, pageSize: 8, sortBy: 'views' } })
    const data = res.data
    relatedVideos.value = (data.records || []).filter(v => v.id !== Number(route.params.id))
  } catch (e) {
    // ignore
  }
}

function goToVideo(id) {
  router.push(`/video/${id}`)
}

function goToUser(userId) {
  router.push(`/user/${userId}`)
}

function goMessages() {
  if (video.value.uploaderId) {
    router.push(`/messages?to=${video.value.uploaderId}`)
  }
}

function goUserProfile() {
  if (video.value.uploaderId) {
    router.push(`/user/${video.value.uploaderId}`)
  }
}

onMounted(() => {
  fetchVideoDetail()
  fetchRelatedVideos()
})

watch(() => route.params.id, () => {
  fetchVideoDetail()
  fetchRelatedVideos()
})
</script>

<style scoped>
.video-player-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 20px;
  display: flex;
  gap: 24px;
  background: #f4f5f7;
  min-height: 100vh;
}

/* 主区域 */
.main-area {
  flex: 1;
  min-width: 0;
}
.player-section {
  background: #000;
  border-radius: 4px;
  overflow: hidden;
  margin-bottom: 16px;
}
.video-player {
  width: 100%;
  aspect-ratio: 16/9;
  display: block;
  background: #000;
}

/* 视频信息 */
.video-info {
  background: #fff;
  border-radius: 4px;
  padding: 16px 20px;
}
.video-title {
  font-size: 20px;
  font-weight: 600;
  color: #18191c;
  margin: 0 0 8px 0;
  line-height: 28px;
}
.video-stats {
  font-size: 14px;
  color: #9499a0;
  margin-bottom: 16px;
  display: flex;
  gap: 16px;
}

/* 上传者 */
.uploader-section {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-top: 1px solid #e8e9eb;
  border-bottom: 1px solid #e8e9eb;
}
.uploader-avatar {
  background: #fb7299;
  color: #fff;
  font-size: 20px;
  font-weight: bold;
  flex-shrink: 0;
}
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.uploader-info {
  flex: 1;
}
.uploader-name {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
  cursor: pointer;
}
.uploader-name:hover {
  color: #fb7299;
}
.subscribe-btn {
  border-radius: 20px;
}

/* 视频简介 */
.video-desc {
  margin-top: 16px;
}
.desc-label {
  font-size: 14px;
  font-weight: 600;
  color: #18191c;
  margin-bottom: 8px;
}
.desc-text {
  font-size: 14px;
  color: #61666d;
  line-height: 22px;
  margin: 0;
  white-space: pre-wrap;
}

/* 侧边栏 */
.sidebar {
  width: 320px;
  flex-shrink: 0;
}
.sidebar-title {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
  margin: 0 0 12px 0;
}
.related-list {
  background: #fff;
  border-radius: 4px;
  padding: 8px;
}
.related-item {
  display: flex;
  gap: 8px;
  padding: 8px;
  cursor: pointer;
  border-radius: 4px;
  transition: background 0.2s;
}
.related-item:hover {
  background: #f4f5f7;
}
.related-thumb {
  width: 120px;
  height: 68px;
  border-radius: 4px;
  background: #f4f5f7;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.thumb-placeholder {
  color: #c0c4cc;
  font-size: 24px;
}
.thumb-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.related-info {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.related-title {
  font-size: 13px;
  color: #18191c;
  line-height: 20px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.related-uploader {
  font-size: 12px;
  color: #9499a0;
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.related-uploader:hover {
  color: #fb7299;
}
.related-avatar {
  flex-shrink: 0;
  background: #fb7299;
  color: #fff;
  font-size: 9px;
}
.related-views {
  font-size: 12px;
  color: #9499a0;
}
.related-empty {
  text-align: center;
  padding: 40px 0;
  color: #9499a0;
  font-size: 14px;
}
</style>
