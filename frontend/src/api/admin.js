import request from './request'

export function adminLogin(data) {
  return request.post('/admin/login', data)
}

export function getStats() {
  return request.get('/admin/stats')
}

export function listUsers(params) {
  return request.get('/admin/users', { params })
}

export function banUser(id) {
  return request.put(`/admin/users/${id}/ban`)
}

export function unbanUser(id) {
  return request.put(`/admin/users/${id}/unban`)
}

export function deleteUser(id) {
  return request.delete(`/admin/users/${id}`)
}

export function listVideos(params) {
  return request.get('/admin/videos', { params })
}

export function getVideoDetail(id) {
  return request.get(`/admin/videos/${id}`)
}

export function deleteVideo(id) {
  return request.delete(`/admin/videos/${id}`)
}

export function hideVideo(id, reason) {
  return request.put(`/admin/videos/${id}/hide`, { reason })
}

export function unhideVideo(id) {
  return request.put(`/admin/videos/${id}/unhide`)
}

export function approveVideo(id) {
  return request.put(`/admin/videos/${id}/approve`)
}

export function rejectVideo(id, reason) {
  return request.put(`/admin/videos/${id}/reject`, { reason })
}

export function approveVideos(videoIds) {
  return request.put('/admin/videos/approve-batch', { videoIds })
}

export function listComments(params) {
  return request.get('/admin/comments', { params })
}

export function deleteComment(id) {
  return request.delete(`/admin/comments/${id}`)
}

// 审核预览凭证：管理员在详情弹窗里直接播放待审/驳回的视频
export function createPreviewTicket(videoId) {
  return request.post(`/admin/videos/${videoId}/preview-ticket`)
}
