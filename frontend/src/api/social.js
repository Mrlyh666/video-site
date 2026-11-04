import request from './request'

// ===== 点赞 =====
// 切换点赞状态
export function toggleLike(videoId) {
  return request.post(`/likes/${videoId}/toggle`)
}
// 查询当前用户点赞状态
export function getLikeStatus(videoId) {
  return request.get(`/likes/${videoId}`)
}

// ===== 收藏 =====
// 切换收藏（可选指定收藏夹 groupId）
export function toggleCollect(videoId, groupId) {
  return request.post(`/collects/${videoId}/toggle`, groupId ? { groupId } : {})
}
// 查询是否已收藏
export function getCollectStatus(videoId) {
  return request.get(`/collects/${videoId}`)
}
// 列出我的收藏夹
export function getMyCollectGroups() {
  return request.get('/collects/groups')
}
// 视频页：列出收藏夹并标记该视频收藏状态
export function getCollectGroupsForVideo(videoId) {
  return request.get(`/collects/groups/for-video/${videoId}`)
}
// 创建收藏夹
export function createCollectGroup(name) {
  return request.post('/collects/groups', { name })
}
// 删除收藏夹
export function deleteCollectGroup(groupId) {
  return request.delete(`/collects/groups/${groupId}`)
}
// 收藏夹内的视频
export function getGroupVideos(groupId) {
  return request.get(`/collects/group/${groupId}/videos`)
}
// 查看指定用户的收藏夹列表
export function getGroupsByUser(userId) {
  return request.get(`/collects/users/${userId}/groups`)
}

// ===== 关注 =====
// 切换关注状态
export function toggleFollow(userId) {
  return request.post(`/follows/${userId}/toggle`)
}
// 查询关注状态 + 粉丝/关注数
export function getFollowStatus(userId) {
  return request.get(`/follows/${userId}`)
}
// 粉丝列表
export function getFollowers(userId) {
  return request.get(`/follows/${userId}/followers`)
}
// 关注列表
export function getFollowing(userId) {
  return request.get(`/follows/${userId}/following`)
}
