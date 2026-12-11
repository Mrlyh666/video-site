import request from './request'

// ===== 搜索（第十二章：搜索增强） =====

// 搜索视频（标题 + 描述），sortBy: relevance | latest | views
// 综合排序走 /videos/ai-search：后端 AI 可用时用"语义 + 关键词"融合，不可用时自动退回关键词检索，
// 因此前端不需要知道 AI 是否可用，永远只调一个接口。
export function searchVideos(keyword, pageNum, pageSize, sortBy = 'relevance') {
  if (sortBy === 'relevance') {
    return request.get('/videos/ai-search', {
      params: { keyword, pageNum, pageSize }
    })
  }
  return request.get('/videos/search', {
    params: { keyword, pageNum, pageSize, sortBy }
  })
}

// 搜索用户（按用户名）
export function searchUsers(keyword, pageNum, pageSize) {
  return request.get('/users/search', {
    params: { keyword, pageNum, pageSize }
  })
}
