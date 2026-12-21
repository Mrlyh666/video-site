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
      <!-- AI 审核提示：只做提示、不参与通过/驳回；hover 看首条理由 -->
      <el-table-column label="AI 提示" width="100">
        <template #default="{ row }">
          <el-tooltip v-if="aiTooltip(row)" :content="aiTooltip(row)" placement="top">
            <el-tag :type="aiTag(row).type" size="small">{{ aiTag(row).label }}</el-tag>
          </el-tooltip>
          <el-tag v-else :type="aiTag(row).type" size="small">{{ aiTag(row).label }}</el-tag>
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
      <!-- ch29：作者自设的可见性（管理员只读展示，不提供切换入口） -->
      <el-table-column label="可见性" width="80">
        <template #default="{ row }">
          <el-tag v-if="row.visibility === 'PRIVATE'" type="info" size="small">私密</el-tag>
          <el-tag v-else type="success" size="small" effect="plain">公开</el-tag>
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
          <el-descriptions-item label="可见性">{{ detail.visibility === 'PRIVATE' ? '私密（仅作者可见）' : '公开' }}</el-descriptions-item>
          <el-descriptions-item label="视频ID">{{ detail.id }}</el-descriptions-item>
        </el-descriptions>

        <!-- AI 审核提示：只做提示，不参与通过/驳回 -->
        <div class="ai-block">
          <div class="ai-block-head">
            <span class="ai-block-title">AI 审核提示</span>
            <el-tag :type="detailAiTag.type" size="small">{{ detailAiTag.label }}</el-tag>
            <el-button size="small" :loading="aiLoadingDetail" @click="rerunAiAuditDetail">重新分析</el-button>
          </div>

          <template v-if="detailHint && !detailHint.degraded">
            <div class="ai-row">
              <span class="ai-label">风险等级</span>
              <el-tag :type="detailAiTag.type" size="small">{{ riskLevelText(detailHint.riskLevel) }}</el-tag>
              <span class="ai-label ai-gap">建议</span>
              <span>{{ detailHint.suggestion || '—' }}</span>
            </div>
            <div class="ai-row">
              <span class="ai-label">理由</span>
              <ol v-if="detailReasons.length" class="ai-reasons">
                <li v-for="(reason, index) in detailReasons" :key="index">{{ reason }}</li>
              </ol>
              <span v-else>—</span>
            </div>
            <div v-if="detailRuleRefs.length" class="ai-row">
              <span class="ai-label">命中规则</span>
              <el-tooltip v-for="ref in detailRuleRefs" :key="ref.ruleId" :content="ruleTooltip(ref)" placement="top">
                <el-tag size="small" type="info" class="ai-rule-tag">{{ ref.title || ('规则 #' + ref.ruleId) }}</el-tag>
              </el-tooltip>
            </div>
            <div class="ai-meta">
              耗时 {{ formatElapsed(detailHint.elapsedMs) }} · 模型 {{ detailHint.model || '未知' }} · 分析于 {{ formatDate(detailHint.at) || '未知' }}
            </div>
          </template>

          <div v-else-if="detailHint" class="ai-empty">{{ degradedText(detailHint.degradedReason) }}</div>
          <div v-else-if="detailAiAnalyzing" class="ai-empty">分析中，请稍候</div>
          <div v-else class="ai-empty">暂无 AI 提示，可点「重新分析」补一次</div>

          <div class="ai-disclaimer">AI 只做提示，不参与通过/驳回</div>
        </div>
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
import { ref, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listVideos, deleteVideo, hideVideo, unhideVideo, approveVideo, rejectVideo, approveVideos, getVideoDetail, createPreviewTicket, rerunAiAudit, listAuditRules } from '../../api/admin'
import { parseHint, hintTag, isAnalyzing } from '../../utils/reviewHint'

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

// AI 审核提示：列表列与详情弹窗都走 reviewHint.js 里的展示规则
// 正在重新分析的视频 id（null=空闲）。按 id 记而不是共享布尔：弹窗切到 B 时，
// A 的请求还没回来，不能把 A 的 loading 显示在 B 上。
const aiLoadingId = ref(null)
// 规则 id → 规则正文，详情弹窗里给「命中规则」tag 做 tooltip
const ruleContents = ref({})

/**
 * 列表行的 hint 解析结果缓存（key=videos 数组本身）。
 * 表格每次渲染都会调 aiTag/aiTooltip N 次，不缓存就要对同一行反复 JSON.parse。
 */
const hintByVideo = computed(() => {
  const map = new Map()
  for (const row of videos.value) map.set(row.id, parseHint(row.reviewHint))
  return map
})

/** 当前详情弹窗那条视频是否正在重新分析 */
const aiLoadingDetail = computed(
  () => aiLoadingId.value != null && detail.value != null && aiLoadingId.value === detail.value.id
)

/** 列表行 → 解析后的 hint（后端把 review_hint 存成 JSON 字符串） */
function aiHintOf(row) {
  if (!row) return null
  return hintByVideo.value.has(row.id) ? hintByVideo.value.get(row.id) : parseHint(row.reviewHint)
}

/** 列表列 tag：无提示但还在 2 分钟分析窗口内时显示「分析中」 */
function aiTag(row) {
  return hintTag(aiHintOf(row), isAnalyzing(row))
}

/** 列表列 tooltip：有理由看首条理由，降级提示看具体原因 */
function aiTooltip(row) {
  const hint = aiHintOf(row)
  if (!hint) return isAnalyzing(row) ? 'AI 分析中，请稍候' : ''
  if (hint.degraded) return degradedText(hint.degradedReason)
  const reasons = normalizeReasons(hint.reasons)
  return reasons.length ? reasons[0] : (hint.suggestion || '')
}

// 降级原因 → 中文说明。in-flight 只是还没等到结果，不能显示成「不可用」
const DEGRADED_TEXT = {
  'in-flight': '分析中，请稍候',
  'ai-unavailable': 'AI 提示不可用：AI 服务未配置、超时或被限流，可点「重新分析」重试',
  'bad-json': 'AI 提示不可用：模型返回格式异常，可点「重新分析」重试',
  'unexpected': 'AI 提示不可用：分析过程出现异常，可点「重新分析」重试'
}

function degradedText(reason) {
  return DEGRADED_TEXT[reason] || 'AI 提示不可用，可点「重新分析」重试'
}

/** 理由统一成字符串数组（后端存字符串，兼容对象写法），最多展示 3 条 */
function normalizeReasons(list) {
  if (!Array.isArray(list)) return []
  return list
    .map(item => (typeof item === 'string' ? item : (item && (item.text || item.reason || item.quote)) || ''))
    .filter(Boolean)
    .slice(0, 3)
}

// 详情弹窗的 AI 区块：detailHint 由 detail.reviewHint 派生，重新分析后写回即可
const detailHint = computed(() => parseHint(detail.value && detail.value.reviewHint))
const detailAiAnalyzing = computed(() => (detail.value ? isAnalyzing(detail.value) : false))
const detailAiTag = computed(() => hintTag(detailHint.value, detailAiAnalyzing.value))
const detailReasons = computed(() => normalizeReasons(detailHint.value && detailHint.value.reasons))
const detailRuleRefs = computed(() => {
  const refs = detailHint.value && detailHint.value.ruleRefs
  return Array.isArray(refs) ? refs.slice(0, 3) : []
})

function riskLevelText(level) {
  if (level === 'low') return '低风险'
  if (level === 'medium') return '中风险'
  if (level === 'high') return '高风险'
  return '—'
}

function ruleTooltip(ref) {
  const content = ruleContents.value[ref.ruleId]
  return content ? '规则 #' + ref.ruleId + '：' + content : (ref.title || '规则 #' + ref.ruleId)
}

function formatElapsed(ms) {
  if (ms == null) return '—'
  return ms < 1000 ? ms + ' ms' : (ms / 1000).toFixed(1) + ' s'
}

/** 拉规则正文给「命中规则」tag 做 tooltip（规则可能刚被编辑，每次打开详情取最新的） */
async function loadRuleContents() {
  try {
    const res = await listAuditRules()
    const map = {}
    for (const rule of res.data || []) map[rule.id] = rule.content
    ruleContents.value = map
  } catch (e) { /* 拿不到正文不影响审核主流程，tooltip 退化成规则标题 */ }
}

/**
 * 详情弹窗「重新分析」：同步等模型，把最新 hint 写回 detail 并刷新列表列。
 *
 * 请求发出后用户可能关掉弹窗、或切到另一条视频的详情；所以回来时用 videoId 对账：
 * 当前弹窗已经不是这条视频，就直接丢弃结果（不写 detail、不弹 toast），loading 也按 id 归位。
 */
async function rerunAiAuditDetail() {
  const videoId = detail.value && detail.value.id
  if (!videoId) return
  // 记下重跑前的时间戳：后端对「内容与规则都没变」的视频会直接沿用上次结果（不烧模型），
  // 这时前后 at 相同，要如实告诉用户"没重算"，而不是让他以为按钮坏了。
  const prevAt = detailHint.value ? detailHint.value.at : null
  aiLoadingId.value = videoId
  try {
    const res = await rerunAiAudit(videoId)
    // 期间切到别的视频了：结果只回写列表，不动当前弹窗
    const stillViewing = detail.value != null && detail.value.id === videoId
    if (stillViewing) {
      const hint = res.data
      detail.value.reviewHint = hint ? JSON.stringify(hint) : null
      if (hint && hint.degraded && hint.degradedReason === 'in-flight') {
        ElMessage.info('分析中，请稍候')
      } else if (hint && hint.degraded) {
        ElMessage.warning(degradedText(hint.degradedReason))
      } else if (hint && prevAt && hint.at === prevAt) {
        ElMessage.info('内容与规则都没变，沿用上次分析结果')
      } else {
        ElMessage.success('已重新分析')
      }
    }
    fetchVideos()
  } catch (e) {
    // 超时 / 网络失败：拦截器这次是 silent 的，按「AI 提示不可用」文案提示（与降级展示一致）
    if (detail.value != null && detail.value.id === videoId) {
      ElMessage.warning(degradedText('ai-unavailable'))
    }
  } finally {
    if (aiLoadingId.value === videoId) aiLoadingId.value = null
  }
}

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
    // 规则正文只用来给「命中规则」tag 做 tooltip，失败了不影响弹窗
    loadRuleContents()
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
    aiLoadingId.value = null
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
  background: var(--yt-bg-inset);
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

/* AI 审核提示区块：独立边框卡片，和审核状态视觉上分开 */
.ai-block {
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  padding: 12px 16px;
  background: var(--el-fill-color-lighter);
}

.ai-block-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.ai-block-title {
  font-size: 14px;
  font-weight: 600;
}

.ai-block-head .el-button {
  margin-left: auto;
}

.ai-row {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  line-height: 1.8;
}

.ai-label {
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}

.ai-gap {
  margin-left: 12px;
}

.ai-reasons {
  margin: 0;
  padding-left: 20px;
}

.ai-rule-tag {
  margin-right: 6px;
}

.ai-meta {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ai-empty {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  line-height: 1.8;
}

.ai-disclaimer {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

/* 审核预览播放器：在弹窗里直接看片，便于判断画质/内容 */
.detail-player {
  margin: 12px 0;
  background: var(--yt-player-bg);
  border-radius: 6px;
  overflow: hidden;
}

.detail-video {
  display: block;
  width: 100%;
  max-height: 60vh;
  background: var(--yt-player-bg);
}

.detail-video-empty {
  padding: 40px 0;
  text-align: center;
  color: rgba(255, 255, 255, 0.65);
  font-size: 13px;
}
</style>
