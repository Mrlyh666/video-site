import request from './request'

// ===== 视频管理 =====

// 撤下视频（软删除，仅上传者本人可操作）
export function deleteVideo(videoId) {
  return request.delete(`/videos/${videoId}`)
}
