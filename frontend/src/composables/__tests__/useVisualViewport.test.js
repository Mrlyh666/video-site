import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

// 模拟 visualViewport：jsdom 没有实现，用 EventTarget 挂一个可改高度的假对象
class FakeVisualViewport extends EventTarget {
  constructor(height) {
    super()
    this.height = height
  }
}

const { useVisualViewport } = await import('../useVisualViewport')

describe('useVisualViewport 可视视口跟随 composable', () => {
  let originalVV
  let originalInnerHeight

  beforeEach(() => {
    originalVV = window.visualViewport
    originalInnerHeight = window.innerHeight
  })

  afterEach(() => {
    window.visualViewport = originalVV
    window.innerHeight = originalInnerHeight
  })

  it('环境不支持 visualViewport 时 start 返回 false，高度保持 null', () => {
    window.visualViewport = undefined
    const { viewportHeight, keyboardVisible, start } = useVisualViewport()
    expect(start()).toBe(false)
    expect(viewportHeight.value).toBe(null)
    expect(keyboardVisible.value).toBe(false)
  })

  it('start 立即测量一次可见高度，未弹键盘时 keyboardVisible 为 false', () => {
    window.visualViewport = new FakeVisualViewport(800)
    window.innerHeight = 850
    const { viewportHeight, keyboardVisible, start } = useVisualViewport()
    expect(start()).toBe(true)
    expect(viewportHeight.value).toBe(800)
    expect(keyboardVisible.value).toBe(false)
  })

  it('可见高度比窗口矮超过阈值（键盘弹出）时 keyboardVisible 为 true', () => {
    // iPhone 竖屏键盘约 300px，地址栏收展约 80px，阈值取中间值
    window.visualViewport = new FakeVisualViewport(500)
    window.innerHeight = 850
    const { keyboardVisible, start } = useVisualViewport()
    start()
    expect(keyboardVisible.value).toBe(true)
  })

  it('高度差正好等于阈值时不算键盘弹出（防地址栏误判）', () => {
    window.visualViewport = new FakeVisualViewport(730)
    window.innerHeight = 850 // 差值 120，等于阈值，不算
    const { keyboardVisible, start } = useVisualViewport()
    start()
    expect(keyboardVisible.value).toBe(false)
  })

  it('visualViewport resize 时重新测量', () => {
    const vv = new FakeVisualViewport(800)
    window.visualViewport = vv
    window.innerHeight = 850
    const { viewportHeight, keyboardVisible, start } = useVisualViewport()
    start()
    expect(keyboardVisible.value).toBe(false)

    // 键盘弹出：可见高度变小
    vv.height = 520
    vv.dispatchEvent(new Event('resize'))
    expect(viewportHeight.value).toBe(520)
    expect(keyboardVisible.value).toBe(true)

    // 键盘收起：恢复
    vv.height = 800
    vv.dispatchEvent(new Event('resize'))
    expect(viewportHeight.value).toBe(800)
    expect(keyboardVisible.value).toBe(false)
  })

  it('stop 之后不再响应 resize', () => {
    const vv = new FakeVisualViewport(800)
    window.visualViewport = vv
    window.innerHeight = 850
    const { viewportHeight, start, stop } = useVisualViewport()
    start()
    stop()
    vv.height = 520
    vv.dispatchEvent(new Event('resize'))
    expect(viewportHeight.value).toBe(800)
  })

  it('重复 stop 是安全的', () => {
    window.visualViewport = new FakeVisualViewport(800)
    const { start, stop } = useVisualViewport()
    start()
    expect(() => { stop(); stop() }).not.toThrow()
  })

  it('未 start 时 measure 不抛异常（无 visualViewport 环境）', () => {
    window.visualViewport = undefined
    const { viewportHeight } = useVisualViewport()
    expect(viewportHeight.value).toBe(null)
  })
})
