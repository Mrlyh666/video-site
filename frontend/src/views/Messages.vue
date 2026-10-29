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
          <el-avatar :size="42" class="conv-avatar">
            <img v-if="conv.otherUserAvatar" :src="conv.otherUserAvatar" class="avatar-img" />
            <template v-else>{{ (conv.otherUserName || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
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
          <el-avatar :size="36" class="chat-avatar">
            <img v-if="otherUserAvatar" :src="otherUserAvatar" class="avatar-img" />
            <template v-else>{{ (otherUserName || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <span class="chat-title">{{ otherUserName || '聊天' }}</span>
        </div>

        <!-- 消息列表 -->
        <div class="message-list" ref="messageList" v-loading="loadingMessages">
          <template v-for="msg in messages" :key="msg.id">
            <div
              class="message-row"
              :class="{ 'mine': msg.senderId === userStore.userId }"
            >
              <el-avatar
                :size="36"
                class="msg-avatar"
                v-if="msg.senderId !== userStore.userId"
              >
                <img v-if="otherUserAvatar" :src="otherUserAvatar" class="avatar-img" />
                <template v-else>{{ (otherUserName || '?').charAt(0).toUpperCase() }}</template>
              </el-avatar>
              <div class="msg-body">
                <div class="msg-bubble">{{ msg.content }}</div>
                <div class="msg-time">{{ formatMsgTime(msg.createdAt) }}</div>
              </div>
              <el-avatar
                :size="36"
                class="msg-avatar"
                v-if="msg.senderId === userStore.userId"
              >
                <img v-if="userStore.avatar" :src="userStore.avatar" class="avatar-img" />
                <template v-else>{{ userStore.username.charAt(0).toUpperCase() }}</template>
              </el-avatar>
            </div>
          </template>
          <div v-if="!loadingMessages && messages.length === 0" class="msg-empty">
            暂无消息，发送第一条吧
          </div>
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
import { ElMessage } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()

const userStore = useUserStore()

const conversations = ref([])
const loadingConversations = ref(false)
const totalUnread = ref(0)

const selectedUserId = ref(null)
const messages = ref([])
const loadingMessages = ref(false)
const messageText = ref('')
const messageList = ref(null)

let pollTimer = null

const currentConversation = computed(() => {
  return conversations.value.find(c => c.otherUserId === selectedUserId.value)
})

const otherUserName = computed(() => {
  return currentConversation.value?.otherUserName || null
})

const otherUserAvatar = computed(() => {
  return currentConversation.value?.otherUserAvatar || null
})

async function fetchConversations() {
  loadingConversations.value = true
  try {
    const res = await request.get('/messages/conversations')
    conversations.value = res.data || []
    totalUnread.value = conversations.value.reduce((sum, c) => sum + (c.unreadCount || 0), 0)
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
    messages.value = res.data.records || []
    await nextTick()
    scrollToBottom()
  } catch (e) {
    ElMessage.error('加载聊天记录失败')
  } finally {
    loadingMessages.value = false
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
    messages.value = res.data.records || []
    await nextTick()
    scrollToBottom()
    fetchConversations()
  } catch (e) {
    ElMessage.error('发送失败')
  }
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

function startPolling() {
  pollTimer = setInterval(async () => {
    await fetchConversations()
    if (selectedUserId.value) {
      try {
        const res = await request.get(`/messages/${selectedUserId.value}`)
        const newMessages = res.data.records || []
        if (newMessages.length !== messages.value.length) {
          messages.value = newMessages
          nextTick(scrollToBottom)
        }
      } catch (e) {
        // ignore
      }
    }
  }, 5000)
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
        unreadCount: 0
      })
      // Fetch user info for the placeholder conversation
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
  startPolling()
})

onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.messages-page {
  display: flex;
  height: calc(100vh - 56px);
  background: #f4f5f7;
}

/* 头像内图片 */
.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

/* 左侧对话列表 */
.conversation-list {
  width: 320px;
  background: #fff;
  border-right: 1px solid #e8e9eb;
  display: flex;
  flex-direction: column;
}
.conversation-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid #e8e9eb;
}
.conversation-header h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #18191c;
}
.unread-badge {
  background: #fb7299;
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
  border-bottom: 1px solid #f4f5f7;
  transition: background 0.2s;
}
.conversation-item:hover {
  background: #f4f5f7;
}
.conversation-item.active {
  background: #fff0f3;
}
.conv-avatar {
  flex-shrink: 0;
  background: #fb7299;
  color: #fff;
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
  font-weight: 600;
  color: #18191c;
}
.conv-time {
  font-size: 12px;
  color: #9499a0;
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
  color: #9499a0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conv-unread {
  background: #fb7299;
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
  color: #9499a0;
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
  gap: 8px;
  padding: 12px 20px;
  border-bottom: 1px solid #e8e9eb;
}
.chat-avatar {
  flex-shrink: 0;
  background: #fb7299;
  color: #fff;
}
.chat-title {
  font-size: 16px;
  font-weight: 600;
  color: #18191c;
}
.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  background: #f4f5f7;
}

/* Bilibili 风格消息行 */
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
  background: #fb7299;
  color: #fff;
  font-size: 14px;
}
.message-row.mine .msg-avatar {
  background: #fb7299;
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
  border-radius: 12px;
  font-size: 14px;
  line-height: 20px;
  word-break: break-word;
  background: #fff;
  color: #18191c;
  border-bottom-left-radius: 4px;
}
.message-row.mine .msg-bubble {
  background: #fb7299;
  color: #fff;
  border-bottom-left-radius: 12px;
  border-bottom-right-radius: 4px;
}
.msg-time {
  font-size: 11px;
  color: #c0c4cc;
  padding: 0 4px;
}
.msg-empty {
  text-align: center;
  padding: 60px 0;
  color: #9499a0;
  font-size: 14px;
}
.message-input-area {
  padding: 12px 20px;
  border-top: 1px solid #e8e9eb;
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
  color: #9499a0;
}
.placeholder-icon {
  font-size: 64px;
  margin-bottom: 16px;
}
</style>
