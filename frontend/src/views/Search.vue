<template>
  <div class="search-page">
    <!-- 顶部导航栏 -->
    <header class="header">
      <div class="header-content">
        <div class="logo" @click="router.push('/')">
          <span class="logo-icon">▶</span>
          <span class="logo-text">视频站</span>
        </div>
        <div class="search-bar">
          <el-input
            v-model="keyword"
            placeholder="搜索视频"
            class="search-input"
            @keyup.enter="onSearchSubmit"
          >
            <template #append>
              <el-button @click="onSearchSubmit">搜索</el-button>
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

    <!-- 搜索结果 -->
    <main class="content">
      <div v-if="searched" class="result-header">
        <span class="result-count">搜索"{{ searchedKeyword }}"，找到 {{ total }} 个结果</span>
      </div>
      <div v-loading="loading" class="video-grid">
        <VideoCard v-for="video in results" :key="video.id" :video="video" />
        <div v-if="!loading && searched && results.length === 0" class="empty">
          <p>未找到相关视频</p>
        </div>
        <div v-if="!loading && !searched" class="empty">
          <p>输入关键词开始搜索</p>
        </div>
      </div>
      <div v-if="total > pageSize" class="pagination">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          layout="prev, pager, next"
          @current-change="doSearch"
        />
      </div>
    </main>
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import VideoCard from '../components/VideoCard.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const keyword = ref('')
const searched = ref(false)
const searchedKeyword = ref('')
const results = ref([])
const loading = ref(false)
const total = ref(0)
const pageNum = ref(1)
const pageSize = 20

async function doSearch() {
  const kw = keyword.value.trim()
  if (!kw) {
    ElMessage.warning('请输入搜索关键词')
    return
  }
  loading.value = true
  searched.value = true
  searchedKeyword.value = kw
  try {
    const res = await request.get('/videos/search', {
      params: { keyword: kw, pageNum: pageNum.value, pageSize: pageSize }
    })
    const data = res.data
    results.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error('搜索失败')
  } finally {
    loading.value = false
  }
}

function onSearchSubmit() {
  const kw = keyword.value.trim()
  if (!kw) return
  // 更新 URL query，支持分享/刷新
  router.push({ path: '/search', query: { keyword: kw } })
}

watch(() => route.query.keyword, (newKw) => {
  if (newKw !== undefined && newKw !== keyword.value) {
    keyword.value = newKw
    pageNum.value = 1
    doSearch()
  }
})

onMounted(() => {
  const kw = route.query.keyword
  if (kw) {
    keyword.value = kw
    doSearch()
  }
})

function handleLogout() {
  userStore.logout()
  ElMessage.success('已退出登录')
  router.push('/')
}
</script>

<style scoped>
.search-page {
  background: #f4f5f7;
  min-height: 100vh;
}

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

.content {
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 20px 40px;
}
.result-header {
  padding: 16px 0;
}
.result-count {
  font-size: 14px;
  color: #61666d;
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
