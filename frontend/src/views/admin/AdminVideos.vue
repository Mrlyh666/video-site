<template>
  <div class="admin-videos">
    <!-- 搜索栏：关键词 + 上传者 + 下架状态 + 审核状态 + 排序 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索视频标题"
        clearable
        style="width: 180px"
        @keyup.enter="fetchVideos"
      />
      <el-input
        v-model="uploaderKeyword"
        placeholder="搜索上传者用户名"
        clearable
        style="width: 170px"
        @keyup.enter="fetchVideos"
      />
      <el-select v-model="statusFilter" placeholder="上下架" clearable style="width: 110px" @change="fetchVideos">
        <el-option label="全部" value="" />
        <el-option label="正常" :value="0" />
        <el-option label="已下架" :value="1" />
      </el-select>
      <el-select v-model="reviewFilter" placeholder="审核状态" clearable style="width: 120px" @change="fetchVideos">
        <el-option label="全部" value="" />
        <el-option label="待审核" value="PENDING" />
        <el-option label="已通过" value="APPROVED" />
        <el-option label="已驳回" value="REJECTED" />
      </el-select>
      <el-select v-model="sortBy" style="width: 130px" @change="fetchVideos">
        <el-option label="上传时间" value="latest" />
        <el-option label="播放量" value="views" />
        <el-option label="点赞数" value="likes" />
        <el-option label="时长" value="duration" />
      </el-select>
      <el-button type="primary" @click="fetchVideos">搜索</el-button>
      <el-button v-if="selectedRows.length" type="success" plain @click="handleApproveBatch">
        批量通过（{{ selectedRows.length }}）
      </el-button>
      <span class="pending-hint" v-if="pendingCount > 0">
        <el-tag type="warning" effect="dark" size="small">待审核 {{ pendingCount }}</el-tag>
        <el-button link type="primary" size="small" @click="showPending">只看待审核</el-button>
      </span>
    </div>

    <!-- 视频表格 -->
    <el-table :data="videos" stripe border row-key="id" style="width: 100%" @selection-change="onSelectionChange">
      <el-table-column type="selection" width="44" :selectable="isPending" />
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
      <el-table-column label="上传者" min-width="110">
        <template #default="{ row }">
          <span v-if="row.uploader">{{ row.uploader.username }}</span>
          <span v-else>{{ row.uploaderId }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="views" label="播放量" width="80" />
      <el-table-column prop="likes" label="点赞" width="65" />
      <el-table-column prop="duration" label="时长(秒)" width="85" />
      <el-table-column label="审核" width="100">
        <template #default="{ row }">
          <el-tooltip v-if="row.reviewStatus === 'REJECTED' && row.reviewReason" :content="'驳回原因：' + row.reviewReason" placement="top">
            <el-tag :type="reviewTagType(row.reviewStatus)" size="small">{{ reviewLabel(row.reviewStatus) }}</el-tag>
          </el-tooltip>
          <el-tag v-else :type="reviewTagType(row.reviewStatus)" size="small">{{ reviewLabel(row.reviewStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="审核人" width="110">
        <template #default="{ row }">
          <el-tooltip v-if="row.reviewedAt" :content="'审核时间：' + formatDate(row.reviewedAt)" placement="top">
            <span>{{ row.reviewerName || '—' }}</span>
          </el-tooltip>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="上下架" width="120">
        <template #default="{ row }">
          <el-tooltip v-if="row.isHidden === 1 && row.hiddenBy === 'BAN'" content="因作者被封禁自动下架，解封作者后恢复" placement="top">
            <el-tag type="danger" size="small">已下架（封禁）</el-tag>
          </el-tooltip>
          <el-tag v-else :type="row.isHidden === 1 ? 'danger' : 'success'" size="small">
            {{ row.isHidden === 1 ? '已下架' : '正常' }}
          </el-tag>
          <el-tooltip v-if="row.hideReason" :content="'下架原因：' + row.hideReason" placement="top">
            <span class="reason-hint">原因</span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="上传时间" width="150">
        <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="320" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="handleView(row)">查看</el-button>
          <el-button v-if="isPending(row)" type="success" size="small" @click="handleApprove(row)">通过</el-button>
          <el-button v-if="isPending(row)" type="danger" size="small" @click="handleReject(row)">驳回</el-button>
          <el-button v-if="row.isHidden === 0" type="warning" size="small" @click="handleHide(row)">下架</el-button>
          <el-button v-else type="success" size="small" :disabled="row.hiddenBy === 'BAN'" :title="row.hiddenBy === 'BAN' ? '因作者被封禁而隐藏，请先解封作者' : ''" @click="handleUnhide(row)">上架</el-button>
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

    <!-- 驳回弹窗：填写驳回原因（必填） -->
    <el-dialog v-model="rejectDialogVisible" title="驳回视频" width="480px">
      <p>驳回视频「{{ rejectTarget?.title }}」后，只有上传者本人能看到它。</p>
      <el-form>
        <el-form-item label="驳回原因" required>
          <el-input
            v-model="rejectReason"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="请填写驳回原因，会通过站内通知发给上传者（例如：内容与分区不符）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="confirmReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailDialogVisible" title="视频详情" width="880px">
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
        <el-alert v-if="detail.reviewStatus === 'REJECTED'" type="warning" :closable="false" show-icon class="detail-alert">
          审核未通过{{ detail.reviewReason ? '，原因：' + detail.reviewReason : '' }}
        </el-alert>

        <!-- 审核预览：待审/驳回视频的公开流不放行，用后端签发的短期凭证播放 -->
        <div class="detail-player">
          <video
            v-if="previewUrl"
            class="detail-video"
            :src="previewUrl"
            controls
            playsinline
            preload="metadata"
            @loadedmetadata="onPreviewMeta"
            @error="previewError = true"
          ></video>
          <div v-else class="detail-video-empty">
            {{ previewLoading ? '正在获取播放地址…' : (previewError ? '预览不可用（源文件可能已丢失）' : '暂无可预览的视频') }}
          </div>
        </div>

        <el-descriptions :column="2" border>
          <el-descriptions-item label="描述" :span="2">{{ detail.description || '—' }}</el-descriptions-item>
          <el-descriptions-item label="时长">{{ formatDuration(detail.duration) }}</el-descriptions-item>
          <el-descriptions-item label="分辨率">{{ previewMeta ? previewMeta.width + '×' + previewMeta.height : '—' }}</el-descriptions-item>
          <el-descriptions-item label="文件大小">{{ formatFileSize(detail.fileSize) }}</el-descriptions-item>
          <el-descriptions-item label="播放量">{{ detail.views }}</el-descriptions-item>
          <el-descriptions-item label="点赞数">{{ detail.likes }}</el-descriptions-item>
          <el-descriptions-item label="审核状态">{{ reviewLabel(detail.reviewStatus) }}</el-descriptions-item>
          <el-descriptions-item label="上下架">{{ detail.isHidden === 1 ? '已下架' : '正常' }}</el-descriptions-item>
          <el-descriptions-item label="视频ID">{{ detail.id }}</el-descriptions-item>
        </el-descriptions>
      </div>
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
        <el-button v-if="detail?.reviewStatus === 'PENDING'" type="danger" :loading="submitting" @click="rejectFromDetail">驳回</el-button>
        <el-button v-if="detail?.reviewStatus === 'PENDING'" type="success" :loading="submitting" @click="approveFromDetail">通过</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listVideos, deleteVideo, hideVideo, unhideVideo, approveVideo, rejectVideo, approveVideos, getVideoDetail, createPreviewTicket } from '../../api/admin'

const videos = ref([])
const keyword = ref('')
const uploaderKeyword = ref('')
// 下架状态筛选：''=全部（clearable 清空后为 ''），0=正常，1=已下架
const statusFilter = ref('')
// 审核状态筛选：''=全部，PENDING/APPROVED/REJECTED
const reviewFilter = ref('')
const sortBy = ref('latest')
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
// 待审核数量（进入页面时顺手查一次，给管理员一个醒目的提示）
const pendingCount = ref(0)

// 下架弹窗状态
const hideDialogVisible = ref(false)
const hideTarget = ref(null)
const hideReason = ref('')

// 驳回弹窗状态
const rejectDialogVisible = ref(false)
const rejectTarget = ref(null)
const rejectReason = ref('')

const submitting = ref(false)

// 详情弹窗状态
const detailDialogVisible = ref(false)
const detail = ref(null)
// 审核预览：待审/驳回视频的公开流不放行，弹窗打开时用后端签发的短期凭证播放
const previewUrl = ref('')
const previewLoading = ref(false)
const previewError = ref(false)
const previewMeta = ref(null)

// 多选：只有待审核的视频可以被勾选，用于批量通过
const selectedRows = ref([])

function onSelectionChange(rows) {
  selectedRows.value = rows
}

async function handleApproveBatch() {
  const ids = selectedRows.value.map(r => r.id)
  if (!ids.length) return
  try {
    await ElMessageBox.confirm(`确定通过选中的 ${ids.length} 个待审核视频吗？通过后所有人都能看到它们。`, '批量通过审核', {
      type: 'info',
      confirmButtonText: '全部通过'
    })
  } catch { return }
  submitting.value = true
  try {
    const res = await approveVideos(ids)
    ElMessage.success(`已通过 ${res.data} 个视频，已通知上传者`)
    selectedRows.value = []
    fetchVideos()
    fetchPendingCount()
  } catch (e) { /* 拦截器已处理 */ } finally {
    submitting.value = false
  }
}

function isPending(row) {
  return row.reviewStatus === 'PENDING'
}

function reviewLabel(status) {
  if (status === 'PENDING') return '待审核'
  if (status === 'REJECTED') return '已驳回'
  return '已通过'
}

function reviewTagType(status) {
  if (status === 'PENDING') return 'warning'
  if (status === 'REJECTED') return 'danger'
  return 'success'
}

async function fetchVideos() {
  try {
    const res = await listVideos({
      keyword: keyword.value || undefined,
      uploaderKeyword: uploaderKeyword.value || undefined,
      isHidden: statusFilter.value === '' || statusFilter.value == null ? undefined : Number(statusFilter.value),
      reviewStatus: reviewFilter.value || undefined,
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

async function fetchPendingCount() {
  try {
    const res = await listVideos({ reviewStatus: 'PENDING', pageNum: 1, pageSize: 1, sortBy: 'latest' })
    pendingCount.value = res.data.total || 0
  } catch (err) {
    // 统计失败不影响主列表
  }
}

function showPending() {
  reviewFilter.value = 'PENDING'
  statusFilter.value = ''
  pageNum.value = 1
  fetchVideos()
}

async function handleView(row) {
  try {
    const res = await getVideoDetail(row.id)
    detail.value = res.data
    detailDialogVisible.value = true
    loadPreviewTicket(row.id)
  } catch (err) {
    // 错误已在拦截器处理
  }
}

/**
 * 拿一个 5 分钟有效的播放凭证。浏览器的 <video src> 不会带 Authorization 头，
 * 待审/驳回视频的公开流也不放行，所以由后端签发 ticket 交给播放器。
 */
async function loadPreviewTicket(videoId) {
  previewUrl.value = ''
  previewMeta.value = null
  previewError.value = false
  previewLoading.value = true
  try {
    const res = await createPreviewTicket(videoId)
    if (res.data?.url) {
      previewUrl.value = res.data.url
    } else {
      previewError.value = true
    }
  } catch (e) {
    previewError.value = true
  } finally {
    previewLoading.value = false
  }
}

function onPreviewMeta(e) {
  previewMeta.value = { width: e.target.videoWidth, height: e.target.videoHeight }
}

// 关掉弹窗就丢弃凭证地址，下次打开重新签发
watch(detailDialogVisible, (open) => {
  if (!open) {
    previewUrl.value = ''
    previewMeta.value = null
    previewError.value = false
  }
})

/** 详情弹窗里直接「通过」：审完不用关弹窗再回列表点 */
async function approveFromDetail() {
  const row = detail.value
  if (!row) return
  try {
    await ElMessageBox.confirm(`确定通过视频「${row.title}」的审核吗？通过后所有人都能看到它。`, '审核通过', {
      type: 'info',
      confirmButtonText: '通过'
    })
  } catch { return }
  submitting.value = true
  try {
    await approveVideo(row.id)
    ElMessage.success('已通过审核，已通知上传者')
    detailDialogVisible.value = false
    fetchVideos()
    fetchPendingCount()
  } catch (e) { /* 拦截器已处理 */ } finally {
    submitting.value = false
  }
}

/** 详情弹窗里直接「驳回」：复用驳回原因弹窗 */
function rejectFromDetail() {
  if (!detail.value) return
  rejectTarget.value = detail.value
  rejectReason.value = ''
  detailDialogVisible.value = false
  rejectDialogVisible.value = true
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

async function handleApprove(row) {
  try {
    await ElMessageBox.confirm(`确定通过视频「${row.title}」的审核吗？通过后所有人都能看到它。`, '审核通过', {
      type: 'info',
      confirmButtonText: '通过'
    })
  } catch { return }
  try {
    await approveVideo(row.id)
    ElMessage.success('已通过审核，已通知上传者')
    fetchVideos()
    fetchPendingCount()
  } catch (e) { /* 拦截器已处理 */ }
}

function handleReject(row) {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectDialogVisible.value = true
}

async function confirmReject() {
  if (!rejectReason.value.trim()) {
    ElMessage.warning('请填写驳回原因')
    return
  }
  submitting.value = true
  try {
    await rejectVideo(rejectTarget.value.id, rejectReason.value.trim())
    ElMessage.success('已驳回，已通知上传者')
    rejectDialogVisible.value = false
    fetchVideos()
    fetchPendingCount()
  } catch (e) { /* 拦截器已处理 */ } finally {
    submitting.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确定要删除视频「${row.title}」吗？此操作不可恢复。`, '删除视频', { type: 'warning', confirmButtonText: '确认删除' })
  } catch { return }
  try {
    await deleteVideo(row.id)
    ElMessage.success('已删除')
    fetchVideos()
    fetchPendingCount()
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

onMounted(() => {
  fetchVideos()
  fetchPendingCount()
})
</script>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-bottom: 20px;
}

.pending-hint {
  display: inline-flex;
  align-items: center;
  gap: 8px;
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

/* 审核预览播放器：在弹窗里直接看片，便于判断画质/内容 */
.detail-player {
  margin: 12px 0;
  background: #000;
  border-radius: 6px;
  overflow: hidden;
}

.detail-video {
  display: block;
  width: 100%;
  max-height: 60vh;
  background: #000;
}

.detail-video-empty {
  padding: 40px 0;
  text-align: center;
  color: rgba(255, 255, 255, 0.65);
  font-size: 13px;
}
</style>