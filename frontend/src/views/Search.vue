<template>
  <div class="search-content">
    <!-- 顶部工具条：搜索模式下是排序 + 统计，列表模式下只有统计 -->
    <div class="result-toolbar">
      <div v-if="hasKeyword" class="sort-chips" role="tablist" aria-label="结果排序">
        <button
          v-for="opt in SORT_OPTIONS"
          :key="opt.value"
          class="sort-chip"
          :class="{ active: sortBy === opt.value }"
          role="tab"
          :aria-selected="sortBy === opt.value"
          @click="setSort(opt.value)"
        >
          {{ opt.label }}
        </button>
      </div>
      <span class="result-count">
        <template v-if="hasKeyword">找到 {{ totalVideos }} 个视频、{{ totalUsers }} 个用户</template>
        <template v-else>全部视频（共 {{ totalVideos }} 个）</template>
      </span>
    </div>

    <!-- 列表模式的搜索历史 -->
    <div class="history-strip" v-if="!hasKeyword && history.length">
      <div class="history-head">
        <span class="history-title">最近搜索</span>
        <button class="history-clear" @click="clearHistory">清空</button>
      </div>
      <div class="history-chips">
        <button v-for="kw in history" :key="kw" class="history-chip" @click="searchAgain(kw)">{{ kw }}</button>
      </div>
    </div>

    <!-- 视频结果 -->
    <section v-if="totalVideos > 0" class="result-section">
      <div class="section-title">视频</div>
      <div class="video-grid" v-loading="loading && !appending">
        <VideoCard
          v-for="video in videos"
          :key="video.id"
          :video="video"
          :highlight-keyword="keyword"
        />
      </div>
      <!-- 宽屏用数字分页，窄屏用"加载更多"，避免要滑到底再翻页 -->
      <div v-if="!isNarrow && totalVideos > PAGE_SIZE" class="pagination">
        <el-pagination
          :current-page="pageNum"
          :page-size="PAGE_SIZE"
          :total="totalVideos"
          layout="prev, pager, next"
          @current-change="goPage"
        />
      </div>
      <div v-if="isNarrow && videos.length < totalVideos && !exhausted" class="load-more">
        <button class="load-more-btn" :disabled="loading" @click="loadMoreVideos">
          {{ loading ? '加载中…' : '加载更多' }}
        </button>
      </div>
    </section>

    <!-- 用户结果 -->
    <section v-if="hasKeyword && totalUsers > 0" class="result-section">
      <div class="section-title">用户</div>
      <div class="user-grid" v-loading="loading && !appending">
        <div
          v-for="u in users"
          :key="u.userId"
          class="user-card"
          @click="router.push(`/user/${u.userId}`)"
        >
          <el-avatar :size="48" class="user-avatar">
            <img v-if="u.avatar" :src="u.avatar" class="avatar-img" />
            <template v-else>{{ (u.username || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="user-info">
            <div class="user-name" v-html="highlight(u.username, keyword)"></div>
            <div class="user-bio">{{ u.bio || '这个人很懒，什么都没写' }}</div>
          </div>
        </div>
      </div>
      <div v-if="userHasMore" class="load-more">
        <button class="load-more-btn" :disabled="loadingUsersMore" @click="loadMoreUsers">
          {{ loadingUsersMore ? '加载中…' : `加载更多用户（还有 ${totalUsers - users.length} 个）` }}
        </button>
      </div>
    </section>

    <!-- 空状态 -->
    <div v-if="loaded && !loading && totalVideos === 0 && totalUsers === 0" class="empty">
      <template v-if="hasKeyword">
        <p class="empty-title">没有找到「{{ keyword }}」相关的视频</p>
        <p class="empty-hint">换个关键词试试，或者看看下面的热门视频</p>
        <div v-if="hotVideos.length" class="hot-section">
          <div class="section-title">热门视频</div>
          <div class="video-grid">
            <VideoCard v-for="video in hotVideos" :key="video.id" :video="video" />
          </div>
        </div>
      </template>
      <template v-else>
        <p class="empty-title">还没有任何视频</p>
        <p class="empty-hint"><router-link to="/upload" class="empty-link">去上传第一个视频</router-link></p>
      </template>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import VideoCard from '../components/VideoCard.vue'
import { highlight } from '../utils/highlight'
import * as searchApi from '../api/search'
import request from '../api/request'
import { useSearchHistory } from '../composables/useSearchHistory'

const route = useRoute()
const router = useRouter()

const SORT_OPTIONS = [
  { value: 'relevance', label: '综合' },
  { value: 'latest', label: '最新发布' },
  { value: 'views', label: '最多播放' }
]
const PAGE_SIZE = 20

const videos = ref([])
const users = ref([])
const totalVideos = ref(0)
const totalUsers = ref(0)
const hotVideos = ref([])
const loading = ref(false)
const appending = ref(false)
const loaded = ref(false)
// 追加到没有更多数据了（翻到最后一页后隐藏"加载更多"）
const exhausted = ref(false)

const userPageNum = ref(1)
const userHasMore = ref(false)
const loadingUsersMore = ref(false)

// 窄屏时用"加载更多"代替数字分页
const isNarrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 768px)')
function syncNarrow() {
  isNarrow.value = narrowQuery.matches
}

// 加载更多时地址栏也要跟着变，但那一次路由变化不该触发"从第一页重新加载"
let skipNextRouteLoad = false

const { history, remember, clear: clearHistoryStore } = useSearchHistory()

// ===== 路由是唯一数据源，避免"URL 一套、界面另一套" =====
const keyword = computed(() => String(route.query.keyword || '').trim())
const hasKeyword = computed(() => keyword.value.length > 0)
const sortBy = computed(() => {
  const value = String(route.query.sort || '')
  return SORT_OPTIONS.some(opt => opt.value === value) ? value : 'relevance'
})
const pageNum = computed(() => {
  const value = Number(route.query.page)
  return Number.isInteger(value) && value > 0 ? value : 1
})

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'auto' })
}

async function fetchVideoPage(page) {
  if (!hasKeyword.value) {
    const res = await request.get('/videos', {
      params: { pageNum: page, pageSize: PAGE_SIZE, sortBy: 'latest' }
    })
    return { records: res.data.records || [], total: res.data.total || 0 }
  }
  const res = await searchApi.searchVideos(keyword.value, page, PAGE_SIZE, sortBy.value)
  return { records: res.data.records || [], total: res.data.total || 0 }
}

async function load() {
  loading.value = true
  exhausted.value = false
  try {
    if (!hasKeyword.value) {
      // 列表模式：直接取 URL 上那一页，和分页组件保持一致
      const result = await fetchVideoPage(pageNum.value)
      videos.value = result.records
      totalVideos.value = result.total
      users.value = []
      totalUsers.value = 0
      userHasMore.value = false
    } else {
      const [videoResult, userResult] = await Promise.all([
        fetchVideoPage(pageNum.value),
        searchApi.searchUsers(keyword.value, 1, PAGE_SIZE)
      ])
      videos.value = videoResult.records
      totalVideos.value = videoResult.total
      const userPage = userResult.data || {}
      users.value = userPage.records || []
      totalUsers.value = userPage.total || 0
      userPageNum.value = 1
      userHasMore.value = users.value.length < totalUsers.value
      remember(keyword.value)
    }
  } catch (e) {
    // 错误提示由 axios 拦截器统一弹出，这里只保证界面不卡在 loading
    videos.value = []
    totalVideos.value = 0
    users.value = []
    totalUsers.value = 0
  } finally {
    loading.value = false
    loaded.value = true
  }

  if (totalVideos.value === 0 && totalUsers.value === 0) {
    ensureHotVideos()
  }
  scrollToTop()
}

async function loadMoreVideos() {
  if (loading.value || videos.value.length >= totalVideos.value) return
  loading.value = true
  appending.value = true
  const nextPage = pageNum.value + 1
  try {
    const result = await fetchVideoPage(nextPage)
    videos.value = videos.value.concat(result.records)
    totalVideos.value = result.total
    // 这一页没有数据了（分享的链接直接落在最后一页），就别再显示"加载更多"
    if (!result.records.length) {
      exhausted.value = true
      return
    }
    // 地址栏同步页码，但不重新加载
    skipNextRouteLoad = true
    router.replace({ query: { ...route.query, page: String(nextPage) } })
  } catch (e) {
    skipNextRouteLoad = false
  } finally {
    loading.value = false
    appending.value = false
  }
}

async function loadMoreUsers() {
  if (loadingUsersMore.value || !hasKeyword.value || !userHasMore.value) return
  loadingUsersMore.value = true
  const nextPage = userPageNum.value + 1
  try {
    const res = await searchApi.searchUsers(keyword.value, nextPage, PAGE_SIZE)
    const page = res.data || {}
    users.value = users.value.concat(page.records || [])
    userPageNum.value = nextPage
    userHasMore.value = users.value.length < (page.total || totalUsers.value)
  } catch (e) {
    // 拦截器已提示
  } finally {
    loadingUsersMore.value = false
  }
}

async function ensureHotVideos() {
  if (hotVideos.value.length) return
  try {
    const res = await request.get('/videos/recommendations')
    hotVideos.value = (res.data && res.data.hotVideos) || []
  } catch (e) {
    hotVideos.value = []
  }
}

function goPage(page) {
  if (page === pageNum.value) return
  router.replace({ query: { ...route.query, page: String(page) } })
}

function setSort(value) {
  if (value === sortBy.value) return
  router.replace({ query: { ...route.query, sort: value, page: '1' } })
}

function searchAgain(kw) {
  router.push({ path: '/search', query: { keyword: kw } })
}

function clearHistory() {
  clearHistoryStore()
}

// 关键词 / 页码 / 排序任一变化都重新查
watch(() => [route.query.keyword, route.query.page, route.query.sort], () => {
  if (skipNextRouteLoad) {
    skipNextRouteLoad = false
    return
  }
  loaded.value = false
  load()
}, { immediate: true })

onMounted(() => {
  syncNarrow()
  narrowQuery.addEventListener('change', syncNarrow)
})

onUnmounted(() => {
  narrowQuery.removeEventListener('change', syncNarrow)
})
</script>

<style scoped>
.search-content {
  padding: 24px 24px 40px;
}

.result-toolbar {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  padding: 4px 0 16px;
}
.result-count {
  font-size: 14px;
  color: var(--yt-text-secondary);
}

/* 排序 chips */
.sort-chips {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.sort-chip {
  padding: 6px 14px;
  border: none;
  border-radius: 16px;
  background: var(--yt-bg-surface-hover);
  color: var(--yt-text-primary);
  font-size: 13px;
  cursor: pointer;
  transition: background 0.2s, color 0.2s;
}
.sort-chip:hover {
  background: var(--yt-border);
}
.sort-chip.active {
  background: var(--yt-text-primary);
  color: var(--yt-bg-surface);
}
.sort-chip:focus-visible {
  outline: 2px solid var(--yt-focus-ring);
  outline-offset: 2px;
}

/* 搜索历史 */
.history-strip {
  padding: 4px 0 20px;
}
.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.history-title {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.history-clear {
  border: none;
  background: none;
  color: var(--yt-text-secondary);
  font-size: 13px;
  cursor: pointer;
  padding: 4px 6px;
  border-radius: 6px;
}
.history-clear:hover {
  background: var(--yt-bg-surface-hover);
}
.history-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.history-chip {
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding: 6px 14px;
  border: 1px solid var(--yt-border);
  border-radius: 16px;
  background: var(--yt-bg-surface);
  color: var(--yt-text-primary);
  font-size: 13px;
  cursor: pointer;
}
.history-chip:hover {
  background: var(--yt-bg-surface-hover);
}

.result-section {
  margin-bottom: 32px;
}
.section-title {
  font-size: 16px;
  font-weight: 500;
  color: var(--yt-text-primary);
  padding: 8px 0;
  border-bottom: 1px solid var(--yt-border);
  margin-bottom: 16px;
}

/* 视频网格 - YouTube 风格 */
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--yt-grid-min), 1fr));
  gap: var(--yt-grid-gap);
  min-height: 200px;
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
  background: var(--yt-bg-surface);
  border-radius: 12px;
  border: 1px solid var(--yt-border);
  cursor: pointer;
  transition: all 0.2s;
}
.user-card:hover {
  border-color: var(--yt-text-primary);
  background: var(--yt-bg-page);
}
.user-avatar {
  flex-shrink: 0;
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
}
.user-info {
  flex: 1;
  min-width: 0;
}
.user-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.user-bio {
  font-size: 12px;
  color: var(--yt-text-secondary);
  margin-top: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 加载更多 */
.load-more {
  display: flex;
  justify-content: center;
  margin-top: 24px;
}
.load-more-btn {
  padding: 10px 24px;
  border: 1px solid var(--yt-border);
  border-radius: 20px;
  background: var(--yt-bg-surface);
  color: var(--yt-text-primary);
  font-size: 14px;
  cursor: pointer;
}
.load-more-btn:hover:not(:disabled) {
  background: var(--yt-bg-surface-hover);
}
.load-more-btn:disabled {
  color: var(--yt-text-muted);
  cursor: default;
}

.empty {
  width: 100%;
  text-align: center;
  padding: 48px 0 0;
  color: var(--yt-text-secondary);
}
.empty-title {
  font-size: 16px;
  color: var(--yt-text-primary);
  margin: 0 0 8px 0;
}
.empty-hint {
  font-size: 14px;
  margin: 0 0 24px 0;
}
.empty-link {
  color: var(--yt-link);
  text-decoration: none;
}
.empty-link:hover {
  text-decoration: underline;
}
.hot-section {
  text-align: left;
  margin-top: 8px;
}

.pagination {
  display: flex;
  justify-content: center;
  margin-top: 40px;
}

@media (max-width: 768px) {
  .search-content {
    padding: 16px 12px 32px;
  }
  .video-grid {
    grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
    gap: 12px;
  }
  .user-grid {
    grid-template-columns: 1fr;
  }
  .section-title {
    font-size: 15px;
  }
}
@media (max-width: 480px) {
  .video-grid {
    grid-template-columns: 1fr;
  }
}
</style>
