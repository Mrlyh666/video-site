import { describe, it, expect, beforeEach, vi } from 'vitest'

// localStorage mock
const storage = new Map()
const localStorageMock = {
  getItem: vi.fn(key => storage.get(key) ?? null),
  setItem: vi.fn((key, val) => storage.set(key, val)),
  removeItem: vi.fn(key => storage.delete(key)),
  clear: vi.fn(() => storage.clear())
}
globalThis.localStorage = localStorageMock

const { useVideoVolume, DEFAULT_VIDEO_VOLUME } = await import('../useVideoVolume')

describe('useVideoVolume 视频音量 composable', () => {
  beforeEach(() => {
    storage.clear()
    vi.clearAllMocks()
  })

  it('默认设置：音量1、不静音', () => {
    const { settings } = useVideoVolume()
    expect(settings.value).toEqual(DEFAULT_VIDEO_VOLUME)
    expect(settings.value.volume).toBe(1)
    expect(settings.value.muted).toBe(false)
  })

  it('localStorage 有存档时加载存档', () => {
    storage.set('video-volume', JSON.stringify({ volume: 0.5, muted: true }))
    const { settings } = useVideoVolume()
    expect(settings.value.volume).toBe(0.5)
    expect(settings.value.muted).toBe(true)
  })

  it('存档字段缺失时用默认值补齐', () => {
    storage.set('video-volume', JSON.stringify({ volume: 0.3 }))
    const { settings } = useVideoVolume()
    expect(settings.value.volume).toBe(0.3)
    expect(settings.value.muted).toBe(false)
  })

  it('存档 JSON 损坏时回退默认值，不抛异常', () => {
    storage.set('video-volume', 'not-json{')
    const { settings } = useVideoVolume()
    expect(settings.value).toEqual(DEFAULT_VIDEO_VOLUME)
  })

  it('setVolume 更新音量并持久化', () => {
    const { settings, setVolume } = useVideoVolume()
    setVolume(0.5)
    expect(settings.value.volume).toBe(0.5)
    expect(localStorageMock.setItem).toHaveBeenCalled()
    const saved = JSON.parse(storage.get('video-volume'))
    expect(saved.volume).toBe(0.5)
  })

  it('setVolume 校验范围 0~1', () => {
    const { settings, setVolume } = useVideoVolume()
    setVolume(1.5)
    expect(settings.value.volume).toBe(1)
    setVolume(-0.2)
    expect(settings.value.volume).toBe(0)
  })

  it('setVolume(0) 自动设 muted=true', () => {
    const { settings, setVolume } = useVideoVolume()
    setVolume(0)
    expect(settings.value.volume).toBe(0)
    expect(settings.value.muted).toBe(true)
  })

  it('setVolume 大于0时取消静音', () => {
    const { settings, setVolume, toggleMute } = useVideoVolume()
    toggleMute()
    expect(settings.value.muted).toBe(true)
    setVolume(0.5)
    expect(settings.value.muted).toBe(false)
  })

  it('toggleMute 切换静音并持久化', () => {
    const { settings, toggleMute } = useVideoVolume()
    expect(settings.value.muted).toBe(false)
    toggleMute()
    expect(settings.value.muted).toBe(true)
    const saved = JSON.parse(storage.get('video-volume'))
    expect(saved.muted).toBe(true)
    toggleMute()
    expect(settings.value.muted).toBe(false)
  })

  it('reset 恢复默认值并持久化', () => {
    const { settings, setVolume, toggleMute, reset } = useVideoVolume()
    setVolume(0.2)
    toggleMute()
    reset()
    expect(settings.value).toEqual(DEFAULT_VIDEO_VOLUME)
    const saved = JSON.parse(storage.get('video-volume'))
    expect(saved).toEqual(DEFAULT_VIDEO_VOLUME)
  })
})
