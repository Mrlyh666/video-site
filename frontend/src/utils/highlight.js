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
