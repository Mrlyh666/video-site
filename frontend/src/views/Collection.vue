<template>
  <div class="collection-page" v-if="collection">
    <!-- 头部区域 -->
    <div class="collection-header">
      <div class="ch-cover" :style="coverStyle">
        <div class="ch-cover-placeholder" v-if="!collection.coverThumbnail">📦</div>
      </div>
      <div class="ch-info">
        <div class="ch-name-row">
          <h1 class="ch-name">{{ collection.name }}</h1>
          <span class="ch-count">{{ collection.videoCount }} 个视频</span>
        </div>
        <p class="ch-desc" v-if="collection.description">{{ collection.description }}</p>
        <div class="ch-meta">
          <span class="ch-uploader" @click="goUser(collection.userId)">
            <el-avatar :size="24" :src="userAvatar">
              <template v-if="!userAvatar">{{ (collection.uploaderName || '?').charAt(0).toUpperCase() }}</template>
            </el-avatar>
            {{ collection.uploaderName }}
          </span>
          <el-button size="small" @click="router.push('/')">返回首页</el-button>
        </div>
      </div>
    </div>

    <!-- 视频网格 -->
    <div class="collection-videos">
      <div v-if="videos.length === 0" class="empty-state">
        <div class="empty-icon">📦</div>
        <p>该合集暂无视频</p>
      </div>
      <div v-else class="video-grid">
        <VideoCard v-for="v in videos" :key="v.id" :video="v" />
      </div>
    </div>
  </div>
  <div v-else class="loading">
    <el-skeleton :rows="5" animated />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import * as collectionApi from '../api/collection'
import VideoCard from '../components/VideoCard.vue'

const route = useRoute()
const router = useRouter()

const collection = ref(null)
const videos = ref([])

const coverStyle = computed(() => {
  if (collection.value?.coverThumbnail) {
    return { backgroundImage: `url(${collection.value.coverThumbnail})` }
  }
  return {}
})

const userAvatar = ref('')

async function fetchCollection() {
  const id = Number(route.params.id)
  if (!id) return
  try {
    const res = await collectionApi.getCollectionDetail(id)
    if (res.code === 200) {
      collection.value = res.data
    } else {
      ElMessage.error(res.message || '合集不存在')
    }
  } catch (e) {
    ElMessage.error('加载合集信息失败')
  }
  try {
    const res = await collectionApi.getCollectionVideos(id)
    if (res.code === 200) {
      videos.value = res.data || []
    }
  } catch (e) {
    videos.value = []
  }
}

function goUser(userId) {
  router.push(`/user/${userId}`)
}

onMounted(fetchCollection)

watch(() => route.params.id, () => {
  collection.value = null
  videos.value = []
  fetchCollection()
})
</script>

<style scoped>
.collection-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 24px 24px 40px;
}

/* 头部区域 */
.collection-header {
  display: flex;
  gap: 24px;
  margin-bottom: 32px;
  background: var(--yt-bg-surface);
  border-radius: 12px;
  padding: 24px;
  border: 1px solid var(--yt-border);
}
.ch-cover {
  width: 240px;
  height: 135px;
  border-radius: 8px;
  overflow: hidden;
  flex-shrink: 0;
  background: var(--yt-bg-placeholder);
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ch-cover-placeholder {
  font-size: 48px;
}
.ch-info {
  flex: 1;
  display: flex;
  flex-direction: column;
}
.ch-name-row {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 8px;
}
.ch-name {
  font-size: 22px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0;
}
.ch-count {
  font-size: 14px;
  color: var(--yt-text-secondary);
}
.ch-desc {
  font-size: 14px;
  color: var(--yt-text-secondary);
  margin: 0 0 16px 0;
  line-height: 1.6;
}
.ch-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
}
.ch-uploader {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  color: var(--yt-text-primary);
  cursor: pointer;
}
.ch-uploader:hover {
  text-decoration: underline;
}

/* 视频网格 - YouTube 风格 */
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--yt-grid-min), 1fr));
  gap: var(--yt-grid-gap);
}

/* 空状态 */
.empty-state {
  text-align: center;
  padding: 60px 0;
  color: var(--yt-text-secondary);
}
.empty-icon {
  font-size: 48px;
  margin-bottom: 12px;
}

/* 加载 */
.loading {
  max-width: 600px;
  margin: 50px auto;
  padding: 0 20px;
}

@media (max-width: 768px) {
  .collection-header {
    flex-direction: column;
  }
  .ch-cover {
    width: 100%;
    height: 180px;
  }
  .video-grid {
    grid-template-columns: 1fr;
  }
}
</style>
