<template>
  <div class="yt-video-card" @click="$router.push(`/video/${video.id}`)">
    <!-- 缩略图区域 -->
    <div class="thumbnail-wrapper">
      <div class="thumbnail-placeholder" v-if="!video.thumbnail || thumbFailed">
        <svg width="48" height="48" viewBox="0 0 24 24" fill="currentColor">
          <path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2zm7 3v10l8-5z"/>
        </svg>
      </div>
      <img v-else :src="video.thumbnail" class="thumbnail" :alt="video.title" loading="lazy" @error="thumbFailed = true" />
      <!-- 时长标签 -->
      <span class="duration" v-if="video.duration">{{ formatDuration(video.duration) }}</span>
      <!-- 审核/上下架/私密状态：只在作者自己的列表里出现（公开列表不会有这些状态） -->
      <div v-if="statusTags.length" class="status-tags">
        <span v-for="t in statusTags" :key="t.key" class="status-tag" :class="`status-${t.key}`">{{ t.text }}</span>
      </div>
    </div>
    <!-- 信息区域：YouTube 风格横向布局 -->
    <div class="card-info">
      <el-avatar :size="36" class="channel-avatar" @click.stop="$router.push(`/user/${video.uploaderId}`)">
        <img v-if="video.uploaderAvatar && !avatarFailed" :src="video.uploaderAvatar" class="avatar-img" @error="avatarFailed = true" />
        <template v-else>{{ (video.uploaderName || '?').charAt(0).toUpperCase() }}</template>
      </el-avatar>
      <div class="info-text">
        <h3 class="title" v-html="displayTitle"></h3>
        <!-- ch27：视频标签（最多 3 个，超出不显示；无标签时不渲染） -->
        <div class="card-tags" v-if="visibleTags.length">
          <span v-for="t in visibleTags" :key="t" class="card-tag">{{ t }}</span>
        </div>
        <p class="desc-snippet" v-if="descriptionSnippet" v-html="descriptionSnippet"></p>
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
import { computed, ref } from 'vue'
import { highlight, snippet } from '../utils/highlight'
import { cardStatusTags } from '../utils/visibility'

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

// 封面文件缺失（404）时退回占位图，避免显示破图
const thumbFailed = ref(false)
// 头像文件缺失时退回首字母
const avatarFailed = ref(false)

const displayTitle = computed(() => highlight(props.video.title, props.highlightKeyword))

// 作者自己的列表里标注视频状态：待审核 / 已驳回 / 已下架，+ 私密（ch29，可与审核状态同时出现）
const statusTags = computed(() => cardStatusTags(props.video))

// 标题没命中、简介命中时，补一段带高亮的简介片段，让用户知道这条为什么被搜出来
const titleMatched = computed(() => {
  if (!props.highlightKeyword || !props.video.title) return false
  return String(props.video.title).toLowerCase().includes(props.highlightKeyword.toLowerCase())
})

const descriptionSnippet = computed(() => {
  if (titleMatched.value) return ''
  const part = snippet(props.video.description, props.highlightKeyword)
  return part ? highlight(part, props.highlightKeyword) : ''
})

// ch27：卡片上最多显示 3 个标签，多了会挤掉标题行
const visibleTags = computed(() => {
  const tags = props.video?.tags
  return Array.isArray(tags) ? tags.slice(0, 3) : []
})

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
  color: var(--yt-text-primary);
}

/* 缩略图 */
.thumbnail-wrapper {
  position: relative;
  width: 100%;
  aspect-ratio: 16/9;
  background: var(--yt-border);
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
  background: linear-gradient(135deg, var(--yt-border), var(--yt-dark-placeholder-end));
  color: #999; /* theme-keep: decor */
}
.duration {
  position: absolute;
  bottom: 8px;
  right: 8px;
  background: rgba(0, 0, 0, 0.8);
  color: var(--yt-dark-text);
  font-size: 12px;
  font-weight: 500;
  padding: 1px 6px;
  border-radius: 4px;
  line-height: 1.6;
}

/* 审核状态角标（作者自己的视频列表） */
.status-tags {
  position: absolute;
  top: 8px;
  left: 8px;
  display: flex;
  gap: 6px;
}
.status-tag {
  padding: 1px 8px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
  line-height: 1.8;
  color: var(--yt-dark-text);
}
.status-tag.status-pending {
  background: rgba(230, 145, 0, 0.92);
}
.status-tag.status-rejected,
.status-tag.status-hidden {
  background: rgba(200, 30, 30, 0.92);
}
.status-tag.status-private {
  background: rgba(80, 80, 80, 0.92);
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
  color: var(--yt-text-primary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.channel-name {
  font-size: 12px;
  color: var(--yt-text-secondary);
  margin-bottom: 2px;
  cursor: pointer;
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
/* 搜索结果里"为什么匹配"的简介片段 */
.desc-snippet {
  font-size: 12px;
  line-height: 18px;
  color: var(--yt-text-secondary);
  margin: 0 0 4px 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.channel-name:hover {
  color: var(--yt-text-primary);
}

/* ch27：视频标签小胶囊 */
.card-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin: 0 0 4px 0;
}
.card-tag {
  font-size: 11px;
  line-height: 16px;
  padding: 0 6px;
  border-radius: 8px;
  background: var(--yt-bg-surface-hover);
  color: var(--yt-text-secondary);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.stats {
  font-size: 12px;
  color: var(--yt-text-secondary);
  display: flex;
  align-items: center;
  gap: 4px;
}
.dot {
  color: var(--yt-text-muted);
}

/* 搜索高亮 - YouTube 风格红色 */
:deep(.search-highlight) {
  color: var(--yt-red);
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
