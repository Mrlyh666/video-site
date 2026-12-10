import { defineStore } from 'pinia'
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from './user'
import { getUnreadNotifications } from '../api/notification'
import request from '../api/request'

/**
 * 全局 WebSocket 连接（第十三章：WebSocket实时私信+消息通知推送）。
 *
 * 与 VideoPlayer 的弹幕房间连接（带 videoId）不同，本连接不带 videoId，
 * 用于跨页面常驻的实时私信与消息通知推送。
 * 复用后端 WsHandler 的 chat / notification 两种消息类型。
 *
 * 私信到达时通过 onChatMessage 回调通知 Messages 页面实时刷新；
 * 通知到达时更新 unreadCount 并弹 toast。
 */
export const useWsStore = defineStore('ws', () => {
  const userStore = useUserStore()

  let ws = null
  let reconnectTimer = null
  let reconnectAttempts = 0
  const MAX_RECONNECT = 5

  // 未读通知数（导航栏徽标）
  const unreadCount = ref(0)

  // 私信未读总数（侧边栏"私信"角标）。
  // 以前侧边栏各自 fetch 一份，读完会话后没人再刷新，角标就一直挂着；
  // 现在放 store 里当唯一数据源，谁读了消息谁调 refreshMessagesUnread()。
  const messagesUnread = ref(0)

  // 私信监听器：Messages 页面注册回调以实时刷新对话
  const chatListeners = new Set()

  // 在线状态监听器：页面注册回调以实时更新在线状态
  const presenceListeners = new Set()

  function onChatMessage(callback) {
    chatListeners.add(callback)
    return () => chatListeners.delete(callback)
  }

  function onPresenceChange(callback) {
    presenceListeners.add(callback)
    return () => presenceListeners.delete(callback)
  }

  function notifyChat(message) {
    chatListeners.forEach(fn => fn(message))
  }

  function notifyPresence(userId, online) {
    presenceListeners.forEach(fn => fn(userId, online))
  }

  function notifyText(n) {
    if (!n) return '新通知'
    if (n.type === 'like') return '收到一条点赞'
    if (n.type === 'collect') return '收到一条收藏'
    if (n.type === 'comment') return '收到一条评论'
    if (n.type === 'follow') return '收到一个新的关注'
    return n.content || '新通知'
  }

  function connect() {
    if (!userStore.isLoggedIn || !userStore.userId) return
    // 已有连接则跳过
    if (ws && ws.readyState === WebSocket.OPEN) return

    const protocol = location.protocol === 'https:' ? 'wss' : 'ws'
    // 不带 videoId：纯私信+通知连接
    ws = new WebSocket(`${protocol}://${location.host}/ws?userId=${userStore.userId}`)

    ws.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data)
        if (msg.type === 'chat' && msg.data) {
          // 实时私信：通知监听者（Messages 页面）
          notifyChat(msg.data)
          // 同步刷新私信未读数（当前没打开该会话时，角标要能亮起来）
          refreshMessagesUnread()
        } else if (msg.type === 'notification' && msg.data) {
          // 消息通知：更新未读数 + 弹 toast
          unreadCount.value++
          ElMessage({ message: notifyText(msg.data), type: 'info', duration: 3000 })
        } else if (msg.type === 'presence' && msg.data) {
          // 在线状态变化：通知监听者
          notifyPresence(msg.data.userId, msg.data.online)
        }
      } catch (e) {
        // 忽略解析错误
      }
    }

    ws.onclose = () => {
      ws = null
      scheduleReconnect()
    }

    ws.onerror = () => {
      if (ws) ws.close()
      ws = null
    }
  }

  function scheduleReconnect() {
    if (!userStore.isLoggedIn) return
    if (reconnectAttempts >= MAX_RECONNECT) {
      reconnectAttempts = 0
      return
    }
    reconnectAttempts++
    // 指数退避：1s, 2s, 4s...
    const delay = Math.min(1000 * reconnectAttempts, 8000)
    reconnectTimer = setTimeout(() => {
      connect()
    }, delay)
  }

  function disconnect() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer)
      reconnectTimer = null
    }
    reconnectAttempts = 0
    chatListeners.clear()
    presenceListeners.clear()
    if (ws) {
      ws.onclose = null
      ws.close()
      ws = null
    }
  }

  // 刷新未读通知数（页面挂载时调用）
  async function refreshUnread() {
    if (!userStore.isLoggedIn) {
      unreadCount.value = 0
      return
    }
    try {
      const res = await getUnreadNotifications()
      unreadCount.value = res.data || 0
    } catch (e) {
      // ignore
    }
  }

  // 刷新私信未读总数（读消息、收到消息后调用）
  async function refreshMessagesUnread() {
    if (!userStore.isLoggedIn) {
      messagesUnread.value = 0
      return
    }
    try {
      const res = await request.get('/messages/unread')
      messagesUnread.value = res.data || 0
    } catch (e) {
      // ignore
    }
  }

  return {
    unreadCount,
    messagesUnread,
    refreshMessagesUnread,
    connect,
    disconnect,
    onChatMessage,
    onPresenceChange,
    refreshUnread
  }
})
