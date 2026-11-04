<template>
  <div class="yt-video-card" @click="$router.push(`/video/${video.id}`)">
    <!-- 缩略图区域 -->
    <div class="thumbnail-wrapper">
      <div class="thumbnail-placeholder" v-if="!video.thumbnail">
        <svg width="48" height="48" viewBox="0 0 24 24" fill="currentColor">
          <path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2zm7 3v10l8-5z"/>
        </svg>
      </div>
      <img v-else :src="video.thumbnail" class="thumbnail" :alt="video.title" loading="lazy" />
      <!-- 时长标签 -->
      <span class="duration" v-if="video.duration">{{ formatDuration(video.duration) }}</span>
    </div>
    <!-- 信息区域：YouTube 风格横向布局 -->
    <div class="card-info">
      <el-avatar :size="36" class="channel-avatar" @click.stop="$router.push(`/user/${video.uploaderId}`)">
        <img v-if="video.uploaderAvatar" :src="video.uploaderAvatar" class="avatar-img" />
        <template v-else>{{ (video.uploaderName || '?').charAt(0).toUpperCase() }}</template>
      </el-avatar>
      <div class="info-text">
        <h3 class="title" v-html="displayTitle"></h3>
        <div class="channel-name" @click.stop="$router.push(`/user/${video.uploaderId}`)">
          {{ video.uploaderName || '未知用户' }}
        </div>
        <div class="stats">
          <span>{{ formatViews(video.views) }} 次观看</span>
          <span class="dot">·</span>
          <span>{{ formatTime(video.createdAt) }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { highlight } from '../utils/highlight'

const props = defineProps({
  video: {
    type: Object,
    required: true
  },
  highlightKeyword: {
    type: String,
    default: ''
  }
})

const displayTitle = computed(() => highlight(props.video.title, props.highlightKeyword))

function formatDuration(seconds) {
  const mins = Math.floor(seconds / 60)
  const secs = seconds % 60
  return `${mins}:${secs.toString().padStart(2, '0')}`
}

function formatViews(views) {
  if (!views) return 0
  if (views >= 10000) return `${(views / 10000).toFixed(1)}万`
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
  return `${date.getMonth() + 1}月${date.getDate()}日`
}
</script>

<style scoped>
.yt-video-card {
  display: flex;
  flex-direction: column;
  cursor: pointer;
  transition: transform 0.2s;
  border-radius: 12px;
  overflow: hidden;
}
.yt-video-card:hover {
  transform: scale(1.02);
}
.yt-video-card:hover .title {
  color: #0f0f0f;
}

/* 缩略图 */
.thumbnail-wrapper {
  position: relative;
  width: 100%;
  aspect-ratio: 16/9;
  background: #e5e5e5;
  border-radius: 12px;
  overflow: hidden;
}
.thumbnail {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.thumbnail-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #e5e5e5, #d0d0d0);
  color: #999;
}
.duration {
  position: absolute;
  bottom: 8px;
  right: 8px;
  background: rgba(0, 0, 0, 0.8);
  color: #fff;
  font-size: 12px;
  font-weight: 500;
  padding: 1px 6px;
  border-radius: 4px;
  line-height: 1.6;
}

/* 信息区域 */
.card-info {
  display: flex;
  gap: 12px;
  padding: 12px 0;
}
.channel-avatar {
  flex-shrink: 0;
  border-radius: 50%;
  cursor: pointer;
}
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.info-text {
  flex: 1;
  min-width: 0;
}
.title {
  font-size: 14px;
  font-weight: 500;
  line-height: 20px;
  margin: 0 0 4px 0;
  color: #0f0f0f;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.channel-name {
  font-size: 12px;
  color: #606060;
  margin-bottom: 2px;
  cursor: pointer;
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.channel-name:hover {
  color: #0f0f0f;
}
.stats {
  font-size: 12px;
  color: #606060;
  display: flex;
  align-items: center;
  gap: 4px;
}
.dot {
  color: #909090;
}

/* 搜索高亮 - YouTube 风格红色 */
:deep(.search-highlight) {
  color: #FF0000;
  background: transparent;
  font-weight: 600;
}

/* 移动端适配 */
@media (max-width: 640px) {
  .yt-video-card {
    border-radius: 8px;
  }
  .thumbnail-wrapper {
    border-radius: 8px;
  }
  .card-info {
    gap: 8px;
    padding: 8px 0;
  }
  .channel-avatar {
    width: 28px !important;
    height: 28px !important;
  }
  .title {
    font-size: 13px;
    line-height: 18px;
    -webkit-line-clamp: 2;
  }
  .channel-name, .stats {
    font-size: 11px;
  }
  .duration {
    font-size: 11px;
    bottom: 4px;
    right: 4px;
  }
}
</style>
