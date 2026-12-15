import request from './request'

// ===== 视频管理 =====

// 撤下视频（软删除，仅上传者本人可操作）
export function deleteVideo(videoId) {
  return request.delete(`/videos/${videoId}`)
}

export function resubmitVideo(videoId) {
  return request.post(`/videos/${videoId}/resubmit`)
}

// ch29：切换可见性（仅作者本人）：visibility 传 'PUBLIC'（转公开）或 'PRIVATE'（设私密）
export function flipVisibility(videoId, visibility) {
  return request.post(`/videos/${videoId}/visibility`, { visibility })
}

// 作者预览自己的待审核/已驳回视频：拿一个 5 分钟有效的播放凭证（<video> 带不了 JWT）
export function createPreviewTicket(videoId) {
  return request.post(`/videos/${videoId}/preview-ticket`)
}

// 上传页 AI 建议：返回 { suggestedTags, suggestedDescription, available }；available=false 表示 AI 不可用
export function suggestVideoTags(title, description) {
  return request.post('/videos/ai-suggest', { title, description })
}
