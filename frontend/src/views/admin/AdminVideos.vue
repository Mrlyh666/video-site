<template>
  <div class="admin-videos">
    <!-- 搜索栏：关键词 + 上传者 + 状态筛选 + 排序 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索视频标题"
        clearable
        style="width: 200px"
        @keyup.enter="fetchVideos"
      />
      <el-input
        v-model="uploaderKeyword"
        placeholder="搜索上传者用户名"
        clearable
        style="width: 200px"
        @keyup.enter="fetchVideos"
      />
      <el-select v-model="statusFilter" placeholder="状态" clearable style="width: 120px" @change="fetchVideos">
        <el-option label="正常" :value="0" />
        <el-option label="已下架" :value="1" />
      </el-select>
      <el-select v-model="sortBy" style="width: 140px" @change="fetchVideos">
        <el-option label="上传时间" value="latest" />
        <el-option label="播放量" value="views" />
        <el-option label="点赞数" value="likes" />
        <el-option label="时长" value="duration" />
      </el-select>
      <el-button type="primary" @click="fetchVideos">搜索</el-button>
    </div>

    <!-- 视频表格 -->
    <el-table :data="videos" stripe border style="width: 100%">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
      <el-table-column label="上传者" min-width="120">
        <template #default="{ row }">
          <span v-if="row.uploader">{{ row.uploader.username }}</span>
          <span v-else>{{ row.uploaderId }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="views" label="播放量" width="90" />
      <el-table-column prop="likes" label="点赞" width="70" />
      <el-table-column prop="duration" label="时长(秒)" width="90" />
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="row.isHidden === 1 ? 'danger' : 'success'" size="small">
            {{ row.isHidden === 1 ? '已下架' : '正常' }}
          </el-tag>
          <el-tooltip v-if="row.hideReason" :content="'下架原因：' + row.hideReason" placement="top">
            <span class="reason-hint">原因</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="上传时间" width="170">
        <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="240" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="handleView(row)">查看</el-button>
          <el-button v-if="row.isHidden === 0" type="warning" size="small" @click="handleHide(row)">下架</el-button>
          <el-button v-else type="success" size="small" @click="handleUnhide(row)">上架</el-button>
          <el-button type="danger" size="small" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 分页 -->
    <div class="pagination-wrap">
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next, total"
        @current-change="fetchVideos"
      />
    </div>

    <!-- 下架弹窗：填写下架原因（必填） -->
    <el-dialog v-model="hideDialogVisible" title="下架视频" width="480px">
      <p>确定要下架视频「{{ hideTarget?.title }}」吗？下架后用户将无法看到此视频。</p>
      <el-form>
        <el-form-item label="下架原因" required>
          <el-input
            v-model="hideReason"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="请填写下架原因，将通过站内通知告知上传者"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="hideDialogVisible = false">取消</el-button>
        <el-button type="warning" :loading="submitting" @click="confirmHide">确认下架</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailDialogVisible" title="视频详情" width="640px">
      <div v-if="detail" class="detail-content">
        <div class="detail-header">
          <img v-if="detail.thumbnail" :src="detail.thumbnail" class="detail-thumb" alt="缩略图" />
          <div class="detail-head-text">
            <div class="detail-title">{{ detail.title }}</div>
            <div class="detail-sub">
              上传者：{{ detail.uploader?.username || detail.uploaderId }} · 上传于 {{ formatDate(detail.createdAt) }}
            </div>
          </div>
        </div>

        <el-alert v-if="detail.isHidden === 1" type="error" :closable="false" show-icon class="detail-alert">
          已下架{{ detail.hideReason ? '，原因：' + detail.hideReason : '' }}
        </el-alert>

        <el-descriptions :column="2" border>
          <el-descriptions-item label="描述" :span="2">{{ detail.description || '—' }}</el-descriptions-item>
          <el-descriptions-item label="时长">{{ formatDuration(detail.duration) }}</el-descriptions-item>
          <el-descriptions-item label="文件大小">{{ formatFileSize(detail.fileSize) }}</el-descriptions-item>
          <el-descriptions-item label="播放量">{{ detail.views }}</el-descriptions-item>
          <el-descriptions-item label="点赞数">{{ detail.likes }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ detail.isHidden === 1 ? '已下架' : '正常' }}</el-descriptions-item>
          <el-descriptions-item label="视频ID">{{ detail.id }}</el-descriptions-item>
        </el-descriptions>
      </div>
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listVideos, deleteVideo, hideVideo, unhideVideo, getVideoDetail } from '../../api/admin'

const videos = ref([])
const keyword = ref('')
const uploaderKeyword = ref('')
// 状态筛选：''=全部（clearable 清空后为 ''），0=正常，1=已下架
const statusFilter = ref('')
const sortBy = ref('latest')
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

// 下架弹窗状态
const hideDialogVisible = ref(false)
const hideTarget = ref(null)
const hideReason = ref('')
const submitting = ref(false)

// 详情弹窗状态
const detailDialogVisible = ref(false)
const detail = ref(null)

async function fetchVideos() {
  try {
    const res = await listVideos({
      keyword: keyword.value || undefined,
      uploaderKeyword: uploaderKeyword.value || undefined,
      isHidden: statusFilter.value === '' || statusFilter.value == null ? undefined : Number(statusFilter.value),
      sortBy: sortBy.value,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    videos.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (err) {
    // 错误已在拦截器处理
  }
}

async function handleView(row) {
  try {
    const res = await getVideoDetail(row.id)
    detail.value = res.data
    detailDialogVisible.value = true
  } catch (err) {
    // 错误已在拦截器处理
  }
}

function handleHide(row) {
  hideTarget.value = row
  hideReason.value = ''
  hideDialogVisible.value = true
}

async function confirmHide() {
  if (!hideReason.value.trim()) {
    ElMessage.warning('请填写下架原因')
    return
  }
  submitting.value = true
  try {
    await hideVideo(hideTarget.value.id, hideReason.value.trim())
    ElMessage.success('已下架，已通知上传者')
    hideDialogVisible.value = false
    fetchVideos()
  } catch (e) { /* 拦截器已处理 */ } finally {
    submitting.value = false
  }
}

async function handleUnhide(row) {
  try {
    await unhideVideo(row.id)
    ElMessage.success('已上架')
    fetchVideos()
  } catch (e) { /* 拦截器已处理 */ }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确定要删除视频「${row.title}」吗？此操作不可恢复。`, '删除视频', { type: 'warning', confirmButtonText: '确认删除' })
  } catch { return }
  try {
    await deleteVideo(row.id)
    ElMessage.success('已删除')
    fetchVideos()
  } catch (e) { /* 拦截器已处理 */ }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

// 秒数转 mm:ss 或 hh:mm:ss
function formatDuration(seconds) {
  if (seconds == null || seconds <= 0) return '—'
  const s = Math.floor(seconds % 60)
  const m = Math.floor((seconds / 60) % 60)
  const h = Math.floor(seconds / 3600)
  const pad = n => String(n).padStart(2, '0')
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`
}

// 字节数转可读大小
function formatFileSize(bytes) {
  if (bytes == null || bytes <= 0) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`
  return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`
}

onMounted(fetchVideos)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 20px;
}

.reason-hint {
  margin-left: 6px;
  font-size: 12px;
  color: var(--el-color-danger);
  cursor: help;
  border-bottom: 1px dashed currentColor;
}

.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

.detail-content {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.detail-header {
  display: flex;
  gap: 16px;
  align-items: center;
}

.detail-thumb {
  width: 160px;
  height: 90px;
  object-fit: cover;
  border-radius: 4px;
  background: #f5f5f5;
  flex-shrink: 0;
}

.detail-title {
  font-size: 16px;
  font-weight: 600;
  margin-bottom: 6px;
}

.detail-sub {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.detail-alert {
  margin-bottom: 0;
}
</style>
