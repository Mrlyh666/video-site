import request from './request'

// ===== 分片上传（第十一章） =====

// 初始化上传任务：创建任务 + 秒传检查，返回 uploadId
// ch29：data.visibility 可选（'PUBLIC'|'PRIVATE'），非法/缺省后端回落 PUBLIC
export function initUpload(data) {
  return request.post('/upload/init', data)
}

// 断点续传验证：返回已上传分片列表
export function verifyUpload(uploadId) {
  return request.get('/upload/verify', { params: { uploadId } })
}

// 上传单个分片（multipart，不设超时以支持大文件）
export function uploadChunk(uploadId, chunkIndex, chunk, onProgress) {
  const formData = new FormData()
  formData.append('uploadId', uploadId)
  formData.append('chunkIndex', String(chunkIndex))
  formData.append('chunk', chunk)
  return request.post('/upload/chunk', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 0,
    onUploadProgress: onProgress
  })
}

// 合并分片：触发后端合并、缩略图、落库
// ch29：data.visibility 可选（'PUBLIC'|'PRIVATE'），请求值优先于 init 暂存值，非法/缺省回落 PUBLIC
export function mergeUpload(data) {
  return request.post('/upload/merge', data)
}
