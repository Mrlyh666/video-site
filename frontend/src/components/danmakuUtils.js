/**
 * 弹幕渲染纯函数（第17章：弹幕增强）。
 * 从 DanmakuLayer 组件中抽离，便于单元测试。
 * 所有函数均为纯函数，不依赖 DOM 或组件实例。
 */

/**
 * 计算滚动弹幕的行进距离（px）。
 * 弹幕从容器右边缘（left:100%）出发，完全滑出左边缘需要
 * 行进 容器宽度 + 弹幕自身宽度。
 *
 * @param containerWidth 视频容器宽度（px）
 * @param danmakuWidth   弹幕元素宽度（px）
 * @returns 行进距离（px），非负
 */
export function computeScrollTravel(containerWidth, danmakuWidth) {
  const cw = Math.max(0, containerWidth || 0)
  const dw = Math.max(0, danmakuWidth || 0)
  return cw + dw
}

/**
 * 计算滚动弹幕的动画时长（秒）。
 * 基础时长 = 7 + min(内容长度/20, 3)（7~10s，文本越长越慢）。
 * 速度倍率 speed > 1 加快（时长缩短），< 1 减慢。
 *
 * @param content 弹幕文本
 * @param speed   速度倍率（>=0.1）
 * @returns 动画时长（秒）
 */
export function computeAnimationDuration(content, speed) {
  const base = 7 + Math.min((content || '').length / 20, 3)
  const safeSpeed = Math.max(0.1, speed || 1)
  return base / safeSpeed
}

/**
 * 计算弹幕在屏幕上的总展示时长（秒），用于决定何时移除 DOM 节点。
 * 滚动弹幕 = 动画时长 + 1s 缓冲；顶部/底部 = 4s / speed。
 *
 * @param content 弹幕文本
 * @param speed   速度倍率
 * @param type    弹幕类型：scroll / top / bottom
 * @returns 展示时长（秒）
 */
export function computeDisplayDuration(content, speed, type) {
  if (type === 'scroll') {
    return computeAnimationDuration(content, speed) + 1
  }
  return 4 / Math.max(0.1, speed || 1)
}

/**
 * 从密度范围内选择弹幕最少的一行。
 *
 * @param occupancy 每行当前弹幕数数组
 * @param density   弹幕密度（行数，>=1）
 * @returns 行索引（0-based）
 */
export function pickRow(occupancy, density) {
  const rows = Math.max(1, Math.round(density || 1))
  const limit = Math.min(rows, occupancy.length)
  let min = Infinity
  let best = 0
  for (let i = 0; i < limit; i++) {
    if (occupancy[i] < min) {
      min = occupancy[i]
      best = i
    }
  }
  return best
}

/**
 * 校验弹幕颜色，非法值返回默认白色。
 * 合法格式：#RGB 或 #RRGGBB（十六进制）。
 *
 * @param color 颜色字符串
 * @returns 合法颜色或 '#ffffff'
 */
export function normalizeColor(color) {
  if (typeof color === 'string' && /^#[0-9a-fA-F]{3}([0-9a-fA-F]{3})?$/.test(color)) {
    return color
  }
  return '#ffffff'
}
