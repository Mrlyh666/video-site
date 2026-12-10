/**
 * 搜索关键词高亮（第十二章：搜索增强）。
 * 先转义 HTML 防 XSS，再用正则包裹匹配关键词为 <mark>。
 * @param text     原始文本
 * @param keyword  搜索关键词
 * @returns 含 <mark> 的安全 HTML 字符串
 */
export function highlight(text, keyword) {
  if (!text) return ''
  // 先转义 HTML，防止标题中含 <script> 等注入
  const escapedText = String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
  if (!keyword) return escapedText
  // 转义正则特殊字符，避免关键词含 . * + ? 等破坏正则
  const escapedKw = keyword.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const regex = new RegExp(`(${escapedKw})`, 'gi')
  return escapedText.replace(regex, '<mark class="search-highlight">$1</mark>')
}

/**
 * 截取关键词附近的文本片段（搜索结果里展示"为什么这条匹配"）。
 * 返回纯文本（未转义），调用方再交给 highlight() 包 <mark>。
 * 关键词不在文本中时返回空串。
 * @param text     原始文本（如视频简介）
 * @param keyword  搜索关键词
 * @param radius   关键词两侧各保留多少字符
 * @returns 带省略号的片段，或空串
 */
export function snippet(text, keyword, radius = 30) {
  if (!text || !keyword) return ''
  const source = String(text)
  const index = source.toLowerCase().indexOf(String(keyword).toLowerCase())
  if (index < 0) return ''
  const start = Math.max(0, index - radius)
  const end = Math.min(source.length, index + keyword.length + radius)
  const prefix = start > 0 ? '…' : ''
  const suffix = end < source.length ? '…' : ''
  return prefix + source.slice(start, end) + suffix
}
