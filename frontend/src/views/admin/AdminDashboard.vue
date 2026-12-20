<template>
  <div class="admin-dashboard">
    <!-- 统计卡片 -->
    <el-row :gutter="20" class="stat-row">
      <el-col :span="4" v-for="card in statCards" :key="card.label">
        <div class="stat-card">
          <div class="stat-value">{{ card.value }}</div>
          <div class="stat-label">{{ card.label }}</div>
        </div>
      </el-col>
    </el-row>

    <!-- 封禁用户数 -->
    <el-row :gutter="20" class="stat-row">
      <el-col :span="4">
        <div class="stat-card stat-card-danger">
          <div class="stat-value">{{ stats.bannedUsers || 0 }}</div>
          <div class="stat-label">封禁用户</div>
        </div>
      </el-col>
    </el-row>

    <!-- 最近视频 -->
    <el-card class="recent-card" shadow="never">
      <template #header>
        <span class="card-title">最近视频</span>
      </template>
      <el-table :data="stats.recentVideos || []" stripe>
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="uploaderId" label="上传者ID" width="100" />
        <el-table-column prop="views" label="播放量" width="100" />
        <el-table-column prop="likes" label="点赞" width="80" />
        <el-table-column prop="createdAt" label="上传时间" width="180">
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 最近用户 -->
    <el-card class="recent-card" shadow="never">
      <template #header>
        <span class="card-title">最近注册用户</span>
      </template>
      <el-table :data="stats.recentUsers || []" stripe>
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column label="用户名" min-width="150">
          <template #default="{ row }">
            <el-avatar :size="24" :src="row.avatar || undefined" class="table-avatar">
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
          <template #default="{ row }">
            {{ formatDate(row.createdAt) }}
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted, computed } from 'vue'
import { getStats } from '../../api/admin'

const stats = ref({})

const statCards = computed(() => [
  { label: '总用户', value: stats.value.totalUsers ?? 0 },
  { label: '总视频', value: stats.value.totalVideos ?? 0 },
  { label: '总评论', value: stats.value.totalComments ?? 0 },
  { label: '总播放', value: stats.value.totalViews ?? 0 },
  { label: '总弹幕', value: stats.value.totalDanmaku ?? 0 },
  { label: '总关注', value: stats.value.totalFollows ?? 0 },
])

async function fetchStats() {
  try {
    const res = await getStats()
    stats.value = res.data
  } catch (err) {
    // 错误已在拦截器处理
  }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const pad = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onMounted(fetchStats)
</script>

<style scoped>
.stat-row {
  margin-bottom: 16px;
}

.stat-card {
  background: var(--yt-bg-surface);
  border-radius: 8px;
  padding: 20px;
  text-align: center;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
}

.stat-card-danger {
  border-left: 3px solid var(--yt-red);
}

.stat-value {
  font-size: 28px;
  font-weight: 700;
  color: var(--yt-text-primary);
}

.stat-label {
  font-size: 13px;
  color: var(--yt-text-secondary);
  margin-top: 4px;
}

.recent-card {
  margin-top: 20px;
  border: 1px solid var(--yt-admin-card-border);
}

.card-title {
  font-size: 16px;
  font-weight: 500;
  color: var(--yt-text-primary);
}

.table-avatar {
  vertical-align: middle;
}
</style>
