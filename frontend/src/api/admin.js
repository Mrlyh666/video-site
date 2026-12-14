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

// ===== 第二十六章：AI 审核辅助 =====

/**
 * 重新分析某条视频的 AI 审核提示（同步等模型，成功后返回最新 hint）。
 *
 * 这条请求在服务端可能串行跑 embed + chat，实测单次最长接近 30s，会顶到全局 30s 超时
 * 而变成通用「网络错误」。所以这里单独把超时放到 60s（不动全局），失败时由页面按
 * 「AI 提示不可用」的降级文案展示；silent 让拦截器别弹英文 timeout 文案，避免双 toast。
 */
export function rerunAiAudit(videoId) {
  return request.post(`/admin/videos/${videoId}/ai-audit`, null, { timeout: 60000, silent: true })
}

/** 审核规则列表（含已停用，按 id 升序） */
export function listAuditRules() {
  return request.get('/admin/audit-rules')
}

/** 新增规则（默认启用；启用数超过 30 条后端报业务错误） */
export function createAuditRule(data) {
  return request.post('/admin/audit-rules', data)
}

/** 编辑规则标题 / 正文 / 分类（不动启用状态） */
export function updateAuditRule(id, data) {
  return request.put(`/admin/audit-rules/${id}`, data)
}

/** 启用 / 停用规则：enabled 走 query 参数，与后端 @RequestParam 对齐 */
export function setAuditRuleEnabled(id, enabled) {
  return request.put(`/admin/audit-rules/${id}/enabled`, null, { params: { enabled } })
}

/** 删除规则 */
export function deleteAuditRule(id) {
  return request.delete(`/admin/audit-rules/${id}`)
}

// ===== 第二十八章：AI 设置 =====

/** AI 设置视图（三路能力 + 全局参数；api-key 只回掩码，永不回全文） */
export function getAiSettings() {
  return request.get('/admin/ai-settings')
}

/**
 * 分组保存（group ∈ chat / embed / rerank / global），成功后返回最新视图。
 * apiKey 语义与后端对齐：空 = 保持不变，"-" = 清除（不回落环境变量）。
 */
export function updateAiSettingGroup(group, data) {
  return request.put(`/admin/ai-settings/${group}`, data)
}

/** 测试连接：拿表单当前值发一次最小真实请求，返回 { ok, latencyMs, message } */
export function testAiSetting(data) {
  return request.post('/admin/ai-settings/test', data)
}
