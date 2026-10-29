<template>
  <div class="home">
    <!-- 顶部导航栏 -->
    <header class="header">
      <div class="header-content">
        <div class="logo" @click="router.push('/')">
          <span class="logo-icon">▶</span>
          <span class="logo-text">视频站</span>
        </div>
        <div class="search-bar">
          <el-input
            v-model="searchQuery"
            placeholder="搜索视频"
            class="search-input"
            @keyup.enter="handleSearch"
          >
            <template #append>
              <el-button @click="handleSearch">搜索</el-button>
            </template>
          </el-input>
        </div>
        <div class="header-actions">
          <template v-if="userStore.isLoggedIn">
            <el-button size="small" @click="router.push('/messages')">私信</el-button>
            <el-button type="primary" size="small" @click="router.push('/upload')">投稿</el-button>
            <el-avatar :size="32" class="avatar" @click="router.push(`/user/${userStore.userId}`)">
              <img v-if="userStore.avatar" :src="userStore.avatar" class="avatar-img" />
              <template v-else>{{ userStore.username.charAt(0).toUpperCase() }}</template>
            </el-avatar>
            <span class="username">{{ userStore.username }}</span>
            <el-button text size="small" @click="handleLogout">退出</el-button>
          </template>
          <template v-else>
            <el-button size="small" @click="router.push('/login')">登录</el-button>
            <el-button type="primary" size="small" @click="router.push('/register')">注册</el-button>
          </template>
        </div>
      </div>
    </header>

    <!-- 分类标签栏 -->
    <nav class="category-bar">
      <span class="category-item active">{{ sortLabel }}</span>
      <span class="category-item" @click="changeSort('latest')">最新</span>
      <span class="category-item" @click="changeSort('views')">最多播放</span>
    </nav>

    <!-- 视频网格 -->
    <main class="content">
      <div v-loading="loading" class="video-grid">
        <VideoCard v-for="video in videos" :key="video.id" :video="video" />
        <div v-if="!loading && videos.length === 0" class="empty">
          <p>暂无视频</p>
        </div>
      </div>
      <div v-if="totalPages > 1" class="pagination">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          layout="prev, pager, next"
          @current-change="fetchVideos"
        />
      </div>
    </main>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import VideoCard from '../components/VideoCard.vue'

const router = useRouter()
const userStore = useUserStore()

const videos = ref([])
const loading = ref(false)
const pageNum = ref(1)
const pageSize = 20
const total = ref(0)
const totalPages = computed(() => Math.ceil(total.value / pageSize))
const sortBy = ref('latest')
const sortLabel = computed(() => sortBy.value === 'latest' ? '最新' : '最多播放')
const searchQuery = ref('')

async function fetchVideos() {
  loading.value = true
  try {
    const res = await request.get('/videos', {
      params: { pageNum: pageNum.value, pageSize: pageSize, sortBy: sortBy.value }
    })
    const data = res.data
    videos.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error('加载视频列表失败')
  } finally {
    loading.value = false
  }
}

function changeSort(sort) {
  sortBy.value = sort
  pageNum.value = 1
  fetchVideos()
}

function handleSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) return
  router.push({ path: '/search', query: { keyword: kw } })
}

function handleLogout() {
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/')
}

onMounted(fetchVideos)
</script>

<style scoped>
.home {
  background: #f4f5f7;
  min-height: 100vh;
}

/* 顶部导航栏 */
.header {
  background: #fff;
  border-bottom: 1px solid #e8e9eb;
  position: sticky;
  top: 0;
  z-index: 100;
}
.header-content {
  max-width: 1200px;
  margin: 0 auto;
  display: flex;
  align-items: center;
  height: 56px;
  padding: 0 20px;
  gap: 24px;
}
.logo {
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  flex-shrink: 0;
}
.logo-icon {
  color: #fb7299;
  font-size: 24px;
}
.logo-text {
  font-size: 20px;
  font-weight: bold;
  color: #fb7299;
}
.search-bar {
  flex: 1;
  max-width: 480px;
}
.search-input :deep(.el-input-group__append) {
  background: #fb7299;
  border-color: #fb7299;
}
.search-input :deep(.el-input-group__append .el-button) {
  color: #fff;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.avatar {
  cursor: pointer;
}
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.username {
  font-size: 14px;
  color: #61666d;
}

/* 分类标签栏 */
.category-bar {
  max-width: 1200px;
  margin: 0 auto;
  padding: 16px 20px 8px;
  display: flex;
  gap: 24px;
}
.category-item {
  font-size: 16px;
  color: #61666d;
  cursor: pointer;
  padding: 4px 0;
  transition: color 0.2s;
}
.category-item:hover {
  color: #fb7299;
}
.category-item.active {
  color: #fb7299;
  font-weight: 600;
  position: relative;
}
.category-item.active::after {
  content: '';
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  height: 2px;
  background: #fb7299;
  border-radius: 1px;
}

/* 视频网格 */
.content {
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 20px 40px;
}
.video-grid {
  display: flex;
  flex-wrap: wrap;
  min-height: 400px;
}
.empty {
  width: 100%;
  text-align: center;
  padding: 80px 0;
  color: #9499a0;
}
.pagination {
  display: flex;
  justify-content: center;
  margin-top: 40px;
}
</style>
