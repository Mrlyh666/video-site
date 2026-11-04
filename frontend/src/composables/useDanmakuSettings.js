/**
 * 弹幕设置 composable（第17章：弹幕增强）。
 * 管理弹幕开关、透明度、速度、密度、颜色，并持久化到 localStorage。
 * 每个调用方持有独立响应式状态，互不干扰。
 */
import { ref } from 'vue'
import { normalizeColor } from '../components/danmakuUtils'

/** 默认弹幕设置 */
export const DEFAULT_DANMAKU_SETTINGS = {
  enabled: true,      // 弹幕开关
  opacity: 1,         // 透明度 0~1
  speed: 1,           // 速度倍率 0.1~3
  density: 5,         // 密度（行数）1~10
  color: '#ffffff'    // 发送弹幕颜色
}

const STORAGE_KEY = 'danmaku-settings'

/** 从 localStorage 加载设置，损坏时回退默认值 */
function loadSettings() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return { ...DEFAULT_DANMAKU_SETTINGS }
    const parsed = JSON.parse(raw)
    return { ...DEFAULT_DANMAKU_SETTINGS, ...parsed }
  } catch {
    return { ...DEFAULT_DANMAKU_SETTINGS }
  }
}

/** 持久化设置到 localStorage */
function persist(settings) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
}

/**
 * 弹幕设置 composable。
 * @returns {{ settings: import('vue').Ref, update: Function, toggle: Function, reset: Function }}
 */
export function useDanmakuSettings() {
  const settings = ref(loadSettings())

  /**
   * 更新单个设置字段，带范围校验。
   * @param {string} key   字段名
   * @param {*} value      新值
   */
  function update(key, value) {
    let v = value
    if (key === 'opacity') {
      v = Math.max(0, Math.min(1, Number(value) || 0))
    } else if (key === 'speed') {
      const n = Number(value)
      v = Math.max(0.1, Math.min(3, isNaN(n) ? 1 : n))
    } else if (key === 'density') {
      const n = Number(value)
      v = Math.max(1, Math.min(10, Math.round(isNaN(n) ? 1 : n)))
    } else if (key === 'color') {
      v = normalizeColor(value)
    }
    settings.value[key] = v
    persist(settings.value)
  }

  /** 切换弹幕开关 */
  function toggle() {
    settings.value.enabled = !settings.value.enabled
    persist(settings.value)
  }

  /** 恢复默认设置 */
  function reset() {
    settings.value = { ...DEFAULT_DANMAKU_SETTINGS }
    persist(settings.value)
  }

  return { settings, update, toggle, reset }
}
