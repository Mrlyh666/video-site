<template>
  <div class="upload-page">
    <div class="header">
      <h1>上传视频</h1>
      <el-button size="small" @click="router.push('/')">返回首页</el-button>
    </div>
    <el-card class="upload-card">
      <el-form label-width="80px" ref="formRef" :model="form">
        <el-form-item label="选择文件">
          <el-upload
            ref="uploadRef"
            :auto-upload="false"
            multiple
            :show-file-list="false"
            :on-change="handleFileChange"
            :file-list="fileList"
            accept=".mp4,.avi,.mov,.mkv,.webm"
          >
            <el-button type="primary" :icon="UploadIcon" :disabled="uploading">选择视频文件</el-button>
            <template #tip>
              <div class="el-upload__tip">支持批量上传 MP4, AVI, MOV, MKV, WebM，单个最大 10GB。支持分片上传与断点续传，意外中断后重新点击上传可续传。</div>
            </template>
          </el-upload>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="视频描述（所有文件共用，可选）" :disabled="uploading" />
        </el-form-item>
        <el-form-item label="标签">
          <el-select
            v-model="form.tags"
            multiple
            filterable
            allow-create
            default-first-option
            :multiple-limit="10"
            placeholder="最多 10 个，可直接输入新标签"
            :disabled="uploading"
            style="width: 100%"
          >
            <el-option v-for="t in tagOptions" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="可见性">
          <div class="visibility-field">
            <el-radio-group v-model="form.visibility" :disabled="uploading">
              <el-radio value="PUBLIC">公开</el-radio>
              <el-radio value="PRIVATE">私密</el-radio>
            </el-radio-group>
            <div class="visibility-tip">私密视频仅自己可见，审核通过后可在个人主页转公开</div>
          </div>
        </el-form-item>
        <el-form-item label="所属合集">
          <div class="collection-select-row">
            <el-select v-model="form.collectionId" placeholder="选择合集（所有文件共用，可选）" clearable :disabled="uploading" style="flex: 1;">
              <el-option v-for="c in myCollections" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
            <el-button @click="showCreateDialog = true" :disabled="uploading">新建合集</el-button>
          </div>
        </el-form-item>
      </el-form>

      <!-- 文件列表 -->
      <div v-if="uploadTasks.length > 0" class="task-list">
        <div v-for="task in uploadTasks" :key="task.uid" class="task-item">
          <div class="task-header">
            <span class="task-name">📄 {{ task.file.name }}</span>
            <span class="task-size">{{ formatSize(task.file.size) }}</span>
            <el-button
              v-if="task.status === 'error'"
              size="small"
              type="warning"
              :disabled="uploading"
              @click="retryTask(task.uid)"
            >重试</el-button>
            <el-button
              v-else
              size="small"
              type="danger"
              plain
              :disabled="task.status === 'uploading'"
              @click="removeTask(task.uid)"
            >删除</el-button>
          </div>
          <div class="task-title-row">
            <span class="title-label">标题:</span>
            <el-input
              v-model="task.title"
              size="small"
              :disabled="task.status === 'uploading'"
              placeholder="请输入视频标题"
              maxlength="200"
            />
            <el-button
              size="small"
              type="primary"
              plain
              :loading="task.aiLoading"
              :disabled="task.status === 'uploading' || !task.title.trim()"
              @click="suggestForTask(task)"
            >AI 建议</el-button>
          </div>
          <div v-if="task.aiHint" class="task-ai-hint">
            <div v-if="task.aiHint.description" class="ai-desc">
              <span class="ai-label">建议简介</span>
              <span class="ai-text">{{ task.aiHint.description }}</span>
              <el-button link type="primary" size="small" @click="applySuggestedDesc(task)">填入描述</el-button>
            </div>
            <div v-if="task.aiHint.tags && task.aiHint.tags.length" class="ai-tags">
              <span class="ai-label">建议标签</span>
              <el-tag
                v-for="tag in task.aiHint.tags"
                :key="tag"
                size="small"
                class="ai-tag"
                title="点击追加到描述"
                @click="applySuggestedTag(task, tag)"
              >{{ tag }}</el-tag>
            </div>
          </div>
          <div v-if="task.status !== 'pending' || task.progress > 0" class="task-progress">
            <el-progress
              :percentage="task.progress"
              :status="task.status === 'success' ? 'success' : task.status === 'error' ? 'exception' : undefined"
              :stroke-width="8"
            />
            <div class="task-status-text">
              <span v-if="task.status === 'uploading'">{{ getStatusText(task) }}</span>
              <span v-else-if="task.status === 'success'" class="success-text">✓ 上传完成</span>
              <span v-else-if="task.status === 'error'" class="error-text">✗ {{ task.error }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 总体进度 -->
      <div v-if="uploading || overallProgress > 0" class="overall-progress">
        <el-progress
          :percentage="overallProgress"
          :status="allDone && errorCount === 0 ? 'success' : undefined"
        />
        <div class="status-text">总体进度 {{ overallProgress }}%（{{ successCount }}/{{ uploadTasks.length }}）</div>
      </div>

      <!-- 操作按钮 -->
      <div class="upload-actions">
        <el-button
          type="primary"
          @click="handleUpload"
          :loading="uploading"
          :disabled="uploading || uploadTasks.length === 0"
        >
          {{ uploading ? '上传中...' : `上传全部 (${uploadTasks.length})` }}
        </el-button>
        <el-button v-if="uploadTasks.length > 0 && !uploading" @click="clearTasks">清空</el-button>
      </div>

      <!-- 上传汇总 -->
      <div v-if="allDone" class="upload-summary">
        <p v-if="errorCount === 0">✓ 已提交审核（{{ successCount }} 个视频），管理员通过后其他人才能看到</p>
        <p v-else>成功 {{ successCount }} 个，失败 {{ errorCount }} 个</p>
        <el-button type="primary" @click="router.push('/')">返回首页</el-button>
      </div>
    </el-card>

    <!-- 新建合集弹窗 -->
    <el-dialog v-model="showCreateDialog" title="新建合集" width="500px" :close-on-click-modal="false">
      <el-form label-width="60px">
        <el-form-item label="名称">
          <el-input v-model="newCollectionName" placeholder="请输入合集名称" maxlength="100" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="newCollectionDesc" type="textarea" :rows="3" placeholder="请输入合集描述（可选）" maxlength="2000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreateDialog = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="handleCreateCollection">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Upload as UploadIcon } from '@element-plus/icons-vue'
import SparkMD5 from 'spark-md5'
import * as uploadApi from '../api/upload'
import * as collectionApi from '../api/collection'
import * as videoApi from '../api/video'
import { listTags } from '../api/tag'
import { uploadSuccessMessage } from '../utils/visibility'

const router = useRouter()
const formRef = ref()
const uploadRef = ref()
const fileList = ref([])
const uploadTasks = ref([])

const CHUNK_SIZE = 5 * 1024 * 1024   // 5MB 每片
const CONCURRENT = 4                 // 每文件分片并发数
const MAX_FILE_CONCURRENT = 2        // 文件级并发数

const form = reactive({
  description: '',
  collectionId: null,
  // ch29：可见性（所有文件共用），PUBLIC 公开 / PRIVATE 仅自己可见
  visibility: 'PUBLIC',
  // ch27：投稿时选的标签（所有文件共用），merge 阶段落库
  tags: []
})

// 标签候选项：默认池 + 后端已有的视频标签，用户也可以直接输入新的
const tagOptions = ref([])

const myCollections = ref([])
const showCreateDialog = ref(false)
const newCollectionName = ref('')
const newCollectionDesc = ref('')
const creating = ref(false)

// ===== computed =====

const uploading = computed(() => uploadTasks.value.some(t => t.status === 'uploading'))

const successCount = computed(() => uploadTasks.value.filter(t => t.status === 'success').length)
const errorCount = computed(() => uploadTasks.value.filter(t => t.status === 'error').length)

const allDone = computed(() =>
  uploadTasks.value.length > 0 &&
  uploadTasks.value.every(t => t.status === 'success' || t.status === 'error')
)

const overallProgress = computed(() => {
  const tasks = uploadTasks.value
  if (tasks.length === 0) return 0
  const totalSize = tasks.reduce((sum, t) => sum + t.file.size, 0)
  if (totalSize === 0) return 0
  const weighted = tasks.reduce((sum, t) => sum + t.file.size * t.progress, 0)
  return Math.round(weighted / totalSize)
})

// ===== helpers =====

function extractTitle(filename) {
  return filename.replace(/\.[^.]+$/, '').trim()
}

function formatSize(bytes) {
  if (bytes < 1024) return bytes + 'B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + 'KB'
  if (bytes < 1024 * 1024 * 1024) return (bytes / (1024 * 1024)).toFixed(1) + 'MB'
  return (bytes / (1024 * 1024 * 1024)).toFixed(1) + 'GB'
}

function getStatusText(task) {
  if (task.progress >= 98) return '合并入库...'
  if (task.progress >= 20) return '上传分片...'
  return '计算MD5...'
}

// ===== 文件管理 =====

function handleFileChange(file, uploadFiles) {
  fileList.value = [...uploadFiles]
  uploadFiles.forEach(f => {
    if (!uploadTasks.value.find(t => t.uid === f.uid)) {
      uploadTasks.value.push({
        uid: f.uid,
        file: f.raw,
        title: extractTitle(f.name),
        progress: 0,
        status: 'pending',
        error: '',
        aiLoading: false,
        aiHint: null
      })
    }
  })
}

function removeTask(uid) {
  const idx = uploadTasks.value.findIndex(t => t.uid === uid)
  if (idx !== -1) uploadTasks.value.splice(idx, 1)
  const fileIdx = fileList.value.findIndex(f => f.uid === uid)
  if (fileIdx !== -1) fileList.value.splice(fileIdx, 1)
}

function clearTasks() {
  uploadTasks.value = []
  fileList.value = []
}

// ===== AI 建议（第二十五章）：只给建议，用户自己决定要不要采纳 =====

async function suggestForTask(task) {
  if (!task.title.trim() || task.aiLoading) return
  task.aiLoading = true
  try {
    const res = await videoApi.suggestVideoTags(task.title.trim(), form.description.trim())
    if (res.code === 200 && res.data && res.data.available) {
      task.aiHint = {
        tags: res.data.suggestedTags || [],
        description: res.data.suggestedDescription || ''
      }
      if (!task.aiHint.tags.length && !task.aiHint.description) {
        ElMessage.info('AI 这次没给出建议，可以直接填表上传')
      }
    } else {
      // AI 未配置/超时：静默处理，不影响用户上传
      task.aiHint = null
    }
  } catch (e) {
    task.aiHint = null
    ElMessage.warning('AI 建议暂时不可用，不影响上传')
  } finally {
    task.aiLoading = false
  }
}

function applySuggestedDesc(task) {
  if (!task.aiHint || !task.aiHint.description) return
  form.description = task.aiHint.description
  ElMessage.success('已填入描述')
}

function applySuggestedTag(task, tag) {
  const current = form.description || ''
  if (!current.includes(`#${tag}`)) {
    form.description = current ? `${current} #${tag}` : `#${tag}`
  }
  // AI 建议同时进入真标签体系（video_tags）：卡片胶囊、首页标签筛选都认这里
  if (!form.tags.includes(tag)) {
    if (form.tags.length >= 10) {
      ElMessage.warning(`「${tag}」未加入：标签最多 10 个`)
    } else {
      form.tags.push(tag)
      ElMessage.success(`已把「${tag}」加入标签`)
    }
  } else {
    ElMessage.success(`「${tag}」已在标签里`)
  }
}

// ===== 合集管理 =====

async function fetchMyCollections() {
  try {
    const res = await collectionApi.getMyCollections()
    if (res.code === 200) {
      myCollections.value = res.data || []
    }
  } catch (e) {
    myCollections.value = []
  }
}

async function handleCreateCollection() {
  if (!newCollectionName.value) {
    ElMessage.warning('请输入合集名称')
    return
  }
  creating.value = true
  try {
    const res = await collectionApi.createCollection({
      name: newCollectionName.value,
      description: newCollectionDesc.value || undefined
    })
    if (res.code === 200) {
      ElMessage.success('合集创建成功')
      showCreateDialog.value = false
      newCollectionName.value = ''
      newCollectionDesc.value = ''
      await fetchMyCollections()
      if (res.data?.id) {
        form.collectionId = res.data.id
      }
    }
  } catch (e) {
    // 错误消息已在 request.js 拦截器中显示
  } finally {
    creating.value = false
  }
}

// ===== MD5 计算 =====

function calculateMD5(file, onProgress) {
  return new Promise((resolve, reject) => {
    const spark = new SparkMD5.ArrayBuffer()
    const reader = new FileReader()
    const total = Math.ceil(file.size / CHUNK_SIZE)
    let current = 0

    reader.onload = (e) => {
      spark.append(e.target.result)
      current++
      onProgress(Math.floor((current / total) * 100))
      if (current < total) {
        loadNext()
      } else {
        resolve(spark.end())
      }
    }
    reader.onerror = () => reject(new Error('文件读取失败'))

    function loadNext() {
      const start = current * CHUNK_SIZE
      const end = Math.min(start + CHUNK_SIZE, file.size)
      reader.readAsArrayBuffer(file.slice(start, end))
    }
    loadNext()
  })
}

// ===== 分片上传 =====

async function uploadChunksConcurrently(file, uploadId, uploadedChunks, onProgress) {
  const total = Math.ceil(file.size / CHUNK_SIZE)
  const done = new Set(uploadedChunks)
  const todo = []
  for (let i = 0; i < total; i++) {
    if (!done.has(i)) todo.push(i)
  }
  let uploadedCount = done.size

  let cursor = 0
  async function worker() {
    while (cursor < todo.length) {
      const chunkIndex = todo[cursor++]
      const start = chunkIndex * CHUNK_SIZE
      const end = Math.min(start + CHUNK_SIZE, file.size)
      const chunk = file.slice(start, end)
      await uploadApi.uploadChunk(uploadId, chunkIndex, chunk)
      uploadedCount++
      onProgress(Math.floor((uploadedCount / total) * 100))
    }
  }

  const workers = Array.from({ length: Math.min(CONCURRENT, todo.length) }, () => worker())
  await Promise.all(workers)
}

// ===== 单文件上传流水线 =====

async function uploadOneFile(task) {
  if (task.status === 'uploading') return  // 防重入
  task.status = 'uploading'
  task.progress = 0
  task.error = ''
  try {
    // 1. 计算 MD5（进度 0-20%）
    const md5 = await calculateMD5(task.file, (p) => {
      task.progress = Math.floor(p * 0.2)
    })

    const totalChunks = Math.ceil(task.file.size / CHUNK_SIZE)

    // 2. 初始化上传任务
    const initRes = await uploadApi.initUpload({
      fileMd5: md5,
      fileName: task.file.name,
      fileSize: task.file.size,
      chunkSize: CHUNK_SIZE,
      totalChunks,
      title: task.title,
      description: form.description,
      collectionId: form.collectionId || undefined,
      // ch29：可见性先在 init 落到 video_uploads，merge 时再传一次作为最终值
      visibility: form.visibility,
      // 标签先在 init 落到 video_uploads，续传/刷新后仍能带上；merge 时再传一次作为最终值
      tags: form.tags.length ? form.tags : undefined
    })

    // 3. 秒传命中
    if (initRes.data.uploaded) {
      task.progress = 100
      task.status = 'success'
      return
    }

    const uploadId = initRes.data.uploadId
    const uploadedChunks = initRes.data.uploadedChunks || []

    // 4. 上传分片（进度 20-98%）
    await uploadChunksConcurrently(task.file, uploadId, uploadedChunks, (p) => {
      task.progress = 20 + Math.floor(p * 0.78)
    })

    // 5. 合并（进度 98-100%）
    task.progress = 99
    await uploadApi.mergeUpload({
      uploadId,
      fileMd5: md5,
      visibility: form.visibility,
      tags: form.tags.length ? form.tags : undefined
    })

    task.progress = 100
    task.status = 'success'
  } catch (err) {
    task.status = 'error'
    task.error = err.message || '上传失败'
  }
}

// ===== 文件级并发池 =====

async function uploadFilesConcurrently(tasks, maxConcurrent = MAX_FILE_CONCURRENT) {
  let cursor = 0
  async function worker() {
    while (cursor < tasks.length) {
      const task = tasks[cursor++]
      await uploadOneFile(task)
    }
  }
  const workers = Array.from({ length: Math.min(maxConcurrent, tasks.length) }, () => worker())
  await Promise.all(workers)
}

// ===== 上传入口 =====

async function handleUpload() {
  const pendingTasks = uploadTasks.value.filter(t => t.status === 'pending')
  if (pendingTasks.length === 0) {
    ElMessage.warning('没有待上传的文件')
    return
  }

  // 校验标题
  const noTitle = pendingTasks.find(t => !t.title || !t.title.trim())
  if (noTitle) {
    ElMessage.warning(`请填写视频标题：${noTitle.file.name}`)
    return
  }

  await uploadFilesConcurrently(pendingTasks)

  // 完成汇总
  if (errorCount.value === 0) {
    ElMessage.success(uploadSuccessMessage(form.visibility, successCount.value))
  } else {
    ElMessage.warning(`成功 ${successCount.value} 个，失败 ${errorCount.value} 个`)
  }
}

async function retryTask(uid) {
  const task = uploadTasks.value.find(t => t.uid === uid)
  if (!task) return
  task.status = 'pending'
  task.progress = 0
  task.error = ''
  await uploadOneFile(task)
}

onMounted(() => {
  fetchMyCollections()
  loadTagOptions()
})

/** 标签候选：后端已有的视频标签（拉不到就只剩手动输入） */
async function loadTagOptions() {
  try {
    const res = await listTags()
    tagOptions.value = (res.data || []).filter(t => t.name && !t.sortBy).map(t => t.name)
  } catch (e) {
    tagOptions.value = []
  }
}
</script>

<style scoped>
.upload-page {
  max-width: 720px;
  margin: 0 auto;
  padding: 24px 24px 40px;
}
.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 24px;
}
.header h1 {
  font-size: 20px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0;
}
.upload-card {
  padding: 16px;
  border-radius: 12px;
}
.el-upload__tip {
  color: var(--yt-text-secondary);
  font-size: 13px;
  margin-top: 8px;
  line-height: 1.6;
}
.collection-select-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.collection-select-row .el-select {
  flex: 1;
}
.collection-select-row .el-button {
  flex-shrink: 0;
}
.visibility-field {
  width: 100%;
}
.visibility-tip {
  width: 100%;
  font-size: 12px;
  color: var(--yt-text-subtle);
  margin-top: 4px;
  line-height: 1.5;
}

/* 文件列表 */
.task-list {
  margin-top: 20px;
}
.task-item {
  padding: 12px 16px;
  border: 1px solid var(--yt-border);
  border-radius: 8px;
  margin-bottom: 12px;
  background: var(--yt-surface-subtle);
}
.task-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.task-name {
  flex: 1;
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.task-size {
  font-size: 12px;
  color: var(--yt-text-secondary);
  flex-shrink: 0;
}
.task-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.title-label {
  font-size: 13px;
  color: var(--yt-text-secondary);
  flex-shrink: 0;
}
.task-ai-hint {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 8px 12px;
  margin-bottom: 8px;
  background: var(--yt-ai-hint-bg);
  border: 1px dashed var(--yt-ai-hint-border);
  border-radius: 6px;
}
.ai-desc,
.ai-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 13px;
}
.ai-label {
  color: var(--yt-ai-hint-label);
  flex-shrink: 0;
}
.ai-text {
  color: var(--yt-ai-hint-text);
}
.ai-tag {
  cursor: pointer;
}
.task-progress {
  width: 100%;
}
.task-status-text {
  font-size: 12px;
  color: var(--yt-text-secondary);
  margin-top: 4px;
}
.success-text {
  color: var(--yt-status-success-fg-alt);
}
.error-text {
  color: var(--yt-status-error-fg);
}

/* 总体进度 */
.overall-progress {
  margin-top: 20px;
}
.status-text {
  font-size: 13px;
  color: var(--yt-text-secondary);
  margin-top: 8px;
}

/* 操作按钮 */
.upload-actions {
  margin-top: 20px;
  display: flex;
  gap: 12px;
}

/* 上传汇总 */
.upload-summary {
  margin-top: 24px;
  padding: 20px;
  background: var(--yt-status-success-bg);
  border-radius: 8px;
  text-align: center;
}
.upload-summary p {
  margin: 0 0 16px;
  font-size: 14px;
  color: var(--yt-status-success-fg-alt);
}
</style>
