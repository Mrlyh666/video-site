/**
 * 可视视口（visualViewport）跟随 composable（第31章：iOS 视口适配）。
 *
 * iOS Safari 键盘弹出时是悬浮层，布局视口不缩小，固定高度布局里的
 * 底部输入框会被键盘盖住。这里监听 visualViewport 的 resize 事件，
 * 把"当前可见高度"和"键盘是否弹出"暴露出去：页面在键盘弹出时把容器
 * 高度绑定到可见高度，输入条就始终落在键盘上方。
 *
 * 用法（在组件里自己管生命周期，保持 composable 可独立测试）：
 *   const { viewportHeight, keyboardVisible, start, stop } = useVisualViewport()
 *   onMounted(start); onUnmounted(stop)
 */
import { ref } from 'vue'

/**
 * 键盘判定阈值（px）：可见高度比 window.innerHeight 矮超过这个值才算键盘弹出。
 * iPhone 地址栏收展约 80px，不能被误判成键盘；键盘普遍 >250px。
 */
export const KEYBOARD_THRESHOLD = 120

export function useVisualViewport() {
  /** 当前可见视口高度（px）；环境不支持时保持 null，页面走 CSS 兜底 */
  const viewportHeight = ref(null)
  /** 键盘是否弹出 */
  const keyboardVisible = ref(false)

  let vv = null

  function measure() {
    if (!vv) return
    viewportHeight.value = vv.height
    keyboardVisible.value = window.innerHeight - vv.height > KEYBOARD_THRESHOLD
  }

  /**
   * 开始监听。返回是否成功（环境不支持 visualViewport 时返回 false）。
   */
  function start() {
    vv = window.visualViewport || null
    if (!vv) return false
    vv.addEventListener('resize', measure)
    measure()
    return true
  }

  /** 停止监听，可重复调用 */
  function stop() {
    if (!vv) return
    vv.removeEventListener('resize', measure)
    vv = null
  }

  return { viewportHeight, keyboardVisible, start, stop }
}
