<template>
  <div class="messages-page">
    <!-- 左侧对话列表 -->
    <div class="conversation-list">
      <div class="conversation-header">
        <h2>私信</h2>
        <span class="unread-badge" v-if="totalUnread > 0">{{ totalUnread }}</span>
      </div>
      <div class="conversation-items" v-loading="loadingConversations">
        <div
          v-for="conv in conversations"
          :key="conv.otherUserId"
          class="conversation-item"
          :class="{ active: conv.otherUserId === selectedUserId }"
          @click="openConversation(conv.otherUserId)"
        >
          <div class="conv-avatar-wrapper">
            <el-avatar :size="42" :src="conv.otherUserAvatar || undefined" class="conv-avatar">
              {{ (conv.otherUserName || '?').charAt(0).toUpperCase() }}
            </el-avatar>
            <span class="online-dot" v-if="conv.online"></span>
          </div>
          <div class="conv-info">
            <div class="conv-top">
              <span class="conv-name">{{ conv.otherUserName || '用户' + conv.otherUserId }}</span>
              <span class="conv-time">{{ formatTime(conv.lastMessageTime) }}</span>
            </div>
            <div class="conv-bottom">
              <span class="conv-last-msg">{{ conv.lastMessageContent || '开始对话吧' }}</span>
              <span class="conv-unread" v-if="conv.unreadCount > 0">{{ conv.unreadCount }}</span>
            </div>
          </div>
        </div>
        <div v-if="!loadingConversations && conversations.length === 0" class="conv-empty">
          暂无私信
        </div>
      </div>
    </div>

    <!-- 右侧聊天窗口 -->
    <div class="chat-window">
      <template v-if="selectedUserId">
        <!-- 聊天头部 -->
        <div class="chat-header">
          <div class="chat-header-left">
            <div class="chat-avatar-wrapper">
              <el-avatar :size="36" :src="otherUserAvatar || undefined" class="chat-avatar">
                {{ (otherUserName || '?').charAt(0).toUpperCase() }}
              </el-avatar>
              <span class="online-dot" v-if="otherUserOnline"></span>
            </div>
            <div class="chat-title-wrapper">
              <span class="chat-title">{{ otherUserName || '聊天' }}</span>
              <span class="chat-status">{{ otherUserOnline ? '在线' : '离线' }}</span>
            </div>
          </div>
          <el-button text size="small" class="del-conv-btn" @click="handleDeleteConversation" type="danger">
            删除对话
          </el-button>
        </div>

        <!-- 消息列表 -->
        <div class="message-list" ref="messageList" v-loading="loadingMessages" @scroll="handleScroll">
          <div class="load-more-hint" v-if="hasMore">
            <span @click="loadMore">加载更多消息</span>
          </div>
          <div class="load-more-hint" v-if="loadingMore">
            <span>加载中...</span>
          </div>
          <div v-if="!loadingMessages && !loadingMore && messages.length === 0" class="msg-empty">
            暂无消息，发送第一条吧
          </div>
          <template v-for="(group, dateLabel) in messageGroups" :key="dateLabel">
            <div class="date-divider">
              <span>{{ dateLabel }}</span>
            </div>
            <template v-for="msg in group" :key="msg.id">
              <div
                class="message-row"
                :class="{ 'mine': msg.senderId === userStore.userId }"
              >
                <el-avatar
                  :size="36"
                  :src="msg.senderId === userStore.userId ? (userStore.avatar || undefined) : (otherUserAvatar || undefined)"
                  class="msg-avatar"
                >
                  {{ (msg.senderId === userStore.userId ? userStore.username : otherUserName || '?').charAt(0).toUpperCase() }}
                </el-avatar>
                <div class="msg-body">
                  <div class="msg-bubble">{{ msg.content }}</div>
                  <div class="msg-time-row">
                    <span class="msg-time">{{ formatMsgTime(msg.createdAt) }}</span>
                    <el-button
                      v-if="msg.senderId === userStore.userId"
                      text
                      size="small"
                      class="msg-delete-btn"
                      @click="handleDeleteMessage(msg)"
                    >
                      删除
                    </el-button>
                  </div>
                </div>
              </div>
            </template>
          </template>
        </div>

        <!-- 输入框 -->
        <div class="message-input-area">
          <el-input
            v-model="messageText"
            type="textarea"
            :rows="3"
            placeholder="输入消息..."
            @keydown.enter.exact.prevent="sendMessage"
            resize="none"
          />
          <el-button type="primary" @click="sendMessage" :disabled="!messageText.trim()">
            发送
          </el-button>
        </div>
      </template>
      <div v-else class="chat-placeholder">
        <div class="placeholder-icon">💬</div>
        <p>选择左侧对话开始聊天</p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'

const route = useRoute()
const router = useRouter()

const userStore = useUserStore()
const wsStore = useWsStore()

const conversations = ref([])
const loadingConversations = ref(false)
const totalUnread = ref(0)

const selectedUserId = ref(null)
const messages = ref([])
const loadingMessages = ref(false)
const loadingMore = ref(false)
const hasMore = ref(false)
const oldestMessageId = ref(null)
const messageText = ref('')
const messageList = ref(null)
const otherUserOnline = ref(false)

let offChatMessage = null
let offPresenceChange = null

const currentConversation = computed(() => {
  return conversations.value.find(c => c.otherUserId === selectedUserId.value)
})

const otherUserName = computed(() => {
  return currentConversation.value?.otherUserName || null
})

const otherUserAvatar = computed(() => {
  return currentConversation.value?.otherUserAvatar || null
})

/**
 * 按日期分组消息。
 * 返回 { '今天': [...], '昨天': [...], '更早': [...] }
 */
const messageGroups = computed(() => {
  const groups = {}
  for (const msg of messages.value) {
    const label = formatDateLabel(msg.createdAt)
    if (!groups[label]) groups[label] = []
    groups[label].push(msg)
  }
  return groups
})

function formatDateLabel(createdAt) {
  if (!createdAt) return '今天'
  const date = new Date(createdAt)
  const now = new Date()
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const msgDay = new Date(date.getFullYear(), date.getMonth(), date.getDate())
  const diffDays = Math.floor((today - msgDay) / 86400000)
  if (diffDays === 0) return '今天'
  if (diffDays === 1) return '昨天'
  return '更早'
}

async function fetchConversations() {
  loadingConversations.value = true
  try {
    const res = await request.get('/messages/conversations')
    conversations.value = res.data || []
    totalUnread.value = conversations.value.reduce((sum, c) => sum + (c.unreadCount || 0), 0)
    // 更新已选中对话的在线状态
    if (selectedUserId.value) {
      const conv = conversations.value.find(c => c.otherUserId === selectedUserId.value)
      if (conv) otherUserOnline.value = conv.online || false
    }
    if (!selectedUserId.value && conversations.value.length > 0) {
      openConversation(conversations.value[0].otherUserId)
    }
  } catch (e) {
    // ignore
  } finally {
    loadingConversations.value = false
  }
}

async function openConversation(userId) {
  selectedUserId.value = userId
  loadingMessages.value = true
  try {
    const res = await request.get(`/messages/${userId}`)
    messages.value = res.data || []
    hasMore.value = messages.value.length >= 20
    oldestMessageId.value = messages.value.length > 0 ? messages.value[0].id : null

    // 标记已读
    request.put(`/messages/read/${userId}`).catch(() => {})

    // 获取在线状态
    try {
      const onlineRes = await request.get(`/messages/online/${userId}`)
      otherUserOnline.value = onlineRes.data || false
    } catch (e) {
      otherUserOnline.value = false
    }

    await nextTick()
    scrollToBottom()
    // 刷新对话列表（更新未读数）
    fetchConversations()
  } catch (e) {
    ElMessage.error('加载聊天记录失败')
  } finally {
    loadingMessages.value = false
  }
}

async function loadMore() {
  if (!oldestMessageId.value || loadingMore.value) return
  loadingMore.value = true
  try {
    const res = await request.get(`/messages/${selectedUserId.value}`, {
      params: { beforeId: oldestMessageId.value, pageSize: 20 }
    })
    const olderMessages = res.data || []
    if (olderMessages.length === 0) {
      hasMore.value = false
    } else {
      messages.value = [...olderMessages, ...messages.value]
      oldestMessageId.value = olderMessages[0].id
      hasMore.value = olderMessages.length >= 20
      // 保持滚动位置
      await nextTick()
      const el = messageList.value
      const scrollDiff = el.scrollHeight - el.scrollTop
      el.scrollTop = el.scrollHeight - scrollDiff
    }
  } catch (e) {
    ElMessage.error('加载更多消息失败')
  } finally {
    loadingMore.value = false
  }
}

function handleScroll() {
  if (!messageList.value || loadingMore.value) return
  // 滚动到顶部附近时自动加载更多
  if (messageList.value.scrollTop < 50 && hasMore.value) {
    loadMore()
  }
}

async function sendMessage() {
  const content = messageText.value.trim()
  if (!content || !selectedUserId.value) return
  try {
    await request.post('/messages', {
      receiverId: selectedUserId.value,
      content: content
    })
    messageText.value = ''
    const res = await request.get(`/messages/${selectedUserId.value}`)
    messages.value = res.data || []
    hasMore.value = messages.value.length >= 20
    oldestMessageId.value = messages.value.length > 0 ? messages.value[0].id : null
    await nextTick()
    scrollToBottom()
    fetchConversations()
  } catch (e) {
    ElMessage.error('发送失败')
  }
}

function handleDeleteMessage(msg) {
  ElMessageBox.confirm(
    '确定要删除这条消息吗？',
    '删除消息',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  ).then(async () => {
    try {
      await request.delete(`/messages/${msg.id}`)
      messages.value = messages.value.filter(m => m.id !== msg.id)
      ElMessage.success('消息已删除')
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

function handleDeleteConversation() {
  if (!selectedUserId.value) return
  ElMessageBox.confirm(
    `确定要删除与「${otherUserName.value || '该用户'}」的所有消息记录吗？此操作不可恢复。`,
    '删除对话',
    { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
  ).then(async () => {
    try {
      await request.delete(`/messages/conversation/${selectedUserId.value}`)
      ElMessage.success('对话已删除')
      messages.value = []
      selectedUserId.value = null
      fetchConversations()
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

function scrollToBottom() {
  if (messageList.value) {
    messageList.value.scrollTop = messageList.value.scrollHeight
  }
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

function formatMsgTime(createdAt) {
  if (!createdAt) return ''
  const date = new Date(createdAt)
  return `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`
}

onMounted(async () => {
  await fetchConversations()
  const to = route.query.to
  if (to) {
    const targetUserId = Number(to)
    if (!conversations.value.find(c => c.otherUserId === targetUserId)) {
      conversations.value.unshift({
        otherUserId: targetUserId,
        otherUserName: null,
        otherUserAvatar: null,
        lastMessageContent: '',
        lastMessageTime: null,
        unreadCount: 0,
        online: false
      })
      try {
        const res = await request.get(`/users/${targetUserId}`)
        const u = res.data
        const conv = conversations.value[0]
        conv.otherUserName = u.username
        conv.otherUserAvatar = u.avatar
      } catch (e) {
        // ignore
      }
    }
    openConversation(targetUserId)
  } else if (conversations.value.length > 0) {
    openConversation(conversations.value[0].otherUserId)
  }
  offChatMessage = wsStore.onChatMessage((incoming) => {
    // 直接追加新消息，避免全量重新拉取导致闪烁
    if (selectedUserId.value && incoming.senderId === selectedUserId.value) {
      messages.value.push(incoming)
      messages.value.sort((a, b) => new Date(a.createdAt) - new Date(b.createdAt))
      // 滚动到底部
      nextTick(() => scrollToBottom())
    }
    fetchConversations()
  })

  offPresenceChange = wsStore.onPresenceChange((userId, online) => {
    // 更新对话列表中该用户的在线状态
    const conv = conversations.value.find(c => c.otherUserId === userId)
    if (conv) {
      conv.online = online
    }
    // 更新当前聊天窗口的在线状态
    if (selectedUserId.value && userId === selectedUserId.value) {
      otherUserOnline.value = online
    }
  })
})

onUnmounted(() => {
  if (offChatMessage) offChatMessage()
  if (offPresenceChange) offPresenceChange()
})
</script>

<style scoped>
.messages-page {
  display: flex;
  height: calc(100vh - 56px);
  background: #fff;
}

/* 左侧对话列表 */
.conversation-list {
  width: 320px;
  background: #fff;
  border-right: 1px solid #e5e5e5;
  display: flex;
  flex-direction: column;
}
.conversation-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid #e5e5e5;
}
.conversation-header h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 500;
  color: #0f0f0f;
}
.unread-badge {
  background: #FF0000;
  color: #fff;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 10px;
  min-width: 20px;
  text-align: center;
}
.conversation-items {
  flex: 1;
  overflow-y: auto;
}
.conversation-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 20px;
  cursor: pointer;
  border-bottom: 1px solid #f2f2f2;
  transition: background 0.2s;
}
.conversation-item:hover {
  background: #f9f9f9;
}
.conversation-item.active {
  background: #f2f2f2;
}
.conv-avatar-wrapper {
  position: relative;
  flex-shrink: 0;
}
.conv-avatar {
  background: #FF0000;
  color: #fff;
}
.online-dot {
  position: absolute;
  bottom: 0;
  right: 0;
  width: 10px;
  height: 10px;
  background: #4CAF50;
  border-radius: 50%;
  border: 2px solid #fff;
}
.conv-info {
  flex: 1;
  min-width: 0;
}
.conv-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.conv-name {
  font-size: 14px;
  font-weight: 500;
  color: #0f0f0f;
}
.conv-time {
  font-size: 12px;
  color: #606060;
  flex-shrink: 0;
  margin-left: 8px;
}
.conv-bottom {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 4px;
}
.conv-last-msg {
  font-size: 13px;
  color: #606060;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conv-unread {
  background: #FF0000;
  color: #fff;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 8px;
  margin-left: 8px;
  flex-shrink: 0;
}
.conv-empty {
  text-align: center;
  padding: 60px 0;
  color: #606060;
  font-size: 14px;
}

/* 右侧聊天窗口 */
.chat-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: #fff;
}
.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 20px;
  border-bottom: 1px solid #e5e5e5;
}
.chat-header-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.chat-avatar-wrapper {
  position: relative;
  flex-shrink: 0;
}
.chat-avatar {
  background: #FF0000;
  color: #fff;
}
.chat-title-wrapper {
  display: flex;
  flex-direction: column;
}
.chat-title {
  font-size: 16px;
  font-weight: 500;
  color: #0f0f0f;
}
.chat-status {
  font-size: 12px;
  color: #606060;
}
.del-conv-btn {
  color: #ff4444 !important;
}
.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  background: #f9f9f9;
}
.load-more-hint {
  text-align: center;
  padding: 8px 0;
}
.load-more-hint span {
  font-size: 13px;
  color: #6090ff;
  cursor: pointer;
}
.date-divider {
  text-align: center;
  margin: 8px 0;
}
.date-divider span {
  font-size: 12px;
  color: #909090;
  background: rgba(0,0,0,0.05);
  padding: 2px 12px;
  border-radius: 10px;
}

/* 消息行 */
.message-row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
}
.message-row.mine {
  flex-direction: row-reverse;
}
.msg-avatar {
  flex-shrink: 0;
  background: #FF0000;
  color: #fff;
  font-size: 14px;
}
.message-row.mine .msg-avatar {
  background: #0f0f0f;
  color: #fff;
}
.msg-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-width: 60%;
}
.message-row.mine .msg-body {
  align-items: flex-end;
}
.msg-bubble {
  padding: 10px 14px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 20px;
  word-break: break-word;
  background: #fff;
  color: #0f0f0f;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(0,0,0,0.05);
}
.message-row.mine .msg-bubble {
  background: #0f0f0f;
  color: #fff;
  border-bottom-left-radius: 16px;
  border-bottom-right-radius: 4px;
}
.msg-time-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.msg-time {
  font-size: 11px;
  color: #909090;
  padding: 0 4px;
}
.msg-delete-btn {
  font-size: 11px !important;
  color: #ff4444 !important;
  padding: 0 !important;
  height: auto !important;
  opacity: 0;
  transition: opacity 0.2s;
}
.message-row:hover .msg-delete-btn {
  opacity: 1;
}
.msg-empty {
  text-align: center;
  padding: 60px 0;
  color: #606060;
  font-size: 14px;
}
.message-input-area {
  padding: 12px 20px;
  border-top: 1px solid #e5e5e5;
  display: flex;
  gap: 12px;
  align-items: flex-end;
  background: #fff;
}
.message-input-area .el-input {
  flex: 1;
}
.message-input-area .el-button {
  flex-shrink: 0;
  border-radius: 20px;
  height: 36px;
}
.chat-placeholder {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #606060;
}
.placeholder-icon {
  font-size: 64px;
  margin-bottom: 16px;
}
</style>
