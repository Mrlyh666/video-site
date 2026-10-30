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

      <!-- 标题 + 统计 -->
      <div class="video-info">
        <h1 class="video-title">{{ video.title || '加载中...' }}</h1>
        <div class="video-stats">
          <span class="views">▶ {{ formatViews(video.views) }} 次观看</span>
          <span class="time">{{ formatTime(video.createdAt) }}</span>
        </div>

        <!-- 互动按钮栏 -->
        <div class="action-bar">
          <div class="action-left">
            <button :class="['action-btn', { active: liked }]" @click="handleLike">
              <span class="action-icon">👍</span>
              <span>{{ liked ? video.likes + 1 : video.likes || 0 }}</span>
            </button>
            <button :class="['action-btn', { active: favorited }]" @click="handleFavorite">
              <span class="action-icon">⭐</span>
              <span>{{ favorited ? '已收藏' : '收藏' }}</span>
            </button>
            <button class="action-btn" @click="handleShare">
              <span class="action-icon">↗</span>
              <span>分享</span>
            </button>
          </div>
        </div>

        <!-- 上传者信息 -->
        <div class="uploader-section">
          <el-avatar :size="48" class="uploader-avatar" @click="goUserProfile">
            <img v-if="video.uploaderAvatar" :src="video.uploaderAvatar" class="avatar-img" />
            <template v-else>{{ (video.uploaderName || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="uploader-info" @click="goUserProfile">
            <span class="uploader-name">{{ video.uploaderName || '未知用户' }}</span>
          </div>
          <div class="uploader-actions">
            <el-button size="small" class="follow-btn" @click="goMessages">私信</el-button>
          </div>
        </div>

        <!-- 视频简介 -->
        <div class="video-desc" v-if="video.description">
          <div class="desc-label">简介</div>
          <div class="desc-content" :class="{ expanded: descExpanded }">
            <p class="desc-text">{{ video.description }}</p>
            <button v-if="video.description.length > 100" class="desc-toggle" @click="descExpanded = !descExpanded">
              {{ descExpanded ? '收起' : '展开更多' }}
            </button>
          </div>
        </div>

        <!-- 评论区 -->
        <div class="comment-section">
          <h3 class="comment-title">评论 <span class="comment-count">{{ comments.length }}</span></h3>
          <!-- 评论输入 -->
          <div class="comment-input-area" v-if="userStore.isLoggedIn">
            <el-avatar :size="36" :src="userStore.avatar" class="comment-avatar">
              <template v-if="!userStore.avatar">{{ (userStore.username || '?').charAt(0).toUpperCase() }}</template>
            </el-avatar>
            <el-input
              v-model="commentText"
              type="textarea"
              :rows="2"
              placeholder="发一条友善的评论吧~"
              class="comment-input"
              @keydown.enter.exact.prevent="submitComment"
            />
            <el-button
              type="primary"
              :disabled="!commentText.trim()"
              @click="submitComment"
              class="comment-submit"
            >发表评论</el-button>
          </div>
          <div v-else class="login-hint">
            <a href="#" @click.prevent="$router.push('/login')">登录</a> 后发表评论
          </div>

          <!-- 评论列表 -->
          <div class="comment-list">
            <div v-for="comment in comments" :key="comment.id" class="comment-item">
              <el-avatar :size="36" :src="comment.avatar" class="comment-avatar">
                <template v-if="!comment.avatar">{{ (comment.username || '?').charAt(0).toUpperCase() }}</template>
              </el-avatar>
              <div class="comment-body">
                <div class="comment-user">{{ comment.username || '未知用户' }}</div>
                <div class="comment-text">{{ comment.content }}</div>
                <div class="comment-time">{{ formatTime(comment.createdAt) }}</div>
              </div>
            </div>
            <div v-if="comments.length === 0" class="comment-empty">暂无评论，快来抢沙发~</div>
          </div>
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
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const video = ref({})
const relatedVideos = ref([])
const comments = ref([])
const loading = ref(false)
const videoPlayer = ref(null)

const liked = ref(false)
const favorited = ref(false)
const descExpanded = ref(false)
const commentText = ref('')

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

async function fetchComments() {
  try {
    const res = await request.get(`/comments/video/${route.params.id}`)
    comments.value = res.data || []
  } catch (e) {
    comments.value = []
  }
}

function handleLike() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    return
  }
  liked.value = !liked.value
  ElMessage.success(liked.value ? '点赞成功' : '取消点赞')
}

function handleFavorite() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    return
  }
  favorited.value = !favorited.value
  ElMessage.success(favorited.value ? '收藏成功' : '取消收藏')
}

function handleShare() {
  const url = window.location.href
  navigator.clipboard.writeText(url).then(() => {
    ElMessage.success('链接已复制')
  }).catch(() => {
    ElMessage.success('链接已复制')
  })
}

async function submitComment() {
  const content = commentText.value.trim()
  if (!content) return

  try {
    const res = await request.post('/comments', {
      videoId: Number(route.params.id),
      content
    })
    if (res.code === 200) {
      comments.value.unshift(res.data)
      commentText.value = ''
      ElMessage.success('评论发表成功')
    } else {
      ElMessage.error(res.message || '评论失败')
    }
  } catch (e) {
    if (e.response && e.response.status === 401) {
      ElMessage.warning('请先登录')
      router.push('/login')
    } else {
      ElMessage.error('评论失败')
    }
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
  fetchComments()
})

watch(() => route.params.id, () => {
  liked.value = false
  favorited.value = false
  descExpanded.value = false
  commentText.value = ''
  fetchVideoDetail()
  fetchRelatedVideos()
  fetchComments()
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

/* 互动按钮栏 */
.action-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 0;
  border-top: 1px solid #e3e5e7;
  border-bottom: 1px solid #e3e5e7;
  margin-bottom: 16px;
}
.action-left {
  display: flex;
  gap: 8px;
}
.action-btn {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 16px;
  border: 1px solid #e3e5e7;
  border-radius: 20px;
  background: #fff;
  cursor: pointer;
  font-size: 13px;
  color: #61666d;
  transition: all 0.2s;
}
.action-btn:hover {
  border-color: #fb7299;
  color: #fb7299;
}
.action-btn.active {
  border-color: #fb7299;
  color: #fb7299;
  background: #fff0f3;
}
.action-icon {
  font-size: 16px;
}

/* 上传者 */
.uploader-section {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-top: 1px solid #e3e5e7;
  border-bottom: 1px solid #e3e5e7;
  margin-bottom: 16px;
}
.uploader-avatar {
  background: #fb7299;
  color: #fff;
  font-size: 20px;
  font-weight: bold;
  flex-shrink: 0;
  cursor: pointer;
}
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.uploader-info {
  flex: 1;
  cursor: pointer;
}
.uploader-name {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
}
.uploader-name:hover {
  color: #fb7299;
}
.uploader-actions {
  display: flex;
  gap: 8px;
}
.follow-btn {
  border-radius: 20px;
}

/* 简介 */
.video-desc {
  margin-bottom: 16px;
}
.desc-label {
  font-size: 14px;
  font-weight: 600;
  color: #18191c;
  margin-bottom: 8px;
}
.desc-content {
  position: relative;
}
.desc-text {
  font-size: 14px;
  color: #61666d;
  line-height: 22px;
  margin: 0;
  white-space: pre-wrap;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.desc-content.expanded .desc-text {
  -webkit-line-clamp: unset;
}
.desc-toggle {
  display: none;
  background: none;
  border: none;
  color: #fb7299;
  font-size: 13px;
  cursor: pointer;
  padding: 4px 0;
}
.desc-content:not(.expanded) .desc-toggle {
  display: inline;
}

/* 评论区 */
.comment-section {
  border-top: 1px solid #e3e5e7;
  padding-top: 16px;
}
.comment-title {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
  margin: 0 0 16px 0;
}
.comment-count {
  font-size: 14px;
  color: #9499a0;
  font-weight: 400;
}

/* 评论输入 */
.comment-input-area {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  margin-bottom: 24px;
}
.comment-avatar {
  flex-shrink: 0;
  background: #fb7299;
  color: #fff;
  font-size: 14px;
}
.comment-input {
  flex: 1;
}
.comment-submit {
  flex-shrink: 0;
}
.login-hint {
  text-align: center;
  padding: 20px;
  color: #9499a0;
  font-size: 14px;
  margin-bottom: 24px;
}
.login-hint a {
  color: #fb7299;
  text-decoration: none;
}

/* 评论列表 */
.comment-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.comment-item {
  display: flex;
  gap: 12px;
}
.comment-body {
  flex: 1;
}
.comment-user {
  font-size: 13px;
  font-weight: 600;
  color: #fb7299;
  margin-bottom: 4px;
}
.comment-text {
  font-size: 14px;
  color: #18191c;
  line-height: 22px;
  margin-bottom: 4px;
}
.comment-time {
  font-size: 12px;
  color: #9499a0;
}
.comment-empty {
  text-align: center;
  padding: 40px 0;
  color: #9499a0;
  font-size: 14px;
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
