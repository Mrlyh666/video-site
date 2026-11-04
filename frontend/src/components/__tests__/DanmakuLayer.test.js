import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import DanmakuLayer from '../DanmakuLayer.vue'

// ResizeObserver mock（jsdom 无此 API）
class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver = ResizeObserverMock

describe('DanmakuLayer 弹幕渲染层', () => {
  const mockVideo = { addEventListener: vi.fn(), removeEventListener: vi.fn(), currentTime: 0 }

  beforeEach(() => {
    vi.clearAllMocks()
    vi.useRealTimers()
    mockVideo.currentTime = 0
  })

  it('渲染传入的弹幕条目', async () => {
    const danmakus = [
      { id: 1, content: 'hello', timeOffset: 0, type: 'scroll', color: '#fff' },
      { id: 2, content: 'world', timeOffset: 1000, type: 'top', color: '#ff0000' }
    ]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    // 第一条 timeOffset=0 <= currentTime*1000=0，应立即渲染
    expect(wrapper.findAll('.danmaku-item').length).toBe(1)
  })

  it('settings.enabled=false 时隐藏弹幕层', () => {
    const danmakus = [{ id: 1, content: 'x', timeOffset: 0, type: 'scroll', color: '#fff' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: false, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    expect(wrapper.find('.danmaku-layer').isVisible()).toBe(false)
  })

  it('settings.opacity 应用到层样式', () => {
    const danmakus = []
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 0.5, speed: 1, density: 5, color: '#ffffff' } }
    })
    expect(wrapper.find('.danmaku-layer').attributes('style')).toContain('opacity: 0.5')
  })

  it('弹幕颜色使用弹幕自身的 color 字段', async () => {
    const danmakus = [{ id: 1, content: 'red', timeOffset: 0, type: 'scroll', color: '#ff0000' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    const item = wrapper.find('.danmaku-item')
    expect(item.attributes('style')).toContain('color: rgb(255, 0, 0)')
  })

  it('弹幕无 color 字段时回退白色', async () => {
    const danmakus = [{ id: 1, content: 'nocolor', timeOffset: 0, type: 'scroll' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    const item = wrapper.find('.danmaku-item')
    expect(item.attributes('style')).toContain('color: rgb(255, 255, 255)')
  })

  it('speed 影响动画时长', async () => {
    const danmakus = [{ id: 1, content: 'fast', timeOffset: 0, type: 'scroll', color: '#fff' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 2, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    const item = wrapper.find('.danmaku-item')
    // speed=2 时基础 7.2s / 2 = 3.6s
    expect(item.attributes('style')).toContain('animation-duration: 3.6s')
  })

  it('density 限制滚动弹幕行数', async () => {
    // density=2 时 _row 只能是 0 或 1
    const danmakus = [
      { id: 1, content: 'a', timeOffset: 0, type: 'scroll', color: '#fff' },
      { id: 2, content: 'b', timeOffset: 0, type: 'scroll', color: '#fff' }
    ]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 2, color: '#ffffff' } }
    })
    await nextTick()
    const items = wrapper.findAll('.danmaku-item.scroll')
    expect(items.length).toBe(2)
    // 每行的 top 百分比应在 density=2 的范围内
    for (const item of items) {
      const top = item.attributes('style')
      const match = top.match(/top:\s*([\d.]+)%/)
      if (match) {
        const pct = parseFloat(match[1])
        // row 0 → 6%, row 1 → 46%（(1/2)*80+6）
        expect(pct).toBeGreaterThanOrEqual(6)
        expect(pct).toBeLessThanOrEqual(46)
      }
    }
  })

  it('top 类型弹幕居中显示', async () => {
    const danmakus = [{ id: 1, content: 'center', timeOffset: 0, type: 'top', color: '#fff' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    const item = wrapper.find('.danmaku-item.top')
    expect(item.exists()).toBe(true)
    expect(item.attributes('style')).toContain('top: 6%')
  })

  it('卸载时移除 timeupdate 监听', () => {
    const danmakus = []
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    wrapper.unmount()
    expect(mockVideo.removeEventListener).toHaveBeenCalledWith('timeupdate', expect.any(Function))
  })

  it('timeOffset 大于当前时间时不渲染', () => {
    mockVideo.currentTime = 5 // 5000ms
    const danmakus = [{ id: 1, content: 'future', timeOffset: 10000, type: 'scroll', color: '#fff' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    expect(wrapper.findAll('.danmaku-item').length).toBe(0)
  })

  it('flushPending 历史弹幕延迟渲染', async () => {
    vi.useFakeTimers()
    mockVideo.currentTime = 60 // 60s
    const danmakus = [{ id: 1, content: 'hello', timeOffset: 0, type: 'scroll', color: '#fff' }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    // 历史弹幕有延迟，不应立即出现
    expect(wrapper.findAll('.danmaku-item').length).toBe(0)
    // 推进 3 秒（最大延迟），弹幕应出现
    vi.advanceTimersByTime(3000)
    await nextTick()
    expect(wrapper.findAll('.danmaku-item').length).toBe(1)
    vi.useRealTimers()
  })

  it('_justSent 弹幕有发光效果', async () => {
    const danmakus = [{ id: 1, content: 'new', timeOffset: 0, type: 'scroll', color: '#fff', _justSent: true }]
    const wrapper = mount(DanmakuLayer, {
      props: { videoEl: mockVideo, danmakus, settings: { enabled: true, opacity: 1, speed: 1, density: 5, color: '#ffffff' } }
    })
    await nextTick()
    const item = wrapper.find('.danmaku-item')
    expect(item.attributes('style')).toContain('text-shadow')
  })
})
