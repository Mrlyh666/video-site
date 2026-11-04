import request from './request'

// ===== 消息通知（第十三章：WebSocket实时私信+消息通知推送） =====

// 分页查询当前用户的通知列表
export function getNotifications(pageNum, pageSize) {
  return request.get('/notifications', {
    params: { pageNum, pageSize }
  })
}

// 未读通知数（用于导航栏徽标）
export function getUnreadNotifications() {
  return request.get('/notifications/unread')
}

// 标记单条通知已读
export function markNotificationRead(id) {
  return request.post(`/notifications/${id}/read`)
}

// 标记全部通知已读
export function markAllNotificationsRead() {
  return request.post('/notifications/read-all')
}
