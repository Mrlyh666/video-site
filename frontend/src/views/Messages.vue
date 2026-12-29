<template>
  <div class="messages-page" :class="{ 'chat-open': !!selectedUserId }">
    <!-- 左侧对话列表（窄屏下单独占一屏） -->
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

    <!-- 右侧聊天窗口（窄屏下点开某人才显示） -->
    <div class="chat-window">
      <template v-if="selectedUserId">
        <!-- 聊天头部 -->
        <div class="chat-header">
          <div class="chat-header-left">
            <button class="chat-back" @click="goBackToList" aria-label="返回会话列表">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor">
                <path d="M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"/>
              </svg>
            </button>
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
          <el-button type="primary" @click="sendMessage" :disabled="sending || !messageText.trim()" :loading="sending">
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
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import { useWsStore } from '../stores/ws'
import { useVisualViewport } from '../composables/useVisualViewport'

const route = useRoute()
const router = useRouter()

const userStore = useUserStore()
const wsStore = useWsStore()

const conversations = ref([])
const loadingConversations = ref(false)
const totalUnread = ref(0)

const messages = ref([])
const loadingMessages = ref(false)
const loadingMore = ref(false)
const hasMore = ref(false)
const oldestMessageId = ref(null)
const messageText = ref('')
const sending = ref(false)
const messageList = ref(null)
const otherUserOnline = ref(false)

let offChatMessage = null
let offPresenceChange = null

// iOS 键盘跟随（第31章）：键盘弹出时布局视口不缩小，把聊天页高度绑定到
// visualViewport 高度，输入条正好落在键盘上方；高度含 56px 顶栏的扣除与 CSS 保持一致
const { keyboardVisible, start: startViewport, stop: stopViewport } = useVisualViewport()
/* pageStyle 已由全局 keyboardFollow 的 html.keyboard-open + --vvh 接管（见样式） */
watch(keyboardVisible, visible => {
  if (visible) nextTick(() => scrollToBottom())
})

// 当前会话来自路由参数：/messages 是列表，/messages/:userId 是聊天窗。
// 这样手机返回键天然回到列表，且单个对话可以分享链接。
const selectedUserId = computed(() => {
  const id = Number(route.params.userId)
  return Number.isInteger(id) && id > 0 ? id : null
})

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
    // 直接通过链接进入某个对话时，会话列表里可能还没有这个人
    if (selectedUserId.value && !currentConversation.value) {
      await ensureConversationEntry(selectedUserId.value)
    }
  } catch (e) {
    // ignore
  } finally {
    loadingConversations.value = false
  }
}

// 为不在会话列表里的用户补一条占位会话（用于 /messages/:id 直达）
async function ensureConversationEntry(userId) {
  if (!userId || conversations.value.some(c => c.otherUserId === userId)) return
  const placeholder = {
    otherUserId: userId,
    otherUserName: null,
    otherUserAvatar: null,
    lastMessageContent: '',
    lastMessageTime: null,
    unreadCount: 0,
    online: false
  }
  conversations.value = [placeholder, ...conversations.value]
  try {
    const res = await request.get(`/users/${userId}`)
    const u = res.data
    const conv = conversations.value.find(c => c.otherUserId === userId)
    if (conv) {
      conv.otherUserName = u.username
      conv.otherUserAvatar = u.avatar
    }
  } catch (e) {
    // ignore
  }
}

// 进入会话：只改路由，加载行为交给下面的 watch
function openConversation(userId) {
  if (!userId || userId === selectedUserId.value) return
  router.push({ name: 'Messages', params: { userId: String(userId) } })
}

async function loadMessages(userId) {
  loadingMessages.value = true
  try {
    const res = await request.get(`/messages/${userId}`)
    messages.value = res.data || []
    hasMore.value = messages.value.length >= 20
    oldestMessageId.value = messages.value.length > 0 ? messages.value[0].id : null

    // 标记已读：必须等接口返回再刷新会话列表，
    // 否则 fetchConversations 可能读到"还没标已读"的旧数据，未读角标会残留。
    const targetConv = conversations.value.find(c => c.otherUserId === userId)
    try {
      await request.put(`/messages/read/${userId}`)
    } catch (e) {
      // 标记失败不影响继续看消息
    }
    // 先本地把这一个会话的未读清掉，界面不用等列表接口回来
    if (targetConv && targetConv.unreadCount) {
      totalUnread.value = Math.max(0, totalUnread.value - targetConv.unreadCount)
      targetConv.unreadCount = 0
    }
    // 侧边栏角标跟着一起清
    wsStore.refreshMessagesUnread()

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

// 路由里的 userId 变化就重新加载：点会话、浏览器前进后退、直接访问链接都走这里
watch(selectedUserId, async (id) => {
  if (!id) {
    messages.value = []
    hasMore.value = false
    oldestMessageId.value = null
    otherUserOnline.value = false
    messageText.value = ''
    return
  }
  await ensureConversationEntry(id)
  await loadMessages(id)
}, { immediate: true })

// 返回会话列表：优先用浏览器后退（这样手机上按返回键和点返回按钮行为一致）
function goBackToList() {
  if (window.history.state && window.history.state.back) {
    router.back()
  } else {
    router.push({ name: 'Messages' })
  }
}

async function loadMore() {
  if (!oldestMessageId.value || loadingMore.value || !selectedUserId.value) return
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
  // sending 是发送锁：连按回车不会重复提交同一条
  if (!content || !selectedUserId.value || sending.value) return
  const receiverId = selectedUserId.value
  sending.value = true
  messageText.value = ''
  try {
    const res = await request.post('/messages', { receiverId, content })
    // 只把服务端返回的这条追加进来：不再整页重拉，
    // 否则会把用户往上翻加载过的历史消息重置成"最后 20 条"。
    const saved = res.data
    if (saved && !messages.value.some(m => m.id === saved.id)) {
      // 发送接口不返回 createdAt，直接用 now 补上：
      // 否则 new Date(null) 会变成 1970 年，排序把刚发的消息顶到列表最前面。
      if (!saved.createdAt) saved.createdAt = new Date().toISOString()
      // 接口按时间升序返回，直接追加即可，不要重新排序
      messages.value.push(saved)
      oldestMessageId.value = messages.value.length > 0 ? messages.value[0].id : null
    }
    await nextTick()
    scrollToBottom()
    // 会话列表里的"最后一条"要更新，但不阻塞输入
    fetchConversations()
  } catch (e) {
    // 失败把内容还给用户，别让人白打一遍
    messageText.value = messageText.value || content
    ElMessage.error('发送失败')
  } finally {
    sending.value = false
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
      goBackToList()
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
  // 键盘跟随监听（iOS 输入法不压缩布局视口，见 useVisualViewport）
  startViewport()
  // 兼容旧链接 /messages?to=123：换成新地址后由 watch 负责加载
  const to = Number(route.query.to)
  if (Number.isInteger(to) && to > 0) {
    router.replace({ name: 'Messages', params: { userId: String(to) } })
  }
  await fetchConversations()

  offChatMessage = wsStore.onChatMessage((incoming) => {
    // 直接追加新消息，避免全量重新拉取导致闪烁
    if (selectedUserId.value && incoming.senderId === selectedUserId.value) {
      // 按 id 去重：多标签页/断线重连后可能收到同一条
      if (!messages.value.some(m => m.id === incoming.id)) {
        // 保持服务端升序：直接追加，不重新排序（WS 消息可能没有 createdAt）
        if (!incoming.createdAt) incoming.createdAt = new Date().toISOString()
        messages.value.push(incoming)
      }
      // 滚动到底部
      nextTick(() => scrollToBottom())
      // 正在看这个会话：立刻标已读，否则角标会为"已经看过的消息"再亮起来
      request.put(`/messages/read/${selectedUserId.value}`)
        .then(() => wsStore.refreshMessagesUnread())
        .catch(() => {})
    } else {
      // 没打开这个会话：未读角标要亮
      wsStore.refreshMessagesUnread()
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
  stopViewport()
  if (offChatMessage) offChatMessage()
  if (offPresenceChange) offPresenceChange()
})
</script>

<style scoped>
.messages-page {
  display: flex;
  height: calc(100vh - var(--yt-header-height, 56px));
  /* dvh：iPhone 底部地址栏不盖住输入条（100vh 在 iOS 上是地址栏收起时的高度） */
  height: calc(100dvh - var(--yt-header-height, 56px));
  background: var(--yt-bg-surface);
}
/* iOS 键盘弹出时布局视口不缩小（interactive-widget 只被 Android 认），
   用全局 keyboardFollow 维护的 --vvh 把页面压到键盘上沿 */
:global(html.keyboard-open) .messages-page {
  height: calc(var(--vvh, 100dvh) - var(--yt-header-height, 56px));
}

/* 左侧对话列表 */
.conversation-list {
  width: 320px;
  background: var(--yt-bg-surface);
  border-right: 1px solid var(--yt-border);
  display: flex;
  flex-direction: column;
}
.conversation-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid var(--yt-border);
}
.conversation-header h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.unread-badge {
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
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
  border-bottom: 1px solid var(--yt-hover-bg);
  transition: background 0.2s;
}
.conversation-item:hover {
  background: var(--yt-bg-page);
}
.conversation-item.active {
  background: var(--yt-bg-surface-hover);
}
.conv-avatar-wrapper {
  position: relative;
  flex-shrink: 0;
}
.conv-avatar {
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
}
.online-dot {
  position: absolute;
  bottom: 0;
  right: 0;
  width: 10px;
  height: 10px;
  background: var(--yt-status-success-fg);
  border-radius: 50%;
  border: 2px solid var(--yt-bg-surface);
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
  color: var(--yt-text-primary);
}
.conv-time {
  font-size: 12px;
  color: var(--yt-text-secondary);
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
  color: var(--yt-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conv-unread {
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 8px;
  margin-left: 8px;
  flex-shrink: 0;
}
.conv-empty {
  text-align: center;
  padding: 60px 0;
  color: var(--yt-text-secondary);
  font-size: 14px;
}

/* 右侧聊天窗口 */
.chat-window {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: var(--yt-bg-surface);
}
.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 20px;
  border-bottom: 1px solid var(--yt-border);
}
.chat-header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
/* 返回列表按钮：只有窄屏（两段式）才出现 */
.chat-back {
  display: none;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: none;
  background: none;
  border-radius: 50%;
  color: var(--yt-text-primary);
  cursor: pointer;
  flex-shrink: 0;
}
.chat-back:hover {
  background: var(--yt-bg-surface-hover);
}
.chat-back:focus-visible {
  outline: 2px solid var(--yt-focus-ring);
  outline-offset: -2px;
}
.chat-avatar-wrapper {
  position: relative;
  flex-shrink: 0;
}
.chat-avatar {
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
}
.chat-title-wrapper {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.chat-title {
  font-size: 16px;
  font-weight: 500;
  color: var(--yt-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chat-status {
  font-size: 12px;
  color: var(--yt-text-secondary);
}
.del-conv-btn {
  color: var(--yt-status-danger-fg-bright) !important;
  flex-shrink: 0;
}
.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  background: var(--yt-bg-page);
}
.load-more-hint {
  text-align: center;
  padding: 8px 0;
}
.load-more-hint span {
  font-size: 13px;
  color: var(--yt-link-soft);
  cursor: pointer;
}
.date-divider {
  text-align: center;
  margin: 8px 0;
}
.date-divider span {
  font-size: 12px;
  color: var(--yt-text-muted);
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
  background: var(--yt-red);
  color: var(--yt-text-on-dark);
  font-size: 14px;
}
.message-row.mine .msg-avatar {
  background: var(--yt-text-primary);
  color: var(--yt-bg-surface);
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
  background: var(--yt-bg-surface);
  color: var(--yt-text-primary);
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(0,0,0,0.05);
}
.message-row.mine .msg-bubble {
  background: var(--yt-text-primary);
  color: var(--yt-bg-surface);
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
  color: var(--yt-text-muted);
  padding: 0 4px;
}
.msg-delete-btn {
  font-size: 11px !important;
  color: var(--yt-status-danger-fg-bright) !important;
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
  color: var(--yt-text-secondary);
  font-size: 14px;
}
.message-input-area {
  padding: 12px 20px;
  padding-bottom: calc(12px + env(safe-area-inset-bottom));
  border-top: 1px solid var(--yt-border);
  display: flex;
  gap: 12px;
  align-items: flex-end;
  background: var(--yt-bg-surface);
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
  color: var(--yt-text-secondary);
}
.placeholder-icon {
  font-size: 64px;
  margin-bottom: 16px;
}

/* ===== 窄屏：列表与聊天窗变成两段式 ===== */
@media (max-width: 768px) {
  .conversation-list {
    width: 100%;
    border-right: none;
  }
  .chat-window {
    width: 100%;
  }
  /* 没选人时只显示列表；选了人只显示聊天窗 */
  .messages-page:not(.chat-open) .chat-window {
    display: none;
  }
  .messages-page.chat-open .conversation-list {
    display: none;
  }
  .chat-back {
    display: flex;
  }
  .conversation-header {
    padding: 12px 16px;
  }
  .conversation-item {
    padding: 12px 16px;
  }
  .chat-header {
    padding: 10px 12px;
  }
  .message-list {
    padding: 12px;
    gap: 12px;
  }
  .msg-body {
    max-width: 78%;
  }
  .message-input-area {
    padding: 8px 12px;
    gap: 8px;
  }
  .message-input-area .el-button {
    height: 34px;
    padding: 0 14px;
  }
  .chat-placeholder {
    padding: 40px 0;
  }
}
</style>
