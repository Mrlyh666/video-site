import request from './request'

// ===== 视频合集（第十六章） =====

// 创建合集
export function createCollection(data) {
  return request.post('/collections', data)
}

// 编辑合集（ch16 补：名称/简介；只传要改的字段）
export function updateCollection(id, data) {
  return request.put(`/collections/${id}`, data)
}

// 删除合集
export function deleteCollection(id) {
  return request.delete(`/collections/${id}`)
}

// 列出我的合集（Upload.vue 下拉用）
export function getMyCollections() {
  return request.get('/collections/mine')
}

// 列出某UP主的合集（UserProfile 合集Tab用）
export function getCollectionsByUser(userId) {
  return request.get(`/collections/users/${userId}`)
}

// 合集详情
export function getCollectionDetail(id) {
  return request.get(`/collections/${id}`)
}

// 合集内视频
export function getCollectionVideos(id) {
  return request.get(`/collections/${id}/videos`)
}

// 查询某视频所属合集
export function getVideoCollection(videoId) {
  return request.get(`/collections/video/${videoId}`)
}

// 把视频加入合集
export function addVideoToCollection(videoId, collectionId) {
  return request.post(`/collections/videos/${videoId}`, { collectionId })
}

// 移动视频到其他合集
export function moveVideoToCollection(videoId, collectionId) {
  return request.post(`/collections/videos/${videoId}/move`, { collectionId })
}
