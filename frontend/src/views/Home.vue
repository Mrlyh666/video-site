<template>
  <div class="home-content">
    <!-- 分类导航栏（吸顶） -->
    <nav class="category-bar">
      <div class="category-scroll">
        <div
          v-for="tag in tags"
          :key="tag.id"
          class="category-item"
          :class="{ active: activeTagId === tag.id }"
          @click="changeSort(tag)"
        >
          <span class="tag-label">{{ tag.label }}</span>
          <template v-if="tag.custom">
            <span class="tag-actions">
              <span class="tag-edit" title="编辑" @click.stop="openEditDialog(tag)">✎</span>
              <span class="tag-delete" title="删除" @click.stop="handleDeleteTag(tag)">×</span>
            </span>
          </template>
        </div>
        <div class="category-add" @click="openAddDialog">+ 添加</div>
      </div>
    </nav>

    <!-- 视频网格 -->
    <main class="content">
      <div v-loading="loading" class="video-grid">
        <TransitionGroup name="shuffle">
          <VideoCard v-for="video in videos" :key="video.id" :video="video" />
        </TransitionGroup>
        <div v-if="!loading && videos.length === 0" class="empty">
          <p>暂无视频</p>
        </div>
      </div>
      <div v-if="total > 0" class="pagination">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :page-sizes="PAGE_SIZE_OPTIONS"
          :total="total"
          :hide-on-single-page="false"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="onSizeChange"
          @current-change="fetchVideos"
        />
      </div>
    </main>

    <!-- 换一换浮动按钮 -->
    <button class="shuffle-fab" :disabled="loading" @click="shuffleVideos">
      <el-icon class="shuffle-fab-icon" :class="{ spinning: loading }">
        <Refresh />
      </el-icon>
      <span class="shuffle-fab-label">换一换</span>
    </button>

    <!-- 添加/编辑标签弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingTag ? '编辑标签' : '添加标签'"
      width="400px"
      :close-on-click-modal="false"
      :destroy-on-close="true"
    >
      <el-form label-width="80px">
        <el-form-item label="标签名称">
          <el-input v-model="formData.label" placeholder="如：最受欢迎" maxlength="20" show-word-limit />
        </el-form-item>
        <el-form-item label="排序方式">
          <el-select v-model="formData.sortBy" style="width: 100%" @change="onFormSortChange">
            <el-option
              v-for="opt in SORT_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveTag">保存</el-button>
          <el-button @click="dialogVisible = false">取消</el-button>
        </el-form-item>
      </el-form>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import request from '../api/request'
import { listTags } from '../api/tag'
import VideoCard from '../components/VideoCard.vue'

const videos = ref([])
const loading = ref(false)
const pageNum = ref(1)
// 每页视频数：可切换，记在 localStorage 里（下次打开保持上次选择）
const PAGE_SIZE_OPTIONS = [12, 20, 40, 60]
const PAGE_SIZE_KEY = 'video_page_size'
const DEFAULT_PAGE_SIZE = 20
function loadPageSize() {
  const saved = Number(localStorage.getItem(PAGE_SIZE_KEY))
  return PAGE_SIZE_OPTIONS.includes(saved) ? saved : DEFAULT_PAGE_SIZE
}
const pageSize = ref(loadPageSize())
const total = ref(0)
const totalPages = computed(() => Math.ceil(total.value / pageSize.value))
const sortBy = ref('latest')
// 「换一换」之后列表是随机的，再点当前标签要能回到该标签的排序
const shuffled = ref(false)

// 默认标签（不可删除）
const defaultTags = [
  { id: 'latest', label: '最新', sortBy: 'latest', custom: false },
  { id: 'views', label: '最多播放', sortBy: 'views', custom: false }
]

// 所有标签（默认 + 自定义）
const tags = ref([])
// 当前选中的标签 id（不能用 sortBy 判断：两个标签可以是同一种排序方式）
const activeTagId = ref('latest')
const STORAGE_KEY = 'video_sort_tags'
const SORT_KEY = 'video_sort_by'
const ACTIVE_KEY = 'video_active_tag'

// 可选排序方式，与后端 VideoController.LIST_SORTS 白名单保持一致
const SORT_OPTIONS = [
  { label: '最新', value: 'latest' },
  { label: '最多播放', value: 'views' },
  { label: '点赞最多', value: 'likes' },
  { label: '累计热度', value: 'hot' },
  { label: '时长最长', value: 'duration' },
  { label: '随机推荐', value: 'random' }
]

function loadTags() {
  let customTags = []
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    customTags = raw ? JSON.parse(raw) : []
  } catch {
    customTags = []
  }
  // 默认排序标签 + 自定义排序标签先出，后端视频标签补在后面（异步拉取，失败就只显示本地标签）
  tags.value = [...defaultTags, ...customTags]
  restoreActiveTag()
  loadServerTags()
}

/**
 * 拉取后端标签栏（ch27）：默认标签已在前端固定，这里只补"视频标签"，
 * 点中它按标签名筛选列表（tag 字段非空），而不是换排序方式。
 */
async function loadServerTags() {
  try {
    const res = await listTags()
    const serverTags = (res.data || [])
      .filter(t => t.name && !t.sortBy)
      .map(t => ({ id: 'tag:' + t.name, label: t.name, tag: t.name, custom: false }))
    const localTags = tags.value.filter(t => !t.id.startsWith('tag:'))
    const seen = new Set(localTags.map(t => t.label))
    tags.value = [...localTags, ...serverTags.filter(t => !seen.has(t.label))]
    restoreActiveTag()
  } catch (e) {
    // 标签拉不到不影响首页视频列表，静默降级为本地标签
  }
}

function restoreActiveTag() {
  const savedActive = localStorage.getItem(ACTIVE_KEY)
  const savedSort = localStorage.getItem(SORT_KEY)
  const restored =
    tags.value.find(t => t.id === savedActive) ||
    tags.value.find(t => t.sortBy === savedSort) ||
    tags.value[0]
  activeTagId.value = restored.id
  sortBy.value = restored.sortBy || 'latest'
}

/** 当前选中的标签对象（筛选用它的 tag 字段） */
const activeTag = computed(() => tags.value.find(t => t.id === activeTagId.value) || null)

function saveCustomTags() {
  const custom = tags.value.filter(t => t.custom)
  localStorage.setItem(STORAGE_KEY, JSON.stringify(custom))
  localStorage.setItem(SORT_KEY, sortBy.value)
  localStorage.setItem(ACTIVE_KEY, activeTagId.value)
}

// 添加/编辑标签弹窗
const dialogVisible = ref(false)
const editingTag = ref(null)
const formData = reactive({ label: '', sortBy: 'latest' })

function openAddDialog() {
  editingTag.value = null
  formData.label = ''
  formData.sortBy = 'latest'
  dialogVisible.value = true
}

function openEditDialog(tag) {
  editingTag.value = tag
  formData.label = tag.label
  formData.sortBy = tag.sortBy
  dialogVisible.value = true
}

// 选排序方式时顺手填一个默认标签名，用户还能改
function onFormSortChange(value) {
  const opt = SORT_OPTIONS.find(o => o.value === value)
  if (opt && !formData.label.trim()) formData.label = opt.label
}

function saveTag() {
  const label = formData.label.trim()
  if (!label) {
    ElMessage.warning('请输入标签名称')
    return
  }
  if (editingTag.value) {
    // 编辑现有标签
    const sortChanged = editingTag.value.sortBy !== formData.sortBy
    editingTag.value.label = label
    editingTag.value.sortBy = formData.sortBy
    ElMessage.success('标签已更新')
    // 改的正是当前选中的标签，排序方式变了就得重新拉一次数据
    if (sortChanged && editingTag.value.id === activeTagId.value) {
      sortBy.value = formData.sortBy
      pageNum.value = 1
      fetchVideos()
    }
  } else {
    // 添加新标签
    if (tags.value.some(t => t.label === label)) {
      ElMessage.warning('标签名称已存在')
      return
    }
    tags.value.push({
      id: 'custom_' + Date.now(),
      label,
      sortBy: formData.sortBy,
      custom: true
    })
    ElMessage.success('标签已添加')
  }
  saveCustomTags()
  dialogVisible.value = false
}

function handleDeleteTag(tag) {
  ElMessageBox.confirm(
    `确定要删除标签「${tag.label}」吗？`,
    '删除标签',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  ).then(() => {
    tags.value = tags.value.filter(t => t.id !== tag.id)
    // 删掉的是当前选中的标签：优先选同排序方式的其他标签（数据不用重拉），否则回落到第一个
    if (activeTagId.value === tag.id) {
      const fallback = tags.value.find(t => t.sortBy === tag.sortBy) || tags.value[0]
      activeTagId.value = fallback.id
      const sortChanged = sortBy.value !== fallback.sortBy
      sortBy.value = fallback.sortBy
      if (sortChanged) {
        pageNum.value = 1
        fetchVideos()
      }
    }
    saveCustomTags()
    ElMessage.success('标签已删除')
  }).catch(() => {})
}

async function fetchVideos() {
  loading.value = true
  try {
    const params = { pageNum: pageNum.value, pageSize: pageSize.value, sortBy: sortBy.value }
    // 选中的是视频标签时按标签名筛选；排序方式仍是当前 sortBy
    if (activeTag.value?.tag) {
      params.tag = activeTag.value.tag
    }
    const res = await request.get('/videos', { params })
    const data = res.data
    videos.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error('加载视频列表失败')
  } finally {
    loading.value = false
  }
}

async function shuffleVideos() {
  loading.value = true
  try {
    pageNum.value = 1
    const res = await request.get('/videos', {
      params: { pageNum: pageNum.value, pageSize: pageSize.value, sortBy: 'random' }
    })
    const data = res.data
    videos.value = data.records || []
    total.value = data.total || 0
    shuffled.value = true
  } catch (e) {
    ElMessage.error('换一换失败')
  } finally {
    loading.value = false
  }
}

// 切换每页显示数量：回到第 1 页重新拉取，并持久化选择
function onSizeChange(size) {
  pageSize.value = size
  localStorage.setItem(PAGE_SIZE_KEY, String(size))
  pageNum.value = 1
  shuffled.value = false
  fetchVideos()
}

function changeSort(tag) {
  // 点的是当前标签：随机推荐再摇一次、换一换之后恢复该标签排序，其它情况不重复请求
  if (activeTagId.value === tag.id) {
    if (tag.sortBy === 'random' || shuffled.value) {
      shuffled.value = false
      pageNum.value = 1
      fetchVideos()
    }
    return
  }
  shuffled.value = false
  activeTagId.value = tag.id
  // 视频标签没有 sortBy：沿用当前排序方式，只加 tag 筛选
  sortBy.value = tag.sortBy || sortBy.value
  pageNum.value = 1
  saveCustomTags()
  fetchVideos()
}

onMounted(() => {
  loadTags()
  fetchVideos()
})

onUnmounted(() => {
  dialogVisible.value = false
})
</script>

<style scoped>
.home-content {
  padding-bottom: 40px;
}

/* 分类导航栏 - YouTube 风格，吸顶 */
.category-bar {
  position: sticky;
  top: 0;
  z-index: 50;
  background: var(--yt-bg-surface);
  border-bottom: 1px solid var(--yt-border);
}
.category-scroll {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  padding: 12px 24px;
  scrollbar-width: none;
}
.category-scroll::-webkit-scrollbar {
  display: none;
}
.category-item {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 8px 16px;
  border-radius: 8px;
  font-size: 14px;
  color: var(--yt-text-secondary);
  cursor: pointer;
  white-space: nowrap;
  transition: all 0.2s;
  flex-shrink: 0;
}
.category-item:hover {
  background: var(--yt-bg-surface-hover);
  color: var(--yt-text-primary);
}
.category-item.active {
  background: var(--yt-text-primary);
  color: var(--yt-bg-surface);
}
.category-item.active:hover {
  background: var(--yt-text-primary);
}
.tag-label {
  white-space: nowrap;
}
.tag-actions {
  display: flex;
  gap: 2px;
  margin-left: 4px;
  opacity: 0;
  transition: opacity 0.2s;
}
.category-item:hover .tag-actions {
  opacity: 0.6;
}
.tag-edit, .tag-delete {
  font-size: 12px;
  cursor: pointer;
  padding: 2px 4px;
  border-radius: 4px;
  line-height: 1;
}
.tag-edit:hover, .tag-delete:hover {
  opacity: 1;
  background: rgba(0, 0, 0, 0.1);
}
.category-item.active .tag-edit:hover,
.category-item.active .tag-delete:hover {
  background: rgba(255, 255, 255, 0.2);
}
.category-add {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  padding: 8px 16px;
  cursor: pointer;
  color: var(--yt-text-secondary);
  font-size: 14px;
  border-radius: 8px;
  border: 1px dashed var(--yt-border-dashed);
  white-space: nowrap;
  transition: all 0.2s;
}
.category-add:hover {
  color: var(--yt-text-primary);
  border-color: var(--yt-text-primary);
}

/* 视频网格 - YouTube 风格 */
.content {
  padding: 24px 24px 0;
}
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--yt-grid-min), 1fr));
  gap: var(--yt-grid-gap) var(--yt-grid-gap);
  min-height: 400px;
}
.empty {
  width: 100%;
  text-align: center;
  padding: 80px 0;
  color: var(--yt-text-secondary);
  grid-column: 1 / -1;
}
.pagination {
  display: flex;
  justify-content: center;
  margin-top: 40px;
  flex-wrap: wrap;
  gap: 8px 0;
}

/* 换一换浮动按钮 */
.shuffle-fab {
  position: fixed;
  right: 32px;
  bottom: 32px;
  z-index: 100;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 12px 20px;
  border: none;
  border-radius: 24px;
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  box-shadow: 0 4px 16px rgba(251, 114, 153, 0.4);
  transition: all 0.2s;
}
.shuffle-fab:hover:not(:disabled) {
  background: var(--yt-red-hover);
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(251, 114, 153, 0.5);
}
.shuffle-fab:active:not(:disabled) {
  transform: translateY(0);
}
.shuffle-fab:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}
.shuffle-fab-icon {
  font-size: 18px;
}
.shuffle-fab-icon.spinning {
  animation: shuffle-spin 0.8s linear infinite;
}
.shuffle-fab-label {
  white-space: nowrap;
}

@keyframes shuffle-spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

/* TransitionGroup 平滑重排动画 */
.shuffle-move {
  transition: transform 0.4s ease;
}
.shuffle-enter-active,
.shuffle-leave-active {
  transition: all 0.4s ease;
}
.shuffle-enter-from,
.shuffle-leave-to {
  opacity: 0;
  transform: scale(0.85);
}

/* 响应式 */
@media (max-width: 1024px) {
  .video-grid {
    grid-template-columns: repeat(2, 1fr);
    gap: 12px;
  }
}
@media (max-width: 640px) {
  .video-grid {
    grid-template-columns: repeat(2, 1fr);
    gap: 8px;
  }
  .category-scroll {
    padding: 10px 12px;
  }
  .category-item {
    padding: 6px 12px;
    font-size: 13px;
  }
  .content {
    padding: 0 8px;
  }
  /* 换一换按钮缩小 */
  .shuffle-fab {
    right: 16px;
    bottom: 16px;
    padding: 10px 14px;
    font-size: 13px;
  }
  /* 分页条小屏：隐藏跳页输入，避免溢出 */
  .pagination :deep(.el-pagination__jump) {
    display: none;
  }
  .pagination :deep(.el-pagination__total) {
    margin-right: 4px;
  }
  .shuffle-fab-label {
    display: none;
  }
  .shuffle-fab {
    width: 44px;
    height: 44px;
    padding: 0;
    justify-content: center;
    border-radius: 50%;
  }
}
</style>
