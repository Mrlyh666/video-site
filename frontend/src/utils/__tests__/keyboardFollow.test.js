import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

// 模拟 visualViewport：jsdom 没有实现，用 EventTarget 挂一个可改高度的假对象
class FakeVisualViewport extends EventTarget {
  constructor(height, offsetTop = 0) {
    super()
    this.height = height
    this.offsetTop = offsetTop
  }
}

const { startKeyboardFollow, stopKeyboardFollow, KEYBOARD_THRESHOLD } = await import('../keyboardFollow')

describe('keyboardFollow 全局键盘跟随', () => {
  let originalVV
  let originalInnerHeight

  beforeEach(() => {
    originalVV = window.visualViewport
    originalInnerHeight = window.innerHeight
  })

  afterEach(() => {
    stopKeyboardFollow()
    window.visualViewport = originalVV
    window.innerHeight = originalInnerHeight
    document.documentElement.removeAttribute('style')
    document.documentElement.classList.remove('keyboard-open')
  })

  it('环境不支持 visualViewport 时 start 返回 false，不写任何 CSS 变量', () => {
    window.visualViewport = undefined
    expect(startKeyboardFollow()).toBe(false)
    expect(document.documentElement.style.getPropertyValue('--vvh')).toBe('')
  })

  it('start 立即测量：写入 --vvh 与 --keyboard-inset，未弹键盘时无 keyboard-open 类', () => {
    window.visualViewport = new FakeVisualViewport(800)
    window.innerHeight = 850 // 差 50，低于阈值
    expect(startKeyboardFollow()).toBe(true)
    expect(document.documentElement.style.getPropertyValue('--vvh')).toBe('800px')
    expect(document.documentElement.style.getPropertyValue('--keyboard-inset')).toBe('50px')
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(false)
  })

  it('键盘弹出（inset 超过阈值）时挂 keyboard-open 类，收起时摘掉', () => {
    const vv = new FakeVisualViewport(800)
    window.visualViewport = vv
    window.innerHeight = 850
    startKeyboardFollow()
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(false)

    vv.height = 500 // 键盘弹出，inset = 350
    vv.dispatchEvent(new Event('resize'))
    expect(document.documentElement.style.getPropertyValue('--keyboard-inset')).toBe('350px')
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(true)

    vv.height = 800 // 收起
    vv.dispatchEvent(new Event('resize'))
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(false)
  })

  it('差值正好等于阈值时不算键盘弹出（防地址栏误判）', () => {
    window.visualViewport = new FakeVisualViewport(850 - KEYBOARD_THRESHOLD)
    window.innerHeight = 850
    startKeyboardFollow()
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(false)
  })

  it('可视视口滚动（offsetTop）时 inset 按布局坐标计算', () => {
    const vv = new FakeVisualViewport(400, 100)
    window.visualViewport = vv
    window.innerHeight = 850
    startKeyboardFollow()
    // 键盘顶边在布局坐标 100 + 400 = 500，inset = 850 - 500 = 350
    expect(document.documentElement.style.getPropertyValue('--keyboard-inset')).toBe('350px')
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(true)
  })

  it('scroll 事件也触发重测量', () => {
    const vv = new FakeVisualViewport(800, 0)
    window.visualViewport = vv
    window.innerHeight = 850
    startKeyboardFollow()
    vv.offsetTop = 300
    vv.dispatchEvent(new Event('scroll'))
    expect(document.documentElement.style.getPropertyValue('--keyboard-inset')).toBe('0px') // 负值夹到 0
    expect(document.documentElement.classList.contains('keyboard-open')).toBe(false)
  })

  it('stop 之后不再响应事件，重复 stop 安全', () => {
    const vv = new FakeVisualViewport(800)
    window.visualViewport = vv
    window.innerHeight = 850
    startKeyboardFollow()
    stopKeyboardFollow()
    vv.height = 500
    vv.dispatchEvent(new Event('resize'))
    expect(document.documentElement.style.getPropertyValue('--keyboard-inset')).toBe('50px') // 保持 stop 前的值
    expect(() => { stopKeyboardFollow(); stopKeyboardFollow() }).not.toThrow()
  })

  it('重复 start 是幂等的', () => {
    window.visualViewport = new FakeVisualViewport(800)
    expect(startKeyboardFollow()).toBe(true)
    expect(startKeyboardFollow()).toBe(true)
  })

  it('focusin 兜底：非触屏环境不滚动、不抛异常', () => {
    window.visualViewport = new FakeVisualViewport(800)
    startKeyboardFollow()
    const input = document.createElement('input')
    document.body.appendChild(input)
    expect(() => { input.dispatchEvent(new Event('focusin', { bubbles: true })) }).not.toThrow()
    input.remove()
  })
})
