import request from './request'

// ===== 标签（ch27） =====

// 首页标签栏：默认排序标签（sortBy 非空）+ 全站视频标签（name 非空）
export function listTags() {
  return request.get('/tags')
}

// 某个视频的标签名列表
export function listVideoTags(videoId) {
  return request.get(`/videos/tags/${videoId}`)
}

// 覆盖式保存某个视频的标签（仅作者本人）
export function saveVideoTags(videoId, tags) {
  return request.post(`/videos/tags/${videoId}`, { tags })
}
