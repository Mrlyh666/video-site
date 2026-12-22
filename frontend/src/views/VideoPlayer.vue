<template>
  <div class="video-player-page" v-loading="loading">
    <div class="main-area">
      <!-- 视频播放器 -->
      <!-- 作者本人看自己的未公开视频：能播放，顶部给状态说明 -->
      <div v-if="ownerStatus" class="owner-status-banner" :class="'osb-' + ownerStatus.kind">
        <span class="osb-icon">{{ ownerStatus.icon }}</span>
        <div class="osb-text">
          <div class="osb-title">{{ ownerStatus.title }}</div>
          <div class="osb-desc">{{ ownerStatus.desc }}</div>
        </div>
        <el-button
          v-if="canResubmit"
          type="primary"
          size="small"
          :loading="resubmitting"
          class="osb-action"
          @click="handleResubmit"
        >重新提交审核</el-button>
      </div>
      <!-- 其他人看未公开视频：不渲染播放器，只给状态提示（后端 stream 也不放行） -->
      <div v-if="unavailable" class="player-unavailable">
        <div class="pu-icon">{{ unavailableIcon }}</div>
        <div class="pu-title">{{ unavailableTitle }}</div>
        <p class="pu-desc">{{ unavailableDesc }}</p>
        <el-button
          v-if="canResubmit"
          type="primary"
          size="small"
          :loading="resubmitting"
          class="pu-action"
          @click="handleResubmit"
        >重新提交审核</el-button>
      </div>
      <div v-else class="player-section" ref="playerSection" :class="{ 'controls-visible': controlsVisible }">
        <video
          ref="videoPlayer"
          class="video-player"
          :src="videoUrl"
          :poster="video.thumbnail || ''"
          preload="metadata"
          @click="handleVideoClick"
          @pointerdown="onVideoPointerDown"
          @pointerup="endLongPress"
          @pointercancel="endLongPress"
          @pointerleave="endLongPress"
          @contextmenu.prevent
          @timeupdate="onTimeUpdate"
          @loadedmetadata="onLoadedMetadata"
          @play="onPlay"
          @pause="onPause"
          @ended="onEnded"
          @enterpictureinpicture="onPiPChange"
          @leavepictureinpicture="onPiPChange"
          @error="onVideoError"
        ></video>
        <!-- 源文件缺失/解码失败时的兜底提示 -->
        <div v-if="videoError" class="video-error-mask">
          <div class="vem-icon">⚠</div>
          <p class="vem-text">视频文件无法播放</p>
          <p class="vem-sub">源文件可能已丢失或损坏，请联系上传者重新上传</p>
        </div>
        <!-- 弹幕渲染层 -->
        <DanmakuLayer :video-el="videoPlayer" :danmakus="danmakuList" :settings="danmakuSettings" />
        <!-- 长按画面临的临时倍速提示 -->
        <div v-if="longPressActive" class="long-press-indicator">2x 倍速中</div>

        <!-- 自定义视频控制栏 -->
        <div class="video-controls" @click.stop="onControlsInteract">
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
              <button class="vc-btn vc-rate-btn" @click.stop="toggleRateMenu">{{ rateLabel }}</button>
              <div v-if="rateMenuOpen" class="rate-menu" @click.stop>
                <button
                  v-for="r in PLAYBACK_RATES"
                  :key="r"
                  class="rate-item"
                  :class="{ active: r === playbackRate }"
                  @click="setPlaybackRate(r)"
                >{{ r }}x</button>
              </div>
              <button class="vc-btn" @click="toggleDanmaku">
                {{ danmakuSettings.enabled ? '👁' : '👁‍🗨' }}
              </button>
              <button class="vc-btn" @click="showDanmakuSettings = !showDanmakuSettings">⚙</button>
              <button class="vc-btn vc-pip-btn" @click="togglePiP">📺</button>
              <button class="vc-btn vc-web-fs-btn" @click="toggleWebFullscreen">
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
          <div v-if="showDanmakuSettings" class="danmaku-settings-backdrop" @click="showDanmakuSettings = false"></div>
        </transition>
        <transition name="danmaku-fade">
          <div v-if="showDanmakuSettings" class="danmaku-settings-panel">
            <div class="settings-head">
              <span class="settings-title">弹幕设置</span>
              <button class="settings-close" title="关闭" @click="showDanmakuSettings = false">✕</button>
            </div>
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
        <h1 class="video-title">
          <span v-if="isOwnUploader && video.visibility === 'PRIVATE'" class="private-badge">🔒 私密</span>
          {{ video.title || '加载中...' }}
        </h1>
        <div class="video-stats">
          <el-tooltip
            v-if="isOwnUploader"
            :disabled="!flipDisabledReason"
            :content="flipDisabledReason"
            placement="top"
          >
            <span>
              <el-button
                size="small"
                :type="video.visibility === 'PRIVATE' ? 'primary' : 'warning'"
                plain
                :loading="flipping"
                :disabled="!!flipDisabledReason"
                class="visibility-toggle"
                @click="handleFlipVisibility"
              >{{ video.visibility === 'PRIVATE' ? '转公开' : '设私密' }}</el-button>
            </span>
          </el-tooltip>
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
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../api/request'
import { createPreviewTicket, flipVisibility } from '../api/video'
import { flipToPublicDisabledReason } from '../utils/visibility'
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

// 触屏设备没有 hover，控制条改为「轻点画面切换显示/隐藏」
const controlsVisible = ref(false)
// 视频源加载/解码失败（例如源文件丢失）：显示兜底提示，而不是一片空白
const videoError = ref(false)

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

// ===== 预审核：待审核 / 已驳回 / 已下架 的视频对其他人不播放，只显示状态 =====
// 作者本人例外：能播放自己的视频（状态用顶部横幅说明），播放地址带后端签发的预览凭证
const ownerPreviewTicket = ref('')
const ownerPreviewRetried = ref(false)
const isOwnerPending = computed(() => isOwnUploader.value && video.value?.reviewStatus === 'PENDING')

const ownerStatus = computed(() => {
  const v = video.value
  if (!v || v.id == null || !isOwnUploader.value) return null
  if (v.isHidden === 1) {
    return {
      kind: 'hidden',
      icon: '🚫',
      title: '该视频已下架',
      desc: v.hideReason ? `下架原因：${v.hideReason}（只有你能看到这一页）` : '该视频已被管理员下架，只有你能看到这一页。'
    }
  }
  if (v.reviewStatus === 'REJECTED') {
    return {
      kind: 'rejected',
      icon: '⚠',
      title: '审核未通过',
      desc: v.reviewReason ? `驳回原因：${v.reviewReason}（修改后可以重新提交）` : '该视频未通过审核，修改后可以重新提交。'
    }
  }
  if (v.reviewStatus === 'PENDING') {
    return {
      kind: 'pending',
      icon: '⏳',
      title: '审核中',
      desc: '只有你能看到这条视频，管理员审核通过后才会公开。'
    }
  }
  if (v.visibility === 'PRIVATE') {
    return {
      kind: 'private',
      icon: '🔒',
      title: '私密视频',
      desc: '只有你能看到这条视频，可在标题下方将其转公开。'
    }
  }
  return null
})

const unavailable = computed(() => {
  const v = video.value
  if (!v || v.id == null) return false
  // 作者本人不拦截：自己的视频（待审/驳回/下架）都能播放，状态由顶部横幅提示
  if (isOwnUploader.value) return false
  return v.isHidden === 1 || (v.reviewStatus != null && v.reviewStatus !== 'APPROVED')
})

const unavailableIcon = computed(() => {
  const v = video.value
  if (v.reviewStatus === 'REJECTED') return '⚠'
  if (v.isHidden === 1) return '🚫'
  return '⏳'
})

const unavailableTitle = computed(() => {
  const v = video.value
  if (v.reviewStatus === 'REJECTED') return '审核未通过'
  if (v.isHidden === 1) return '该视频已下架'
  return '视频审核中'
})

const unavailableDesc = computed(() => {
  const v = video.value
  if (v.reviewStatus === 'REJECTED') {
    return v.reviewReason ? `驳回原因：${v.reviewReason}` : '该视频未通过审核，目前只有你本人能看到这一页。'
  }
  if (v.isHidden === 1) {
    return v.hideReason ? `下架原因：${v.hideReason}` : '该视频已被管理员下架，其他人看不到它。'
  }
  return '管理员审核通过后，其他人就能看到了；现在只有你本人能预览这条视频。'
})

// 已驳回的视频允许作者本人重新提交审核（内容治理闭环里「驳回不是终点」）
const resubmitting = ref(false)
const canResubmit = computed(() => video.value?.reviewStatus === 'REJECTED' && isOwnUploader.value)

async function handleResubmit() {
  if (!video.value || resubmitting.value) return
  resubmitting.value = true
  try {
    await request.post(`/videos/${video.value.id}/resubmit`)
    ElMessage.success('已重新提交审核，审核通过后其他人就能看到')
    video.value.reviewStatus = 'PENDING'
    video.value.reviewReason = null
  } catch (e) { /* 拦截器已处理 */ } finally {
    resubmitting.value = false
  }
}

// ===== 可见性开关（ch29：仅作者本人显示） =====

const flipping = ref(false)

// 转公开前置条件与后端一致：审核通过且未下架（设私密始终允许）
const flipDisabledReason = computed(() => {
  const v = video.value
  if (!v || !isOwnUploader.value || v.visibility !== 'PRIVATE') return ''
  return flipToPublicDisabledReason(v)
})

async function handleFlipVisibility() {
  const v = video.value
  if (!v || flipping.value) return
  const toPublic = v.visibility === 'PRIVATE'
  const actionText = toPublic ? '转公开' : '设私密'
  try {
    await ElMessageBox.confirm(
      toPublic
        ? `确定要将「${v.title}」转为公开吗？转公开后所有人都能看到它。`
        : `确定要将「${v.title}」设为私密吗？设为私密后仅自己可见，且会自动移出所在合集。`,
      actionText,
      { type: 'warning', confirmButtonText: `确认${actionText}`, cancelButtonText: '取消' }
    )
  } catch {
    return // 用户取消
  }
  flipping.value = true
  try {
    await flipVisibility(v.id, toPublic ? 'PUBLIC' : 'PRIVATE')
    v.visibility = toPublic ? 'PUBLIC' : 'PRIVATE'
    ElMessage.success(toPublic ? '视频已转公开' : '视频已设为私密')
    // 转私密后裸流地址立即失效，需要申请预览凭证才能继续播放
    if (!toPublic) loadOwnerPreviewTicket()
  } catch (e) { /* 拦截器已处理 */ } finally {
    flipping.value = false
  }
}

const videoUrl = computed(() => {
  // 作者预览未公开视频：地址带 5 分钟有效的 ticket（<video src> 带不了 JWT）
  if (ownerPreviewTicket.value) {
    return `/api/videos/${route.params.id}/stream?ticket=${ownerPreviewTicket.value}`
  }
  return `/api/videos/${route.params.id}/stream`
})

/** 作者预览自己的待审/驳回/下架视频：申请一个短期播放凭证。 */
async function loadOwnerPreviewTicket() {
  try {
    const res = await createPreviewTicket(route.params.id)
    ownerPreviewTicket.value = res.data?.ticket || ''
  } catch (e) {
    // 拿不到凭证就退回公开流（公开视频照样能播）
    ownerPreviewTicket.value = ''
  }
}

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
  ownerPreviewTicket.value = ''
  ownerPreviewRetried.value = false
  try {
    const res = await request.get(`/videos/${route.params.id}`)
    if (res.code === 200) {
      video.value = res.data
      // 作者本人看自己的未公开视频（未过审或私密，ch29）：申请预览凭证，播放地址随后带 ticket
      if (res.data.uploaderId === userStore.userId &&
          (res.data.reviewStatus !== 'APPROVED' || res.data.visibility === 'PRIVATE')) {
        loadOwnerPreviewTicket()
      }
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
  // 点空白处关闭倍速菜单
  document.addEventListener('click', onDocumentClick)
})

onUnmounted(() => {
  if (ws) {
    ws.close()
    ws = null
  }
  document.removeEventListener('fullscreenchange', handleFullscreenChange)
  document.removeEventListener('leavepictureinpicture', onPiPChange)
  document.removeEventListener('keydown', onKeydown)
  document.removeEventListener('click', onDocumentClick)
  clearControlsTimer()
  clearTimeout(longPressTimer)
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
function onVideoError() {
  // 作者预览凭证 5 分钟过期后，继续播放会报错：换新凭证并重新加载一次
  if (ownerPreviewTicket.value && !ownerPreviewRetried.value) {
    ownerPreviewRetried.value = true
    loadOwnerPreviewTicket().then(() => {
      nextTick(() => {
        if (videoPlayer.value) {
          videoPlayer.value.load()
        }
      })
    })
    return
  }
  videoError.value = true
}
function onLoadedMetadata(e) {
  videoError.value = false
  duration.value = e.target.duration
  // 同步初始音量设置到 video 元素
  e.target.volume = volumeSettings.value.volume
  e.target.muted = volumeSettings.value.muted
  // 恢复上次选择的倍速
  e.target.playbackRate = playbackRate.value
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

// ===== 控制条自动隐藏（触屏）=====
const CONTROL_HIDE_DELAY = 3000
let controlsTimer = null

function clearControlsTimer() {
  if (controlsTimer) {
    clearTimeout(controlsTimer)
    controlsTimer = null
  }
}

// 重新计时：无操作 3 秒后收起控制条
function scheduleHideControls() {
  clearControlsTimer()
  // 弹幕设置浮层 / 倍速菜单打开时先不收，避免正在操作时控制条消失
  if (showDanmakuSettings.value || rateMenuOpen.value) return
  controlsTimer = setTimeout(() => {
    controlsVisible.value = false
    controlsTimer = null
  }, CONTROL_HIDE_DELAY)
}

// 操作控制条时顺延收起时间
function onControlsInteract() {
  if (controlsVisible.value) scheduleHideControls()
}

// 点击画面：桌面端点击 = 暂停/播放；触屏端点击 = 切换控制条
function handleVideoClick() {
  // 长按倍速松手时产生的 click 要吃掉，否则控制条会跟着切换
  if (suppressNextClick) {
    suppressNextClick = false
    return
  }
  // 每次点击实时判断，避免在 DevTools 里切换设备模式后状态过期
  if (window.matchMedia('(hover: none)').matches) {
    if (controlsVisible.value) {
      controlsVisible.value = false
      clearControlsTimer()
    } else {
      controlsVisible.value = true
      scheduleHideControls()
    }
  } else {
    togglePlay()
  }
}

// ===== 播放倍速 =====
const PLAYBACK_RATES = [0.5, 0.75, 1, 1.25, 1.5, 2]
const playbackRate = ref(Number(localStorage.getItem('playbackRate')) || 1)
const rateMenuOpen = ref(false)
const rateLabel = computed(() => `${playbackRate.value}x`)

function toggleRateMenu() {
  rateMenuOpen.value = !rateMenuOpen.value
  if (rateMenuOpen.value) scheduleHideControls()
}

function setPlaybackRate(rate) {
  playbackRate.value = rate
  rateMenuOpen.value = false
  if (videoPlayer.value) {
    videoPlayer.value.playbackRate = rate
  }
  try {
    localStorage.setItem('playbackRate', String(rate))
  } catch (e) {
    // 隐私模式下 localStorage 可能不可用，忽略即可
  }
  scheduleHideControls()
}

// 点击倍速菜单以外的地方关闭菜单
function onDocumentClick(e) {
  if (!rateMenuOpen.value) return
  if (e.target.closest && e.target.closest('.rate-menu, .vc-rate-btn')) return
  rateMenuOpen.value = false
}

// ===== 长按画面临时 2 倍速（触屏）=====
const LONG_PRESS_DELAY = 400
const LONG_PRESS_RATE = 2
const longPressActive = ref(false)
let longPressTimer = null
let suppressNextClick = false
let rateBeforeLongPress = 1

function onVideoPointerDown(e) {
  // 只处理触屏，鼠标按下仍保持原来的点击暂停/播放
  if (e.pointerType !== 'touch') return
  clearTimeout(longPressTimer)
  longPressTimer = setTimeout(() => {
    const el = videoPlayer.value
    if (!el) return
    rateBeforeLongPress = el.playbackRate
    el.playbackRate = LONG_PRESS_RATE
    longPressActive.value = true
    // 松手后会冒泡出一个 click，避免它把控制条又切一次
    suppressNextClick = true
  }, LONG_PRESS_DELAY)
}

function endLongPress(e) {
  if (e && e.pointerType && e.pointerType !== 'touch') return
  clearTimeout(longPressTimer)
  longPressTimer = null
  if (!longPressActive.value) return
  longPressActive.value = false
  const el = videoPlayer.value
  if (el) el.playbackRate = rateBeforeLongPress
}

// 弹幕设置 / 倍速菜单开合时暂停自动收起计时，关闭后重新计时
watch([showDanmakuSettings, rateMenuOpen], ([settingsOpen, rateOpen]) => {
  if (settingsOpen || rateOpen) {
    clearControlsTimer()
  } else if (controlsVisible.value) {
    scheduleHideControls()
  }
})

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

  // [ / ] 降低 / 提高倍速
  if (e.key === '[' || e.key === ']') {
    const tag = e.target.tagName
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'BUTTON' || e.target.isContentEditable) {
      return
    }
    e.preventDefault()
    const cur = PLAYBACK_RATES.indexOf(playbackRate.value)
    const idx = cur === -1 ? PLAYBACK_RATES.indexOf(1) : cur
    const next = e.key === ']'
      ? Math.min(PLAYBACK_RATES.length - 1, idx + 1)
      : Math.max(0, idx - 1)
    if (PLAYBACK_RATES[next] !== playbackRate.value) {
      setPlaybackRate(PLAYBACK_RATES[next])
    }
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
  min-height: 100svh;
}

/* 主区域 */
.main-area {
  flex: 1;
  min-width: 0;
}
.player-section {
  position: relative;
  background: var(--yt-player-bg);
  border-radius: 12px;
  overflow: hidden;
  margin-bottom: 16px;
}
.video-player {
  width: 100%;
  aspect-ratio: 16/9;
  display: block;
  background: var(--yt-player-bg);
  -webkit-touch-callout: none; /* 长按倍速时不要弹出 iOS 的存图/复制菜单 */
  -webkit-user-select: none;
  user-select: none;
}

/* 待审核 / 已驳回 / 已下架：用占位卡片替代播放器 */
.player-unavailable {
  width: 100%;
  aspect-ratio: 16/9;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 24px;
  box-sizing: border-box;
  border-radius: 12px;
  background: var(--yt-hover-bg);
  text-align: center;
}

/* 作者看自己的未公开视频：播放器照常渲染，顶部一条状态横幅说清处境 */
.owner-status-banner {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 14px;
  margin-bottom: 10px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.5;
}

.osb-pending {
  background: var(--yt-status-warn-bg);
  border: 1px solid var(--yt-status-warn-border);
  color: var(--yt-status-warn-fg-alt);
}

.osb-rejected {
  background: var(--yt-status-danger-bg-alt);
  border: 1px solid var(--yt-status-danger-border);
  color: var(--yt-status-danger-fg);
}

.osb-hidden {
  background: var(--yt-bg-inset);
  border: 1px solid var(--yt-osb-hidden-border);
  color: var(--yt-osb-hidden-text);
}

.osb-private {
  background: var(--yt-status-info-bg);
  border: 1px solid var(--yt-status-info-border);
  color: var(--yt-status-info-fg);
}

.osb-icon {
  font-size: 16px;
  line-height: 1.4;
}

.osb-text {
  flex: 1;
  min-width: 0;
}

.osb-title {
  font-weight: 600;
}

.osb-desc {
  font-size: 12px;
  opacity: 0.85;
}

.pu-icon {
  font-size: 40px;
  line-height: 1;
}

.pu-title {
  font-size: 18px;
  font-weight: 600;
  color: var(--yt-text-primary);
}

.pu-desc {
  margin: 0;
  max-width: 460px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--yt-text-secondary);
}

/* 视频源缺失/解码失败的兜底提示 */
.video-error-mask {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  background: rgba(0, 0, 0, 0.82);
  color: var(--yt-dark-text);
  text-align: center;
  padding: 24px;
  box-sizing: border-box;
  z-index: 3;
  pointer-events: none;
}

.vem-icon {
  font-size: 34px;
  line-height: 1;
}

.vem-text {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
}

.vem-sub {
  margin: 0;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.75);
}

/* 长按倍速提示 */
.long-press-indicator {
  position: absolute;
  top: 12px;
  left: 12px;
  padding: 4px 10px;
  background: rgba(0, 0, 0, 0.7);
  color: var(--yt-dark-text);
  font-size: 12px;
  font-weight: 600;
  border-radius: 999px;
  z-index: 11;
  pointer-events: none;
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
  /* visibility 一起过渡：隐藏时先淡出再停止合成（玻璃层不白白耗 GPU），显示时立即可见 */
  visibility: hidden;
  transition: opacity 0.3s, visibility 0.3s;
  z-index: 10;
}
/* 有鼠标的设备：悬停显示；触屏设备没有真正的 hover，只认 .controls-visible */
@media (hover: hover) and (pointer: fine) {
  .player-section:hover .video-controls {
    opacity: 1;
    visibility: visible;
  }
}
.player-section:fullscreen .video-controls,
.player-section:fullscreen .video-controls,
.player-section.controls-visible .video-controls {
  opacity: 1;
  visibility: visible;
}
/* 液态玻璃（ch32）：毛玻璃只作用于背景层（::before），按钮和进度条不受影响；
   mask 让模糊度随渐变淡出，避免玻璃区域顶端出现硬边。 */
@supports (backdrop-filter: blur(1px)) {
  .video-controls::before {
    content: '';
    position: absolute;
    inset: 0;
    z-index: -1;
    pointer-events: none;
    -webkit-backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    -webkit-mask-image: linear-gradient(transparent, black);
    mask-image: linear-gradient(transparent, black);
    box-shadow: inset 0 0 0 1px var(--yt-glass-border);
  }
}
.vc-btn {
  color: var(--yt-dark-text);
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
  color: var(--yt-dark-text);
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
  background: var(--yt-red);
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
/* 倍速按钮 + 弹出菜单 */
.vc-right {
  position: relative;
}
.vc-rate-btn {
  font-size: 13px;
  font-weight: 600;
  min-width: 38px;
  padding: 4px 2px;
}
.rate-menu {
  position: absolute;
  bottom: calc(100% + 8px);
  right: 0;
  display: flex;
  gap: 2px;
  padding: 6px 8px;
  background: rgba(0, 0, 0, 0.85);
  border-radius: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.35);
  z-index: 12;
  white-space: nowrap;
}
.rate-item {
  background: none;
  border: none;
  color: rgba(255, 255, 255, 0.75);
  font-size: 13px;
  padding: 4px 7px;
  border-radius: 6px;
  cursor: pointer;
  transition: background 0.2s, color 0.2s;
}
.rate-item:hover {
  background: rgba(255, 255, 255, 0.15);
  color: var(--yt-dark-text);
}
.rate-item.active {
  color: var(--yt-link);
  font-weight: 600;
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
  color: var(--yt-dark-text);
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
  background: var(--yt-red);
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
  background: var(--yt-bg-surface);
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
.danmaku-settings-backdrop {
  position: absolute;
  inset: 0;
  z-index: 9;
}
.settings-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.settings-title {
  color: var(--yt-dark-text);
  font-size: 13px;
  font-weight: 600;
}
.settings-close {
  background: none;
  border: none;
  color: rgba(255, 255, 255, 0.7);
  font-size: 14px;
  line-height: 1;
  padding: 2px 4px;
  margin: -2px -4px -2px 0;
  cursor: pointer;
  border-radius: 4px;
  transition: color 0.2s, background 0.2s;
}
.settings-close:hover {
  color: var(--yt-dark-text);
  background: rgba(255, 255, 255, 0.15);
}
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
/* 玻璃化（ch32）：不支持的浏览器保持上面的实色 */
@supports (backdrop-filter: blur(1px)) {
  .danmaku-settings-panel {
    background: var(--yt-glass-bg);
    -webkit-backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    box-shadow: inset 0 0 0 1px var(--yt-glass-border), 0 4px 20px rgba(0, 0, 0, 0.3);
  }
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
  color: var(--yt-dark-text);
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
@supports (backdrop-filter: blur(1px)) {
  .danmaku-fullscreen-bar {
    background: var(--yt-glass-bg);
    -webkit-backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    backdrop-filter: blur(var(--yt-glass-blur)) saturate(var(--yt-glass-saturate));
    box-shadow: inset 0 0 0 1px var(--yt-glass-border);
  }
}
.fs-danmaku-toggle,
.fs-danmaku-settings {
  color: var(--yt-dark-text);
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
  color: var(--yt-dark-text);
}
.danmaku-fs-input :deep(.el-input__wrapper:hover) {
  box-shadow: none;
}
.danmaku-fs-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: none;
}

/* 视频信息 */
.video-info {
  background: var(--yt-bg-surface);
  border-radius: 12px;
  padding: 20px 24px;
}
.video-title {
  font-size: 20px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0 0 8px 0;
  line-height: 28px;
}
.private-badge {
  display: inline-block;
  vertical-align: 2px;
  margin-right: 8px;
  padding: 1px 10px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
  line-height: 1.8;
  color: var(--yt-status-info-fg);
  background: var(--yt-status-info-bg);
  border: 1px solid var(--yt-status-info-border);
}
.video-stats {
  font-size: 14px;
  color: var(--yt-text-secondary);
  margin-bottom: 16px;
  display: flex;
  gap: 16px;
  align-items: center;
}
.visibility-toggle {
  margin-right: 4px;
}

/* 合集归属入口 */
.collection-entry {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: var(--yt-text-secondary);
  margin-bottom: 16px;
  padding: 8px 12px;
  background: var(--yt-chip-bg);
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
  width: fit-content;
}
.collection-entry:hover {
  background: var(--yt-chip-bg-hover);
  color: var(--yt-text-primary);
}
.ce-icon {
  font-size: 16px;
}
.ce-arrow {
  margin-left: 4px;
  font-size: 16px;
  color: #999; /* theme-keep: decor */
}
.collection-entry:hover .ce-arrow {
  color: var(--yt-text-primary);
}

/* 互动按钮栏 - YouTube 风格 */
.action-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 0;
  border-top: 1px solid var(--yt-border);
  border-bottom: 1px solid var(--yt-border);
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
  border: 1px solid var(--yt-border);
  border-radius: 18px;
  background: var(--yt-bg-surface);
  cursor: pointer;
  font-size: 13px;
  color: var(--yt-text-secondary);
  transition: all 0.2s;
}
.action-btn:hover {
  border-color: var(--yt-text-primary);
  color: var(--yt-text-primary);
  background: var(--yt-bg-page);
}
.action-btn.active {
  border-color: var(--yt-text-primary);
  color: var(--yt-text-primary);
  background: var(--yt-bg-surface-hover);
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
  border-top: 1px solid var(--yt-border);
  border-bottom: 1px solid var(--yt-border);
  margin-bottom: 16px;
}
.uploader-avatar {
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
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
  color: var(--yt-text-primary);
}
.uploader-name:hover {
  color: var(--yt-text-primary);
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
  background: var(--yt-bg-surface);
  border: 1px solid var(--yt-border);
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);
  padding: 6px 0;
  z-index: 20;
}
.collect-dropdown-title {
  font-size: 12px;
  color: var(--yt-text-secondary);
  padding: 4px 12px;
}
.collect-group-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  font-size: 13px;
  color: var(--yt-text-primary);
  cursor: pointer;
  transition: background 0.2s;
}
.collect-group-item:hover {
  background: var(--yt-bg-surface-hover);
}
.collected-mark {
  color: var(--yt-text-primary);
}
.add-group {
  color: var(--yt-text-primary);
  border-top: 1px solid var(--yt-border);
  margin-top: 4px;
}

/* 上传者粉丝/关注数 */
.uploader-counts {
  font-size: 12px;
  color: var(--yt-text-secondary);
  margin-top: 2px;
}

/* 简介 */
.video-desc {
  margin-bottom: 16px;
}
.desc-label {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin-bottom: 8px;
}
.desc-content {
  position: relative;
}
.desc-text {
  font-size: 14px;
  color: var(--yt-text-secondary);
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
  color: var(--yt-text-secondary);
  font-size: 13px;
  cursor: pointer;
  padding: 4px 0;
}
.desc-content:not(.expanded) .desc-toggle {
  display: inline;
}

/* 评论区 */
.comment-section {
  border-top: 1px solid var(--yt-border);
  padding-top: 16px;
}
.comment-title {
  font-size: 16px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0 0 16px 0;
}
.comment-count {
  font-size: 14px;
  color: var(--yt-text-secondary);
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
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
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
  color: var(--yt-text-secondary);
  font-size: 14px;
  margin-bottom: 24px;
}
.login-hint a {
  color: var(--yt-text-primary);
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
  color: var(--yt-text-primary);
  margin-bottom: 4px;
}
.comment-text {
  font-size: 14px;
  color: var(--yt-text-primary);
  line-height: 22px;
  margin-bottom: 4px;
}
.comment-time {
  font-size: 12px;
  color: var(--yt-text-secondary);
}
.comment-empty {
  text-align: center;
  padding: 40px 0;
  color: var(--yt-text-secondary);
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
  color: var(--yt-text-primary);
  margin: 0 0 12px 0;
}
.related-list {
  background: var(--yt-bg-surface);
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
  background: var(--yt-bg-surface-hover);
}
.related-thumb {
  width: 168px;
  height: 94px;
  border-radius: 8px;
  background: var(--yt-border);
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.thumb-placeholder {
  color: var(--yt-text-muted);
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
  color: var(--yt-text-primary);
  line-height: 20px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.related-uploader {
  font-size: 12px;
  color: var(--yt-text-secondary);
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.related-uploader:hover {
  color: var(--yt-text-primary);
}
.related-avatar {
  flex-shrink: 0;
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
  font-size: 9px;
}
.related-views {
  font-size: 12px;
  color: var(--yt-text-secondary);
}
.related-empty {
  text-align: center;
  padding: 40px 0;
  color: var(--yt-text-secondary);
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

/* 移动端控制栏：弹幕发送独占一行，避免把右侧功能键挤出播放器外 */
@media (max-width: 640px) {
  .video-controls {
    padding: 6px 10px;
  }
  .vc-buttons {
    flex-wrap: wrap;
    gap: 6px;
  }
  .vc-center {
    order: -1;
    flex: 0 0 100%;
    max-width: none;
    margin: 0;
    gap: 6px;
  }
  .vc-danmaku-input {
    flex: 1;
    width: auto;
    min-width: 0;
  }
  .vc-left,
  .vc-right {
    gap: 6px;
  }
  .vc-btn {
    font-size: 18px;
    padding: 2px 4px;
  }
  .vc-time {
    font-size: 11px;
  }
  .vc-pip-btn,
  .vc-web-fs-btn {
    display: none; /* 移动端浏览器普遍不支持画中画 / 网页全屏，先腾出宽度 */
  }
  .vc-rate-btn {
    font-size: 12px;
    min-width: 34px;
  }
  .rate-menu {
    padding: 5px 6px;
    gap: 0;
  }
  .rate-item {
    font-size: 12px;
    padding: 4px 6px;
  }
}
</style>
