<template>
  <div class="notifications-content">
    <div class="notif-header">
      <h2>消息通知</h2>
      <div class="notif-actions">
        <span v-if="unread > 0" class="unread-text">{{ unread }} 条未读</span>
        <el-button size="small" :disabled="unread === 0" @click="markAllRead">全部已读</el-button>
      </div>
    </div>

    <div class="notif-list" v-loading="loading">
      <div
        v-for="n in notifications"
        :key="n.id"
        class="notif-card"
        :class="{ unread: n.isRead === 0 }"
        @click="openNotification(n)"
      >
        <el-avatar :size="40" class="notif-avatar">
          <img v-if="n.actorAvatar" :src="n.actorAvatar" class="avatar-img" />
          <template v-else>{{ (n.actorUsername || (n.actorId ? '用户' : '管理员')).charAt(0) }}</template>
        </el-avatar>
        <div class="notif-body">
          <div class="notif-line">
            <span class="notif-actor">{{ n.actorUsername || (n.actorId ? '用户' + n.actorId : '管理员') }}</span>
            <span class="notif-action">{{ actionText(n.type) }}</span>
          </div>
          <div class="notif-content">{{ n.content }}</div>
          <div class="notif-time">{{ formatTime(n.createdAt) }}</div>
        </div>
        <span v-if="n.isRead === 0" class="dot"></span>
      </div>
      <div v-if="!loading && notifications.length === 0" class="empty">
        <p>暂无通知</p>
      </div>
    </div>

    <div v-if="total > pageSize" class="pagination">
      <el-pagination
        v-model:current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next"
        @current-change="fetchNotifications"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useWsStore } from '../stores/ws'
import * as notifApi from '../api/notification'

const router = useRouter()
const wsStore = useWsStore()

const notifications = ref([])
const loading = ref(false)
const unread = ref(0)
const total = ref(0)
const pageNum = ref(1)
const pageSize = 20

function actionText(type) {
  const map = {
    like: '赞了你的视频',
    collect: '收藏了你的视频',
    follow: '关注了你',
    comment: '评论了你的视频',
    video_hidden: '下架了你的视频',
    video_approved: '视频审核通过',
    video_rejected: '视频未通过审核'
  }
  return map[type] || '与你互动'
}

function formatTime(createdAt) {
  if (!createdAt) return ''
  const date = new Date(createdAt)
  const now = new Date()
  const diff = now - date
  if (diff < 60000) return '刚刚'
  if (diff < 3600000) return Math.floor(diff / 60000) + '分钟前'
  if (diff < 86400000) return Math.floor(diff / 3600000) + '小时前'
  return `${date.getMonth() + 1}月${date.getDate()}日`
}

async function fetchUnreadCount() {
  try {
    const res = await notifApi.getUnreadNotifications()
    unread.value = Number(res.data) || 0
  } catch (e) {
    // 角标失败不影响列表
  }
}

async function fetchNotifications() {
  loading.value = true
  try {
    const res = await notifApi.getNotifications(pageNum.value, pageSize)
    notifications.value = res.data.records || []
    total.value = res.data.total || 0
    // 未读数用服务端统计（全表），不再只数当前页
    await fetchUnreadCount()
    wsStore.refreshUnread()
  } catch (e) {
    ElMessage.error('加载通知失败')
  } finally {
    loading.value = false
  }
}

async function openNotification(n) {
  if (n.isRead === 0) {
    await notifApi.markNotificationRead(n.id)
    n.isRead = 1
    await fetchUnreadCount()
    wsStore.unreadCount = Math.max(0, wsStore.unreadCount - 1)
  }
  if (n.videoId && n.type !== 'follow') {
    router.push(`/video/${n.videoId}`)
  } else if (n.actorId) {
    router.push(`/user/${n.actorId}`)
  }
}

async function markAllRead() {
  try {
    await notifApi.markAllNotificationsRead()
    notifications.value.forEach(n => n.isRead = 1)
    unread.value = 0
    wsStore.unreadCount = 0
    ElMessage.success('已全部标记为已读')
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

onMounted(() => {
  fetchNotifications()
})
</script>

<style scoped>
.notifications-content {
  padding: 24px 24px 40px;
  max-width: 800px;
}

.notif-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 0;
  border-bottom: 1px solid var(--yt-border);
  margin-bottom: 16px;
}
.notif-header h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.notif-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}
.unread-text {
  font-size: 13px;
  color: var(--yt-text-secondary);
}

.notif-list {
  min-height: 400px;
}
.notif-card {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 16px;
  background: var(--yt-bg-surface);
  border-radius: 12px;
  border: 1px solid var(--yt-border);
  margin-bottom: 12px;
  cursor: pointer;
  transition: all 0.2s;
  position: relative;
}
.notif-card:hover {
  border-color: var(--yt-text-primary);
  background: var(--yt-bg-page);
}
.notif-card.unread {
  background: var(--yt-bg-surface);
}
.notif-avatar {
  flex-shrink: 0;
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
}
.notif-body {
  flex: 1;
  min-width: 0;
}
.notif-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.notif-actor {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.notif-action {
  font-size: 14px;
  color: var(--yt-text-secondary);
}
.notif-content {
  font-size: 13px;
  color: var(--yt-text-secondary);
  margin-top: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.notif-time {
  font-size: 12px;
  color: var(--yt-text-muted);
  margin-top: 4px;
}
.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--yt-red);
  flex-shrink: 0;
  margin-top: 6px;
}

.empty {
  text-align: center;
  padding: 80px 0;
  color: var(--yt-text-secondary);
}
.pagination {
  display: flex;
  justify-content: center;
  margin-top: 40px;
}
</style>
