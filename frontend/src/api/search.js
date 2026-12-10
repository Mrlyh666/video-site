import request from './request'

// ===== 搜索（第十二章：搜索增强） =====

// 搜索视频（标题 + 描述），sortBy: relevance | latest | views
export function searchVideos(keyword, pageNum, pageSize, sortBy = 'relevance') {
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
