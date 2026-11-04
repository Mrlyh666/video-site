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

const { useDanmakuSettings, DEFAULT_DANMAKU_SETTINGS } = await import('../useDanmakuSettings')

describe('useDanmakuSettings 弹幕设置 composable', () => {
  beforeEach(() => {
    storage.clear()
    vi.clearAllMocks()
  })

  it('默认设置：开关开、透明度 1、速度 1、密度 5、颜色白', () => {
    const { settings } = useDanmakuSettings()
    expect(settings.value).toEqual(DEFAULT_DANMAKU_SETTINGS)
    expect(settings.value.enabled).toBe(true)
    expect(settings.value.opacity).toBe(1)
    expect(settings.value.speed).toBe(1)
    expect(settings.value.density).toBe(5)
    expect(settings.value.color).toBe('#ffffff')
  })

  it('localStorage 有存档时加载存档', () => {
    storage.set('danmaku-settings', JSON.stringify({
      enabled: false, opacity: 0.5, speed: 2, density: 3, color: '#ff0000'
    }))
    const { settings } = useDanmakuSettings()
    expect(settings.value.enabled).toBe(false)
    expect(settings.value.opacity).toBe(0.5)
    expect(settings.value.speed).toBe(2)
    expect(settings.value.density).toBe(3)
    expect(settings.value.color).toBe('#ff0000')
  })

  it('存档字段缺失时用默认值补齐', () => {
    storage.set('danmaku-settings', JSON.stringify({ enabled: false }))
    const { settings } = useDanmakuSettings()
    expect(settings.value.enabled).toBe(false)
    expect(settings.value.opacity).toBe(1)
    expect(settings.value.density).toBe(5)
  })

  it('存档 JSON 损坏时回退默认值，不抛异常', () => {
    storage.set('danmaku-settings', 'not-json{')
    const { settings } = useDanmakuSettings()
    expect(settings.value).toEqual(DEFAULT_DANMAKU_SETTINGS)
  })

  it('update 更新单个字段并持久化', () => {
    const { settings, update } = useDanmakuSettings()
    update('opacity', 0.3)
    expect(settings.value.opacity).toBe(0.3)
    expect(localStorageMock.setItem).toHaveBeenCalled()
    const saved = JSON.parse(storage.get('danmaku-settings'))
    expect(saved.opacity).toBe(0.3)
  })

  it('update 校验透明度范围 0~1', () => {
    const { settings, update } = useDanmakuSettings()
    update('opacity', 1.5)
    expect(settings.value.opacity).toBe(1)
    update('opacity', -0.2)
    expect(settings.value.opacity).toBe(0)
  })

  it('update 校验速度范围 0.1~3', () => {
    const { settings, update } = useDanmakuSettings()
    update('speed', 5)
    expect(settings.value.speed).toBe(3)
    update('speed', 0)
    expect(settings.value.speed).toBe(0.1)
  })

  it('update 校验密度范围 1~10', () => {
    const { settings, update } = useDanmakuSettings()
    update('density', 0)
    expect(settings.value.density).toBe(1)
    update('density', 20)
    expect(settings.value.density).toBe(10)
  })

  it('update 校验颜色格式，非法值回退白色', () => {
    const { settings, update } = useDanmakuSettings()
    update('color', 'red')
    expect(settings.value.color).toBe('#ffffff')
    update('color', '#00ff00')
    expect(settings.value.color).toBe('#00ff00')
  })

  it('toggle 切换开关', () => {
    const { settings, toggle } = useDanmakuSettings()
    expect(settings.value.enabled).toBe(true)
    toggle()
    expect(settings.value.enabled).toBe(false)
    toggle()
    expect(settings.value.enabled).toBe(true)
  })

  it('reset 恢复默认值并持久化', () => {
    const { settings, update, reset } = useDanmakuSettings()
    update('opacity', 0.2)
    update('color', '#123456')
    reset()
    expect(settings.value).toEqual(DEFAULT_DANMAKU_SETTINGS)
    const saved = JSON.parse(storage.get('danmaku-settings'))
    expect(saved).toEqual(DEFAULT_DANMAKU_SETTINGS)
  })
})
