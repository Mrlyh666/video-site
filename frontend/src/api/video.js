import request from './request'

// ===== 视频管理 =====

// 撤下视频（软删除，仅上传者本人可操作）
export function deleteVideo(videoId) {
  return request.delete(`/videos/${videoId}`)
}

export function resubmitVideo(videoId) {
  return request.post(`/videos/${videoId}/resubmit`)
}

// 作者预览自己的待审核/已驳回视频：拿一个 5 分钟有效的播放凭证（<video> 带不了 JWT）
export function createPreviewTicket(videoId) {
  return request.post(`/videos/${videoId}/preview-ticket`)
}
