<template>
  <div class="admin-comments">
    <!-- 搜索栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索评论内容"
        clearable
        style="width: 240px"
        @keyup.enter="fetchComments"
      />
      <el-button type="primary" @click="fetchComments">搜索</el-button>
    </div>

    <!-- 评论表格 -->
    <el-table :data="comments" stripe border style="width: 100%">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="userId" label="用户ID" width="80" />
      <el-table-column prop="videoId" label="视频ID" width="80" />
      <el-table-column prop="content" label="内容" min-width="250" show-overflow-tooltip />
      <el-table-column prop="createdAt" label="时间" width="180">
        <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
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
        @current-change="fetchComments"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listComments, deleteComment } from '../../api/admin'

const comments = ref([])
const keyword = ref('')
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

async function fetchComments() {
  try {
    const res = await listComments({
      keyword: keyword.value || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    comments.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (err) {
    // 错误已在拦截器处理
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm('确定要删除这条评论吗？', '删除评论', { type: 'warning', confirmButtonText: '确认删除' })
  } catch { return }
  try {
    await deleteComment(row.id)
    ElMessage.success('已删除')
    fetchComments()
  } catch (e) { /* 拦截器已处理 */ }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onMounted(fetchComments)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 20px;
}

.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}
</style>
