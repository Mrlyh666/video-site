<template>
  <div class="admin-users">
    <!-- 搜索栏 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索用户名"
        clearable
        style="width: 240px"
        @keyup.enter="fetchUsers"
      />
      <el-select v-model="isBanned" placeholder="全部状态" clearable style="width: 120px" @change="fetchUsers">
        <el-option label="正常" :value="0" />
        <el-option label="已封禁" :value="1" />
      </el-select>
      <el-button type="primary" @click="fetchUsers">搜索</el-button>
    </div>

    <!-- 用户表格 -->
    <el-table :data="users" stripe border style="width: 100%">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column label="用户名" min-width="120">
        <template #default="{ row }">
          <el-avatar :size="28" :src="row.avatar || undefined" class="table-avatar">
            {{ (row.username || '?').charAt(0).toUpperCase() }}
          </el-avatar>
          <span style="margin-left: 8px;">{{ row.username }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="email" label="邮箱" min-width="180" show-overflow-tooltip />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.isBanned === 1 ? 'danger' : 'success'" size="small">
            {{ row.isBanned === 1 ? '已封禁' : '正常' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" label="注册时间" width="180">
        <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.isBanned === 0" type="warning" size="small" @click="handleBan(row)">封禁</el-button>
          <el-button v-else type="success" size="small" @click="handleUnban(row)">解封</el-button>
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
        @current-change="fetchUsers"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listUsers, banUser, unbanUser, deleteUser } from '../../api/admin'

const users = ref([])
const keyword = ref('')
const isBanned = ref(null)
const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)

async function fetchUsers() {
  try {
    const res = await listUsers({
      keyword: keyword.value || undefined,
      isBanned: isBanned.value ?? undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    users.value = res.data.records || []
    total.value = res.data.total || 0
  } catch (err) {
    // 错误已在拦截器处理
  }
}

async function handleBan(row) {
  try {
    await ElMessageBox.confirm(`确定要封禁用户「${row.username}」吗？`, '封禁用户', { type: 'warning' })
  } catch { return }
  try {
    await banUser(row.id)
    ElMessage.success('已封禁')
    fetchUsers()
  } catch (e) { /* 拦截器已处理 */ }
}

async function handleUnban(row) {
  try {
    await unbanUser(row.id)
    ElMessage.success('已解封')
    fetchUsers()
  } catch (e) { /* 拦截器已处理 */ }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确定要删除用户「${row.username}」吗？此操作将清除该用户的所有数据（视频、评论、弹幕、私信等），不可恢复。`, '删除用户', { type: 'warning', confirmButtonText: '确认删除' })
  } catch { return }
  try {
    await deleteUser(row.id)
    ElMessage.success('已删除')
    fetchUsers()
  } catch (e) { /* 拦截器已处理 */ }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onMounted(fetchUsers)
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

.table-avatar {
  vertical-align: middle;
}
</style>
