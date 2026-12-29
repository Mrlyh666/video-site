/**
 * 全局键盘跟随（第32章补：iOS 键盘遮挡输入区）。
 *
 * index.html 里的 interactive-widget=resizes-content 只有 Android Chrome 认；
 * iOS 全系浏览器（含 iOS 上的 Chrome，都是 WKWebView）键盘是悬浮层，
 * 布局视口不缩小，页面底部的输入框（聊天、评论）会被键盘盖住。
 *
 * 这里在 <html> 上维护三个信号，任何页面都能直接用：
 *   --vvh               当前可见视口高度（px）
 *   --keyboard-inset    键盘顶边以下被盖住的高度（px），键盘收起时为 0
 *   html.keyboard-open  键盘弹出（inset > 120px）时挂上的类
 *
 * 另外对触屏设备做 focusin 兜底：输入框聚焦后 ~320ms（等键盘动画结束）
 * 把输入框 scrollIntoView 到可视区中部，专治"页面中间的输入框聚焦后被
 * 键盘顶住一半"。桌面端（hover+精细指针）不做，保持原生行为。
 */

export const KEYBOARD_THRESHOLD = 120

let vv = null
let active = false
let onVvEvent = null
let onFocusIn = null

function update() {
  const root = document.documentElement
  /* 键盘顶边在布局视口坐标里的位置 = offsetTop + height，它以下全是键盘 */
  const inset = Math.max(0, window.innerHeight - vv.offsetTop - vv.height)
  root.style.setProperty('--vvh', `${vv.height}px`)
  root.style.setProperty('--keyboard-inset', `${inset}px`)
  root.classList.toggle('keyboard-open', inset > KEYBOARD_THRESHOLD)
}

function isTouch() {
  return !!(window.matchMedia && window.matchMedia('(hover: none) and (pointer: coarse)').matches)
}

function handleFocusIn(e) {
  if (!isTouch()) return
  const el = e.target
  if (!el || typeof el.matches !== 'function') return
  if (!el.matches('input, textarea, select, [contenteditable="true"]')) return
  window.setTimeout(() => {
    /* 键盘可能已经收起（比如点了别处），聚焦元素还在才滚 */
    if (typeof el.scrollIntoView === 'function') el.scrollIntoView({ block: 'center' })
  }, 320)
}

/** 开始监听。返回是否成功（环境不支持 visualViewport 时返回 false）。 */
export function startKeyboardFollow() {
  if (active) return true
  vv = window.visualViewport || null
  if (!vv) return false
  onVvEvent = update
  vv.addEventListener('resize', onVvEvent)
  vv.addEventListener('scroll', onVvEvent) /* iOS 键盘弹出时可视视口还会整体滚动 */
  onFocusIn = handleFocusIn
  document.addEventListener('focusin', onFocusIn)
  active = true
  update()
  return true
}

/** 停止监听，可重复调用。 */
export function stopKeyboardFollow() {
  if (!active) return
  vv.removeEventListener('resize', onVvEvent)
  vv.removeEventListener('scroll', onVvEvent)
  document.removeEventListener('focusin', onFocusIn)
  active = false
  vv = null
}
