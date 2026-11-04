<template>
  <div class="search-content">
    <!-- 搜索结果统计 -->
    <div v-if="searched" class="result-header">
      <span v-if="!keyword.trim()" class="result-count">全部视频（共 {{ totalVideos }} 个）</span>
      <span v-else class="result-count">搜索"{{ searchedKeyword }}"，找到 {{ totalVideos }} 个视频、{{ totalUsers }} 个用户</span>
    </div>

    <!-- 视频结果 -->
    <section v-if="searched && totalVideos > 0" class="result-section">
      <div class="section-title">视频</div>
      <div v-loading="loading" class="video-grid">
        <VideoCard
          v-for="video in videoResults"
          :key="video.id"
          :video="video"
          :highlight-keyword="searchedKeyword"
        />
      </div>
      <div v-if="totalVideos > pageSize" class="pagination">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :total="totalVideos"
          layout="prev, pager, next"
          @current-change="doSearch"
        />
      </div>
    </section>

    <!-- 用户结果 -->
    <section v-if="searched && keyword.trim() && totalUsers > 0" class="result-section">
      <div class="section-title">用户</div>
      <div v-loading="loading" class="user-grid">
        <div
          v-for="u in userResults"
          :key="u.userId"
          class="user-card"
          @click="router.push(`/user/${u.userId}`)"
        >
          <el-avatar :size="48" class="user-avatar">
            <img v-if="u.avatar" :src="u.avatar" class="avatar-img" />
            <template v-else>{{ (u.username || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="user-info">
            <div class="user-name" v-html="highlight(u.username, searchedKeyword)"></div>
            <div class="user-bio">{{ u.bio || '这个人很懒，什么都没写' }}</div>
          </div>
        </div>
      </div>
    </section>

    <!-- 空状态 -->
    <div v-if="!loading && searched && totalVideos === 0 && totalUsers === 0" class="empty">
      <p v-if="!keyword.trim()">暂无视频</p>
      <p v-else>未找到相关结果</p>
    </div>
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import VideoCard from '../components/VideoCard.vue'
import { highlight } from '../utils/highlight'
import * as searchApi from '../api/search'
import request from '../api/request'

const route = useRoute()
const router = useRouter()

const keyword = ref('')
const searched = ref(false)
const searchedKeyword = ref('')
const videoResults = ref([])
const userResults = ref([])
const totalVideos = ref(0)
const totalUsers = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = 20

async function doSearch() {
  const kw = keyword.value.trim()
  loading.value = true
  searched.value = true
  searchedKeyword.value = kw

  try {
    if (!kw) {
      // 列表模式：调 GET /api/videos 获取全部视频
      const listRes = await request.get('/videos', {
        params: { pageNum: pageNum.value, pageSize, sortBy: 'latest' }
      })
      videoResults.value = listRes.data.records || []
      totalVideos.value = listRes.data.total || 0
      userResults.value = []
      totalUsers.value = 0
    } else {
      // 搜索模式：关键词搜索视频 + 用户
      const [videoRes, userRes] = await Promise.all([
        searchApi.searchVideos(kw, pageNum.value, pageSize),
        searchApi.searchUsers(kw, 1, 20)
      ])
      videoResults.value = videoRes.data.records || []
      totalVideos.value = videoRes.data.total || 0
      userResults.value = userRes.data.records || []
      totalUsers.value = userRes.data.total || 0
    }
  } catch (e) {
    ElMessage.error(kw ? '搜索失败' : '加载视频列表失败')
  } finally {
    loading.value = false
  }
}

watch(() => route.query.keyword, (newKw) => {
  if (newKw !== undefined) {
    keyword.value = newKw
    pageNum.value = 1
    doSearch()
  }
})

onMounted(() => {
  const kw = route.query.keyword
  if (kw !== undefined) {
    keyword.value = kw
  }
  pageNum.value = 1
  doSearch()
})
</script>

<style scoped>
.search-content {
  padding: 24px 24px 40px;
}

.result-header {
  padding: 12px 0 20px;
}
.result-count {
  font-size: 14px;
  color: #606060;
}

.result-section {
  margin-bottom: 32px;
}
.section-title {
  font-size: 16px;
  font-weight: 500;
  color: #0f0f0f;
  padding: 8px 0;
  border-bottom: 1px solid #e5e5e5;
  margin-bottom: 16px;
}

/* 视频网格 - YouTube 风格 */
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 16px;
  min-height: 400px;
}

/* 用户结果卡片 */
.user-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 12px;
}
.user-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  background: #fff;
  border-radius: 12px;
  border: 1px solid #e5e5e5;
  cursor: pointer;
  transition: all 0.2s;
}
.user-card:hover {
  border-color: #0f0f0f;
  background: #f9f9f9;
}
.user-avatar {
  flex-shrink: 0;
  background: #FF0000;
  color: #fff;
}
.user-info {
  flex: 1;
  min-width: 0;
}
.user-name {
  font-size: 14px;
  font-weight: 500;
  color: #0f0f0f;
}
.user-bio {
  font-size: 12px;
  color: #606060;
  margin-top: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.empty {
  width: 100%;
  text-align: center;
  padding: 80px 0;
  color: #606060;
}
.pagination {
  display: flex;
  justify-content: center;
  margin-top: 40px;
}
</style>
