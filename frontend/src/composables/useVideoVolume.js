/**
 * 视频音量 composable（第17章：播放器增强）。
 * 管理音量与静音状态，持久化到 localStorage。
 */
import { ref } from 'vue'

/** 默认视频音量设置 */
export const DEFAULT_VIDEO_VOLUME = {
  volume: 1,    // 音量 0~1
  muted: false  // 是否静音
}

const STORAGE_KEY = 'video-volume'

/** 从 localStorage 加载设置，损坏时回退默认值 */
function loadSettings() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return { ...DEFAULT_VIDEO_VOLUME }
    const parsed = JSON.parse(raw)
    return { ...DEFAULT_VIDEO_VOLUME, ...parsed }
  } catch {
    return { ...DEFAULT_VIDEO_VOLUME }
  }
}

/** 持久化设置到 localStorage */
function persist(settings) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
}

/**
 * 视频音量 composable。
 * @returns {{ settings: import('vue').Ref, setVolume: Function, toggleMute: Function, reset: Function }}
 */
export function useVideoVolume() {
  const settings = ref(loadSettings())

  /**
   * 设置音量，0 自动静音。
   * @param {number} v 音量值 0~1
   */
  function setVolume(v) {
    const volume = Math.max(0, Math.min(1, Number(v) || 0))
    settings.value.volume = volume
    settings.value.muted = volume === 0
    persist(settings.value)
  }

  /** 切换静音状态 */
  function toggleMute() {
    settings.value.muted = !settings.value.muted
    persist(settings.value)
  }

  /** 恢复默认设置（音量1，不静音） */
  function reset() {
    settings.value = { ...DEFAULT_VIDEO_VOLUME }
    persist(settings.value)
  }

  return { settings, setVolume, toggleMute, reset }
}
