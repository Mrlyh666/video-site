<template>
  <div class="video-card" @click="$router.push(`/video/${video.id}`)">
    <div class="thumbnail-wrapper">
      <div class="thumbnail-placeholder" v-if="!video.thumbnail">
        <span class="duration" v-if="video.duration">{{ formatDuration(video.duration) }}</span>
      </div>
      <img v-else :src="video.thumbnail" class="thumbnail" :alt="video.title" loading="lazy" />
      <span class="duration" v-if="video.duration">{{ formatDuration(video.duration) }}</span>
      <span class="views-overlay">▶ {{ formatViews(video.views) }}</span>
    </div>
    <div class="info">
      <h3 class="title">{{ video.title }}</h3>
      <div class="uploader" @click.stop="$router.push(`/user/${video.uploaderId}`)">
        <el-avatar :size="20" class="uploader-avatar">
          <img v-if="video.uploaderAvatar" :src="video.uploaderAvatar" class="avatar-img" />
          <template v-else>{{ (video.uploaderName || '?').charAt(0).toUpperCase() }}</template>
        </el-avatar>
        <span class="uploader-name">{{ video.uploaderName || '未知用户' }}</span>
      </div>
      <div class="stats">
        <span class="time">{{ formatTime(video.createdAt) }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
defineProps({
  video: {
    type: Object,
    required: true
  }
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
  return `${date.getFullYear()}-${(date.getMonth() + 1).toString().padStart(2, '0')}-${date.getDate().toString().padStart(2, '0')}`
}
</script>

<style scoped>
.video-card {
  display: inline-block;
  vertical-align: top;
  width: 245px;
  margin: 0 12px 24px 0;
  cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s;
  border-radius: 6px;
}
.video-card:hover {
  transform: translateY(-4px);
  box-shadow: 0 4px 12px rgba(0,0,0,0.12);
}
.thumbnail-wrapper {
  position: relative;
  width: 100%;
  aspect-ratio: 16/9;
  background: #f4f5f7;
  border-radius: 4px;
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
  background: linear-gradient(135deg, #f4f5f7, #e8e9ec);
  font-size: 40px;
  color: #c0c4cc;
}
.duration {
  position: absolute;
  bottom: 4px;
  right: 4px;
  background: rgba(0, 0, 0, 0.7);
  color: #fff;
  font-size: 12px;
  padding: 1px 4px;
  border-radius: 2px;
  line-height: 1.4;
}
.views-overlay {
  position: absolute;
  bottom: 4px;
  left: 4px;
  color: #fff;
  font-size: 12px;
  text-shadow: 0 1px 2px rgba(0,0,0,0.6);
  line-height: 1.4;
}
.info {
  padding: 8px 4px 0;
}
.title {
  font-size: 14px;
  font-weight: 400;
  line-height: 20px;
  margin: 0 0 6px 0;
  color: #18191c;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.uploader {
  font-size: 12px;
  color: #9499a0;
  margin-bottom: 4px;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
}
.uploader:hover {
  color: #fb7299;
}
.uploader-avatar {
  flex-shrink: 0;
  background: #fb7299;
  color: #fff;
  font-size: 11px;
}
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.uploader-name {
  font-size: 12px;
  color: #9499a0;
}
.uploader:hover .uploader-name {
  color: #fb7299;
}
.stats {
  font-size: 12px;
  color: #9499a0;
  display: flex;
  align-items: center;
}
.time {
  font-size: 12px;
}
</style>
