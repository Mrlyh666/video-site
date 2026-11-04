<template>
  <div class="video-player-page" v-loading="loading">
    <div class="main-area">
      <!-- 视频播放器 -->
      <div class="player-section" ref="playerSection">
        <video
          ref="videoPlayer"
          class="video-player"
          :src="videoUrl"
          :poster="video.thumbnail || ''"
          preload="metadata"
          @click="togglePlay"
          @timeupdate="onTimeUpdate"
          @loadedmetadata="onLoadedMetadata"
          @play="onPlay"
          @pause="onPause"
          @ended="onEnded"
          @enterpictureinpicture="onPiPChange"
          @leavepictureinpicture="onPiPChange"
        ></video>
        <!-- 弹幕渲染层 -->
        <DanmakuLayer :video-el="videoPlayer" :danmakus="danmakuList" :settings="danmakuSettings" />

        <!-- 自定义视频控制栏 -->
        <div class="video-controls">
          <!-- 进度条（上方） -->
          <div class="vc-progress" @click="seekTo">
            <div class="vc-progress-fill" :style="{ width: progressPercent + '%' }"></div>
          </div>
          <!-- 按钮行（下方） -->
          <div class="vc-buttons">
            <!-- 左侧：播放控制 -->
            <div class="vc-left">
              <button class="vc-btn" @click="togglePlay">{{ isPlaying ? '⏸' : '▶' }}</button>
              <div class="vc-volume" @mouseenter="showVolumeSlider = true" @mouseleave="showVolumeSlider = false">
                <button class="vc-btn vc-volume-btn" @click="toggleMute">{{ volumeIcon }}</button>
                <div v-show="showVolumeSlider" class="vc-volume-slider" @click="setVolumeFromEvent">
                  <div class="vc-volume-fill" :style="{ height: (volumeSettings.volume * 100) + '%' }"></div>
                </div>
              </div>
              <span class="vc-time">{{ formatVideoTime(currentTime) }} / {{ formatVideoTime(duration) }}</span>
            </div>

            <!-- 中间：弹幕输入 -->
            <div class="vc-center">
              <el-color-picker
                :model-value="danmakuSettings.color"
                size="small"
                @change="(v) => updateDanmakuSetting('color', v || '#ffffff')"
              />
              <el-input
                v-model="danmakuText"
                class="vc-danmaku-input"
                placeholder="发个弹幕~"
                maxlength="500"
                @keydown.enter.exact.prevent="sendDanmaku"
              />
              <el-button
                type="primary"
                size="small"
                :disabled="!danmakuText.trim() || !userStore.isLoggedIn"
                @click="sendDanmaku"
              >发送</el-button>
            </div>

            <!-- 右侧：功能按钮 + 全屏 -->
            <div class="vc-right">
              <button class="vc-btn" @click="toggleDanmaku">
                {{ danmakuSettings.enabled ? '👁' : '👁‍🗨' }}
              </button>
              <button class="vc-btn" @click="showDanmakuSettings = !showDanmakuSettings">⚙</button>
              <button class="vc-btn" @click="togglePiP">📺</button>
              <button class="vc-btn" @click="toggleWebFullscreen">
                {{ isWebFullscreen ? '🖥‍🗨' : '🖥' }}
              </button>
              <button class="vc-btn" @click="toggleFullscreen">
                {{ isFullscreen ? '⛷' : '⛶' }}
              </button>
            </div>
          </div>
        </div>

        <!-- 弹幕设置浮层（B站风格） -->
        <transition name="danmaku-fade">
          <div v-if="showDanmakuSettings" class="danmaku-settings-panel">
            <div class="settings-row">
              <span class="settings-label">弹幕开关</span>
              <el-switch
                :model-value="danmakuSettings.enabled"
                size="small"
                @change="toggleDanmaku"
              />
            </div>
            <div class="settings-row">
              <span class="settings-label">透明度</span>
              <el-slider
                :model-value="danmakuSettings.opacity"
                :min="0"
                :max="1"
                :step="0.05"
                size="small"
                style="width: 140px"
                @input="(v) => updateDanmakuSetting('opacity', v)"
              />
            </div>
            <div class="settings-row">
              <span class="settings-label">速度</span>
              <el-slider
                :model-value="danmakuSettings.speed"
                :min="0.1"
                :max="3"
                :step="0.1"
                size="small"
                style="width: 140px"
                @input="(v) => updateDanmakuSetting('speed', v)"
              />
            </div>
            <div class="settings-row">
              <span class="settings-label">密度</span>
              <el-slider
                :model-value="danmakuSettings.density"
                :min="1"
                :max="10"
                :step="1"
                size="small"
                style="width: 140px"
                @input="(v) => updateDanmakuSetting('density', v)"
              />
            </div>
            <div class="settings-row">
              <span class="settings-label">颜色</span>
              <el-color-picker
                :model-value="danmakuSettings.color"
                size="small"
                @change="(v) => updateDanmakuSetting('color', v || '#ffffff')"
              />
            </div>
            <div class="settings-row">
              <span class="settings-label">&nbsp;</span>
              <el-button size="small" text @click="resetDanmakuSettings">恢复默认</el-button>
            </div>
          </div>
        </transition>
      </div>

      <!-- 全屏弹幕输入栏（仅全屏时显示） -->
      <div v-if="isFullscreen" class="danmaku-fullscreen-bar">
        <button class="fs-danmaku-toggle" @click="toggleDanmaku">
          {{ danmakuSettings.enabled ? '👁' : '👁‍🗨' }}
        </button>
        <button class="fs-danmaku-settings" @click="showDanmakuSettings = !showDanmakuSettings">⚙</button>
        <el-input
          v-model="danmakuText"
          class="danmaku-fs-input"
          placeholder="发个弹幕~"
          maxlength="500"
          @keydown.enter.exact.prevent="sendDanmaku"
        />
        <el-button
          type="primary"
          :disabled="!danmakuText.trim() || !userStore.isLoggedIn"
          @click="sendDanmaku"
        >发送</el-button>
      </div>

      <!-- 标题 + 统计 -->
      <div class="video-info">
        <h1 class="video-title">{{ video.title || '加载中...' }}</h1>
        <div class="video-stats">
          <span class="views">▶ {{ formatViews(video.views) }} 次观看</span>
          <span class="time">{{ formatTime(video.createdAt) }}</span>
        </div>

        <!-- 合集归属入口 -->
        <div
          v-if="video.collectionId"
          class="collection-entry"
          @click="goCollection(video.collectionId)"
        >
          <span class="ce-icon">📦</span>
          <span>本视频属于《{{ video.collectionName }}》</span>
          <span class="ce-arrow">›</span>
        </div>

        <!-- 互动按钮栏 -->
        <div class="action-bar">
          <div class="action-left">
            <button :class="['action-btn', { active: liked }]" @click="handleLike">
              <span class="action-icon">👍</span>
              <span>{{ video.likes || 0 }}</span>
            </button>
            <div class="collect-wrap">
              <button :class="['action-btn', { active: favorited }]" @click="handleFavorite">
                <span class="action-icon">⭐</span>
                <span>{{ favorited ? '已收藏' : '收藏' }}</span>
              </button>
              <div v-if="showCollectDropdown" class="collect-dropdown">
                <div class="collect-dropdown-title">收藏到</div>
                <div
                  v-for="g in collectGroups"
                  :key="g.id"
                  class="collect-group-item"
                  @click="toggleCollectTo(g.id)"
                >
                  <span>{{ g.name }}</span>
                  <span v-if="g.hasCollected" class="collected-mark">✓</span>
                </div>
                <div class="collect-group-item add-group" @click="createAndCollect">+ 新建收藏夹</div>
              </div>
            </div>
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
            <div class="uploader-counts" v-if="fansCount || followeeCount">
              <span>{{ fansCount }} 粉丝</span> · <span>{{ followeeCount }} 关注</span>
            </div>
          </div>
          <div class="uploader-actions">
            <el-button
              v-if="!isOwnUploader"
              :type="following ? 'default' : 'primary'"
              size="small"
              class="follow-btn"
              @click="handleFollow"
            >{{ following ? '已关注' : '+ 关注' }}</el-button>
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
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import DanmakuLayer from '../components/DanmakuLayer.vue'
import { useDanmakuSettings } from '../composables/useDanmakuSettings'
import { useVideoVolume } from '../composables/useVideoVolume'
import { getDanmakuByVideo, sendDanmaku as sendDanmakuApi } from '../api/danmaku'
import * as social from '../api/social'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const video = ref({})
const relatedVideos = ref([])
const comments = ref([])
const danmakuList = ref([])
const loading = ref(false)
const videoPlayer = ref(null)
const playerSection = ref(null)

const liked = ref(false)
const favorited = ref(false)
const descExpanded = ref(false)
const commentText = ref('')
const danmakuText = ref('')

// 弹幕设置（第17章增强）
const { settings: danmakuSettings, update: updateDanmakuSetting, toggle: toggleDanmaku, reset: resetDanmakuSettings } = useDanmakuSettings()
// 音量设置（第17章：播放器增强）
const { settings: volumeSettings, setVolume: setVolume, toggleMute: toggleMute } = useVideoVolume()
const showDanmakuSettings = ref(false)
const isFullscreen = ref(false)
const isWebFullscreen = ref(false)
const isPiP = ref(false)
const showVolumeSlider = ref(false)

// 视频控制状态
const isPlaying = ref(false)
const currentTime = ref(0)
const duration = ref(0)
const progressPercent = computed(() => duration.value ? (currentTime.value / duration.value) * 100 : 0)

// 音量图标（根据音量档位显示不同图标）
const volumeIcon = computed(() => {
  if (volumeSettings.value.muted || volumeSettings.value.volume === 0) return '🔇'
  if (volumeSettings.value.volume < 0.5) return '🔉'
  return '🔊'
})

// 关注状态
const following = ref(false)
const fansCount = ref(0)
const followeeCount = ref(0)

// 收藏夹下拉
const collectGroups = ref([])
const showCollectDropdown = ref(false)

let ws = null

// 是否当前用户自己的视频（自己不显示关注按钮）
const isOwnUploader = computed(() =>
  userStore.userId && video.value.uploaderId && userStore.userId === video.value.uploaderId)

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

function goCollection(collectionId) {
  router.push(`/collection/${collectionId}`)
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

// ===== 弹幕系统（第九章）=====
async function fetchDanmaku() {
  try {
    const res = await getDanmakuByVideo(route.params.id)
    danmakuList.value = res.data || []
  } catch (e) {
    danmakuList.value = []
  }
}

function connectWebSocket() {
  if (!userStore.isLoggedIn) return
  const videoId = route.params.id
  // 通过 vite 代理转发到后端 /ws，携带 userId 与 videoId
  const protocol = location.protocol === 'https:' ? 'wss' : 'ws'
  ws = new WebSocket(`${protocol}://${location.host}/ws?userId=${userStore.userId}&videoId=${videoId}`)
  ws.onmessage = (event) => {
    try {
      const msg = JSON.parse(event.data)
      if (msg.type === 'danmaku' && msg.data) {
        // 实时弹幕：加入列表，由 DanmakuLayer 按时间点渲染
        danmakuList.value.push(msg.data)
      } else if (msg.type === 'notification' && msg.data) {
        // 消息通知（第十三章）
        ElMessage({ message: notifyText(msg.data), type: 'info', duration: 3000 })
      } else if (msg.type === 'chat' && msg.data) {
        // 实时私信（第十三章），跳转到消息页
        ElMessage({ message: '收到新私信', type: 'info', duration: 3000 })
      }
    } catch (e) {
      // 忽略解析错误
    }
  }
  ws.onclose = () => {
    ws = null
  }
  ws.onerror = () => {
    ws && ws.close()
    ws = null
  }
}

function notifyText(n) {
  if (!n) return '新消息'
  if (n.type === 'like') return '你收到一条点赞'
  if (n.type === 'comment') return '你收到一条评论'
  if (n.type === 'follow') return '你收到一个新的关注'
  return n.content || '新消息'
}

async function sendDanmaku() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  const content = danmakuText.value.trim()
  if (!content) return
  try {
    const res = await sendDanmakuApi({
      videoId: Number(route.params.id),
      content,
      // 绑定当前播放时间（毫秒），弹幕会在该时刻出现
      timeOffset: Math.floor((videoPlayer.value?.currentTime || 0) * 1000),
      type: 'scroll',
      color: danmakuSettings.value.color
    })
    if (res.code === 200) {
      // 发送者本人本地渲染（WebSocket 广播已排除发送者）
      // _justSent 标记用于视觉区分刚发送的弹幕
      danmakuList.value.push({ ...res.data, _justSent: true })
      danmakuText.value = ''
    } else {
      ElMessage.error(res.message || '弹幕发送失败')
    }
  } catch (e) {
    if (e.response && e.response.status === 401) {
      ElMessage.warning('请先登录')
      router.push('/login')
    } else {
      ElMessage.error('弹幕发送失败')
    }
  }
}

async function handleLike() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  try {
    const res = await social.toggleLike(route.params.id)
    if (res.code === 200) {
      liked.value = res.data.liked
      video.value.likes = res.data.likes
      ElMessage.success(liked.value ? '点赞成功' : '取消点赞')
    }
  } catch (e) {
    if (e.response && e.response.status === 401) {
      ElMessage.warning('请先登录')
      router.push('/login')
    } else {
      ElMessage.error('操作失败')
    }
  }
}

async function handleFavorite() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  showCollectDropdown.value = !showCollectDropdown.value
}

async function toggleCollectTo(groupId) {
  try {
    const res = await social.toggleCollect(route.params.id, groupId)
    if (res.code === 200) {
      favorited.value = res.data.collected
      showCollectDropdown.value = false
      ElMessage.success(favorited.value ? '收藏成功' : '已取消收藏')
      // 刷新收藏夹标记
      fetchCollectGroups()
    }
  } catch (e) {
    ElMessage.error('收藏失败')
    showCollectDropdown.value = false
  }
}

async function createAndCollect() {
  try {
    const res = await social.createCollectGroup('新建收藏夹')
    if (res.code === 200) {
      await toggleCollectTo(res.data.id)
    }
  } catch (e) {
    ElMessage.error('创建收藏夹失败')
  }
}

async function fetchLikeStatus() {
  if (!userStore.isLoggedIn) return
  try {
    const res = await social.getLikeStatus(route.params.id)
    if (res.code === 200) {
      liked.value = res.data.liked
    }
  } catch (e) { /* 未登录或失败忽略 */ }
}

async function fetchCollectStatus() {
  if (!userStore.isLoggedIn) return
  try {
    const res = await social.getCollectStatus(route.params.id)
    if (res.code === 200) {
      favorited.value = res.data.collected
    }
  } catch (e) { /* 忽略 */ }
}

async function fetchCollectGroups() {
  if (!userStore.isLoggedIn) return
  try {
    const res = await social.getCollectGroupsForVideo(route.params.id)
    if (res.code === 200) {
      collectGroups.value = res.data || []
    }
  } catch (e) { /* 忽略 */ }
}

async function fetchFollowStatus() {
  if (!userStore.isLoggedIn || !video.value.uploaderId || isOwnUploader.value) return
  try {
    const res = await social.getFollowStatus(video.value.uploaderId)
    if (res.code === 200) {
      following.value = res.data.following
      fansCount.value = res.data.fansCount || 0
      followeeCount.value = res.data.followeeCount || 0
    }
  } catch (e) { /* 忽略 */ }
}

async function handleFollow() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  if (!video.value.uploaderId || isOwnUploader.value) return
  try {
    const res = await social.toggleFollow(video.value.uploaderId)
    if (res.code === 200) {
      following.value = res.data
      ElMessage.success(following.value ? '关注成功' : '已取消关注')
      fetchFollowStatus() // 刷新粉丝数
    }
  } catch (e) {
    ElMessage.error('操作失败')
  }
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
  fetchDanmaku()
  connectWebSocket()
  // 登录后拉取互动初始状态
  fetchLikeStatus()
  fetchCollectStatus()
  fetchCollectGroups()
  fetchFollowStatus()
  // 全屏状态监听（第17章弹幕增强）
  document.addEventListener('fullscreenchange', handleFullscreenChange)
  // 画中画状态监听
  document.addEventListener('leavepictureinpicture', onPiPChange)
  // 键盘快捷键（空格暂停/播放）
  document.addEventListener('keydown', onKeydown)
})

onUnmounted(() => {
  if (ws) {
    ws.close()
    ws = null
  }
  document.removeEventListener('fullscreenchange', handleFullscreenChange)
  document.removeEventListener('leavepictureinpicture', onPiPChange)
  document.removeEventListener('keydown', onKeydown)
})

function toggleFullscreen() {
  if (!document.fullscreenElement) {
    playerSection.value?.requestFullscreen().catch(() => {
      ElMessage.warning('全屏请求被拒绝')
    })
  } else {
    document.exitFullscreen().catch(() => {})
  }
}

// ===== 视频控制 =====
function onTimeUpdate(e) {
  currentTime.value = e.target.currentTime
}
function onLoadedMetadata(e) {
  duration.value = e.target.duration
  // 同步初始音量设置到 video 元素
  e.target.volume = volumeSettings.value.volume
  e.target.muted = volumeSettings.value.muted
}
function onPlay() { isPlaying.value = true }
function onPause() { isPlaying.value = false }
function onEnded() { isPlaying.value = false }

function togglePlay() {
  const el = videoPlayer.value
  if (!el) return
  if (el.paused) {
    el.play().catch(() => {})
  } else {
    el.pause()
  }
}

// ===== 键盘快捷键 =====
function onKeydown(e) {
  // 空格键暂停/播放
  if (e.code === 'Space' || e.key === ' ') {
    // 在输入框、文本域、按钮中不触发（避免影响弹幕输入）
    const tag = e.target.tagName
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'BUTTON' || e.target.isContentEditable) {
      return
    }
    e.preventDefault()  // 阻止页面滚动
    togglePlay()
  }
}

function seekTo(e) {
  const el = videoPlayer.value
  if (!el || !el.duration) return
  const rect = e.currentTarget.getBoundingClientRect()
  const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width))
  el.currentTime = ratio * el.duration
}

function formatVideoTime(seconds) {
  if (!seconds || isNaN(seconds)) return '0:00'
  const m = Math.floor(seconds / 60)
  const s = Math.floor(seconds % 60)
  return `${m}:${s.toString().padStart(2, '0')}`
}

// ===== 音量控制 =====
// watch 同步 composable 状态到 video 元素（单向，避免循环）
watch([() => volumeSettings.value.volume, () => volumeSettings.value.muted], ([v, m]) => {
  const el = videoPlayer.value
  if (!el) return
  el.volume = v
  el.muted = m
})

// 点击垂直 slider 设置音量（底部=最大，顶部=静音）
function setVolumeFromEvent(e) {
  const rect = e.currentTarget.getBoundingClientRect()
  const ratio = Math.max(0, Math.min(1, 1 - (e.clientY - rect.top) / rect.height))
  setVolume(ratio)
}

// ===== 画中画（PiP）=====
function togglePiP() {
  const el = videoPlayer.value
  if (!el) return
  if (document.pictureInPictureElement) {
    document.exitPictureInPicture().catch(() => {})
  } else {
    el.requestPictureInPicture().catch(() => {
      ElMessage.warning('画中画不可用')
    })
  }
}

function onPiPChange() {
  isPiP.value = !!document.pictureInPictureElement
}

// ===== 网页全屏（区别于容器全屏）=====
function toggleWebFullscreen() {
  if (document.fullscreenElement) {
    document.exitFullscreen().catch(() => {})
  } else {
    document.documentElement.requestFullscreen().catch(() => {
      ElMessage.warning('网页全屏请求被拒绝')
    })
  }
}

// 区分容器全屏与网页全屏
function handleFullscreenChange() {
  const el = document.fullscreenElement
  isFullscreen.value = el === playerSection.value           // 容器全屏
  isWebFullscreen.value = el === document.documentElement   // 网页全屏
}

watch(() => route.params.id, () => {
  liked.value = false
  favorited.value = false
  following.value = false
  descExpanded.value = false
  commentText.value = ''
  danmakuText.value = ''
  danmakuList.value = []
  collectGroups.value = []
  showCollectDropdown.value = false
  if (ws) {
    ws.close()
    ws = null
  }
  fetchVideoDetail()
  fetchRelatedVideos()
  fetchComments()
  fetchDanmaku()
  connectWebSocket()
  fetchLikeStatus()
  fetchCollectStatus()
  fetchCollectGroups()
  fetchFollowStatus()
})
</script>

<style scoped>
.video-player-page {
  display: flex;
  gap: 24px;
  padding: 24px 24px 40px;
  min-height: 100vh;
}

/* 主区域 */
.main-area {
  flex: 1;
  min-width: 0;
}
.player-section {
  position: relative;
  background: #000;
  border-radius: 12px;
  overflow: hidden;
  margin-bottom: 16px;
}
.video-player {
  width: 100%;
  aspect-ratio: 16/9;
  display: block;
  background: #000;
}

/* 自定义视频控制栏 */
.video-controls {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  display: flex;
  flex-direction: column;
  padding: 8px 16px;
  background: linear-gradient(transparent, rgba(0, 0, 0, 0.7));
  opacity: 0;
  transition: opacity 0.3s;
  z-index: 10;
}
.player-section:hover .video-controls,
.player-section:fullscreen .video-controls {
  opacity: 1;
}
.vc-btn {
  color: #fff;
  background: none;
  border: none;
  cursor: pointer;
  font-size: 16px;
  padding: 4px;
  transition: opacity 0.2s;
}
.vc-btn:hover {
  opacity: 0.8;
}
.vc-time {
  color: #fff;
  font-size: 12px;
  white-space: nowrap;
}

/* 进度条（上方） */
.vc-progress {
  height: 4px;
  background: rgba(255, 255, 255, 0.3);
  border-radius: 2px;
  cursor: pointer;
  position: relative;
  transition: height 0.2s;
  margin-bottom: 8px;
}
.vc-progress:hover {
  height: 6px;
}
.vc-progress-fill {
  height: 100%;
  background: #FB7299;
  border-radius: 2px;
  transition: width 0.1s linear;
}

/* 按钮行（下方） */
.vc-buttons {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.vc-left, .vc-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}
.vc-center {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  justify-content: center;
  max-width: 360px;
  margin: 0 auto;
}

/* 弹幕输入框（深色主题适配控制栏） */
.vc-danmaku-input {
  width: 200px;
}
.vc-danmaku-input :deep(.el-input__wrapper) {
  background: rgba(255, 255, 255, 0.1);
  box-shadow: none;
  border-radius: 18px;
}
.vc-danmaku-input :deep(.el-input__inner) {
  color: #fff;
}
.vc-danmaku-input :deep(.el-input__wrapper:hover) {
  box-shadow: none;
}
.vc-danmaku-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: none;
  background: rgba(255, 255, 255, 0.15);
}

/* 音量控制容器 */
.vc-volume {
  position: relative;
  display: flex;
  align-items: center;
}

/* 垂直音量 slider，hover 时显示在按钮上方 */
.vc-volume-slider {
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  width: 6px;
  height: 60px;
  background: rgba(255, 255, 255, 0.3);
  border-radius: 3px;
  cursor: pointer;
  margin-bottom: 8px;
}
.vc-volume-fill {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background: #FB7299;
  border-radius: 3px;
}
/* 全屏模式样式 */
.player-section:fullscreen {
  border-radius: 0;
}
.player-section:fullscreen .video-player {
  aspect-ratio: unset;
  height: 100%;
}

/* 弹幕输入栏 */
.danmaku-bar {
  display: flex;
  gap: 8px;
  background: #fff;
  border-radius: 12px;
  padding: 12px 20px;
  margin-bottom: 16px;
  align-items: center;
}
.danmaku-input {
  flex: 1;
}
.danmaku-send {
  flex-shrink: 0;
}
.danmaku-color-picker {
  flex-shrink: 0;
}
.danmaku-settings-btn {
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  padding: 0;
  font-size: 18px;
}

/* 弹幕设置面板 */
.danmaku-settings-panel {
  position: absolute;
  top: 12px;
  right: 12px;
  background: rgba(0, 0, 0, 0.85);
  border-radius: 12px;
  padding: 16px 20px;
  z-index: 10;
  min-width: 280px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.3);
}
.settings-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.settings-row:last-child {
  margin-bottom: 0;
}
.settings-label {
  color: #fff;
  font-size: 13px;
  min-width: 60px;
}

/* 弹幕淡入淡出过渡 */
.danmaku-fade-enter-active,
.danmaku-fade-leave-active {
  transition: opacity 0.2s ease;
}
.danmaku-fade-enter-from,
.danmaku-fade-leave-to {
  opacity: 0;
}

/* 全屏弹幕输入栏 */
.danmaku-fullscreen-bar {
  position: fixed;
  bottom: 80px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  gap: 8px;
  align-items: center;
  z-index: 10000;
  background: rgba(0, 0, 0, 0.7);
  border-radius: 24px;
  padding: 8px 16px;
}
.fs-danmaku-toggle,
.fs-danmaku-settings {
  color: #fff;
  background: none;
  border: none;
  cursor: pointer;
  font-size: 18px;
  padding: 4px 8px;
  border-radius: 6px;
  transition: background 0.2s;
  flex-shrink: 0;
}
.fs-danmaku-toggle:hover,
.fs-danmaku-settings:hover {
  background: rgba(255, 255, 255, 0.15);
}
.danmaku-fs-input {
  width: 300px;
}
.danmaku-fs-input :deep(.el-input__wrapper) {
  background: transparent;
  box-shadow: none;
}
.danmaku-fs-input :deep(.el-input__inner) {
  color: #fff;
}
.danmaku-fs-input :deep(.el-input__wrapper:hover) {
  box-shadow: none;
}
.danmaku-fs-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: none;
}

/* 视频信息 */
.video-info {
  background: #fff;
  border-radius: 12px;
  padding: 20px 24px;
}
.video-title {
  font-size: 20px;
  font-weight: 500;
  color: #0f0f0f;
  margin: 0 0 8px 0;
  line-height: 28px;
}
.video-stats {
  font-size: 14px;
  color: #606060;
  margin-bottom: 16px;
  display: flex;
  gap: 16px;
}

/* 合集归属入口 */
.collection-entry {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: #606060;
  margin-bottom: 16px;
  padding: 8px 12px;
  background: #f4f4f4;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
  width: fit-content;
}
.collection-entry:hover {
  background: #e8e8e8;
  color: #0f0f0f;
}
.ce-icon {
  font-size: 16px;
}
.ce-arrow {
  margin-left: 4px;
  font-size: 16px;
  color: #999;
}
.collection-entry:hover .ce-arrow {
  color: #0f0f0f;
}

/* 互动按钮栏 - YouTube 风格 */
.action-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 0;
  border-top: 1px solid #e5e5e5;
  border-bottom: 1px solid #e5e5e5;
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
  border: 1px solid #e5e5e5;
  border-radius: 18px;
  background: #fff;
  cursor: pointer;
  font-size: 13px;
  color: #606060;
  transition: all 0.2s;
}
.action-btn:hover {
  border-color: #0f0f0f;
  color: #0f0f0f;
  background: #f9f9f9;
}
.action-btn.active {
  border-color: #0f0f0f;
  color: #0f0f0f;
  background: #f2f2f2;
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
  border-top: 1px solid #e5e5e5;
  border-bottom: 1px solid #e5e5e5;
  margin-bottom: 16px;
}
.uploader-avatar {
  background: #FF0000;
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
  font-weight: 500;
  color: #0f0f0f;
}
.uploader-name:hover {
  color: #0f0f0f;
}
.uploader-actions {
  display: flex;
  gap: 8px;
}
.follow-btn {
  border-radius: 18px;
}

/* 收藏下拉 */
.collect-wrap {
  position: relative;
}
.collect-dropdown {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  min-width: 160px;
  background: #fff;
  border: 1px solid #e5e5e5;
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);
  padding: 6px 0;
  z-index: 20;
}
.collect-dropdown-title {
  font-size: 12px;
  color: #606060;
  padding: 4px 12px;
}
.collect-group-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  font-size: 13px;
  color: #0f0f0f;
  cursor: pointer;
  transition: background 0.2s;
}
.collect-group-item:hover {
  background: #f2f2f2;
}
.collected-mark {
  color: #0f0f0f;
}
.add-group {
  color: #0f0f0f;
  border-top: 1px solid #e5e5e5;
  margin-top: 4px;
}

/* 上传者粉丝/关注数 */
.uploader-counts {
  font-size: 12px;
  color: #606060;
  margin-top: 2px;
}

/* 简介 */
.video-desc {
  margin-bottom: 16px;
}
.desc-label {
  font-size: 14px;
  font-weight: 500;
  color: #0f0f0f;
  margin-bottom: 8px;
}
.desc-content {
  position: relative;
}
.desc-text {
  font-size: 14px;
  color: #606060;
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
  color: #606060;
  font-size: 13px;
  cursor: pointer;
  padding: 4px 0;
}
.desc-content:not(.expanded) .desc-toggle {
  display: inline;
}

/* 评论区 */
.comment-section {
  border-top: 1px solid #e5e5e5;
  padding-top: 16px;
}
.comment-title {
  font-size: 16px;
  font-weight: 500;
  color: #0f0f0f;
  margin: 0 0 16px 0;
}
.comment-count {
  font-size: 14px;
  color: #606060;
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
  background: #FF0000;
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
  color: #606060;
  font-size: 14px;
  margin-bottom: 24px;
}
.login-hint a {
  color: #0f0f0f;
  font-weight: 500;
  text-decoration: none;
}
.login-hint a:hover {
  text-decoration: underline;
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
  font-weight: 500;
  color: #0f0f0f;
  margin-bottom: 4px;
}
.comment-text {
  font-size: 14px;
  color: #0f0f0f;
  line-height: 22px;
  margin-bottom: 4px;
}
.comment-time {
  font-size: 12px;
  color: #606060;
}
.comment-empty {
  text-align: center;
  padding: 40px 0;
  color: #606060;
  font-size: 14px;
}

/* 侧边栏 - 相关推荐 */
.sidebar {
  width: 402px;
  flex-shrink: 0;
}
.sidebar-title {
  font-size: 16px;
  font-weight: 500;
  color: #0f0f0f;
  margin: 0 0 12px 0;
}
.related-list {
  background: #fff;
  border-radius: 12px;
  padding: 8px;
}
.related-item {
  display: flex;
  gap: 8px;
  padding: 8px;
  cursor: pointer;
  border-radius: 8px;
  transition: background 0.2s;
}
.related-item:hover {
  background: #f2f2f2;
}
.related-thumb {
  width: 168px;
  height: 94px;
  border-radius: 8px;
  background: #e5e5e5;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.thumb-placeholder {
  color: #909090;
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
  font-size: 14px;
  color: #0f0f0f;
  line-height: 20px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.related-uploader {
  font-size: 12px;
  color: #606060;
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.related-uploader:hover {
  color: #0f0f0f;
}
.related-avatar {
  flex-shrink: 0;
  background: #FF0000;
  color: #fff;
  font-size: 9px;
}
.related-views {
  font-size: 12px;
  color: #606060;
}
.related-empty {
  text-align: center;
  padding: 40px 0;
  color: #606060;
  font-size: 14px;
}

/* 响应式 */
@media (max-width: 1280px) {
  .sidebar {
    width: 320px;
  }
}
@media (max-width: 960px) {
  .video-player-page {
    flex-direction: column;
  }
  .sidebar {
    width: 100%;
  }
}
</style>
