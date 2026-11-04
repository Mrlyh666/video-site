import request from './request'

// 获取视频历史弹幕（按时间偏移升序）
export function getDanmakuByVideo(videoId) {
  return request.get(`/danmaku/video/${videoId}`)
}

// 发送弹幕
export function sendDanmaku(data) {
  return request.post('/danmaku', data)
}
