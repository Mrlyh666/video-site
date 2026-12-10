import { ref } from 'vue'

const STORAGE_KEY = 'vs_search_history'
const MAX_ITEMS = 10

function loadHistory() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    const list = raw ? JSON.parse(raw) : []
    if (!Array.isArray(list)) return []
    return list
      .filter(item => typeof item === 'string' && item.trim())
      .slice(0, MAX_ITEMS)
  } catch (e) {
    // 隐私模式或数据损坏时当作没有历史
    return []
  }
}

/**
 * 搜索历史（本地存储，最多 10 条，重复关键词前置）。
 * 纯前端实现，不经过后端，退出登录也不清空。
 */
export function useSearchHistory() {
  const history = ref(loadHistory())

  function persist(list) {
    history.value = list
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(list))
    } catch (e) {
      // 存储不可用时只保留内存态
    }
  }

  function remember(keyword) {
    const kw = String(keyword || '').trim()
    if (!kw) return
    persist([kw, ...history.value.filter(item => item !== kw)].slice(0, MAX_ITEMS))
  }

  function remove(keyword) {
    persist(history.value.filter(item => item !== keyword))
  }

  function clear() {
    persist([])
  }

  return { history, remember, remove, clear }
}