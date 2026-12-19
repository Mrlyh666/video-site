/**
 * 外观设置模型（第29章：外观与偏好设置中心）。
 *
 * 纯函数模块：不碰 DOM、不碰 localStorage，方便在测试与 index.html 的首屏预置脚本里复用同一套取值规则。
 * 改这里必须同步改 `frontend/index.html` 里的内联预置脚本（见 Task 2）。
 */

/** localStorage 存储 key */
export const APPEARANCE_STORAGE_KEY = 'appearance-settings'

export const THEMES = ['light', 'dark', 'system']
export const ACCENTS = ['red', 'blue', 'pink', 'green', 'purple']
export const REDUCE_MOTION_MODES = ['system', 'on', 'off']
export const BG_TYPES = ['none', 'solid', 'gradient', 'image']
export const GRADIENTS = ['dawn', 'dusk', 'forest', 'ocean', 'mono']
export const BG_SCOPES = ['all', 'home']
export const SIDEBAR_MODES = ['auto', 'expanded', 'mini']
export const DENSITIES = ['comfortable', 'compact']

/** 默认外观设置（不含字号缩放：已按用户决定移除） */
export const DEFAULT_APPEARANCE = {
  theme: 'system',        // 'light' | 'dark' | 'system'
  accent: 'red',          // 'red' | 'blue' | 'pink' | 'green' | 'purple'
  reduceMotion: 'system', // 'system' | 'on' | 'off'
  background: {
    type: 'none',         // 'none' | 'solid' | 'gradient' | 'image'
    solid: '#f9f9f9',
    gradient: 'dawn',     // 预设名
    imageId: null,        // IndexedDB 主键
    blur: 8,              // 0~24 px
    dim: 0.55,            // 遮罩不透明度 0~0.9
    scope: 'all'          // 'all' | 'home'
  },
  layout: {
    sidebar: 'auto',      // 'auto' | 'expanded' | 'mini'
    density: 'comfortable' // 'comfortable' | 'compact'
  }
}

const DEFAULT_BG = DEFAULT_APPEARANCE.background
const DEFAULT_LAYOUT = DEFAULT_APPEARANCE.layout

/** 是否为普通对象（排除 null 与数组） */
function isPlainObject(v) {
  return typeof v === 'object' && v !== null && !Array.isArray(v)
}

/** 有限数值 */
function isFiniteNumber(v) {
  return typeof v === 'number' && Number.isFinite(v)
}

/**
 * 模糊半径夹到 0~24 的整数。
 * @param {number} v
 * @returns {number}
 */
export function clampBlur(v) {
  return Math.round(Math.max(0, Math.min(24, v)))
}

/**
 * 遮罩不透明度夹到 0~0.9。
 * @param {number} v
 * @returns {number}
 */
export function clampDim(v) {
  return Math.max(0, Math.min(0.9, v))
}

/**
 * 是否为 6 位十六进制颜色（如 `#f9f9f9`）。
 * @param {*} v
 * @returns {boolean}
 */
export function isHexColor(v) {
  return typeof v === 'string' && /^#[0-9a-fA-F]{6}$/.test(v)
}

/** 枚举字段：命中白名单则保留，否则回退默认 */
function pickEnum(raw, list, fallback) {
  return list.includes(raw) ? raw : fallback
}

/** 数值字段：有限数值则夹取，否则回退默认 */
function pickClamped(raw, clamp, fallback) {
  return isFiniteNumber(raw) ? clamp(raw) : fallback
}

/**
 * 逐字段校验并补齐一份完整的设置。
 * 非法值逐字段回退默认，合法兄弟字段保留；`background` 与 `layout` 两个子树深合并。
 * 永远返回新对象，不与 `DEFAULT_APPEARANCE` 共享子树。
 * @param {*} raw 任意输入（字符串、null、数组、缺字段对象都安全）
 * @returns {object} 完整设置
 */
export function sanitize(raw) {
  const src = isPlainObject(raw) ? raw : {}
  const bg = isPlainObject(src.background) ? src.background : {}
  const layout = isPlainObject(src.layout) ? src.layout : {}

  return {
    theme: pickEnum(src.theme, THEMES, DEFAULT_APPEARANCE.theme),
    accent: pickEnum(src.accent, ACCENTS, DEFAULT_APPEARANCE.accent),
    reduceMotion: pickEnum(src.reduceMotion, REDUCE_MOTION_MODES, DEFAULT_APPEARANCE.reduceMotion),
    background: {
      type: pickEnum(bg.type, BG_TYPES, DEFAULT_BG.type),
      solid: isHexColor(bg.solid) ? bg.solid : DEFAULT_BG.solid,
      gradient: pickEnum(bg.gradient, GRADIENTS, DEFAULT_BG.gradient),
      imageId: typeof bg.imageId === 'string' && bg.imageId ? bg.imageId : DEFAULT_BG.imageId,
      blur: pickClamped(bg.blur, clampBlur, DEFAULT_BG.blur),
      dim: pickClamped(bg.dim, clampDim, DEFAULT_BG.dim),
      scope: pickEnum(bg.scope, BG_SCOPES, DEFAULT_BG.scope)
    },
    layout: {
      sidebar: pickEnum(layout.sidebar, SIDEBAR_MODES, DEFAULT_LAYOUT.sidebar),
      density: pickEnum(layout.density, DENSITIES, DEFAULT_LAYOUT.density)
    }
  }
}

/**
 * 由设置与系统偏好算出要写到 `<html>` 上的属性（不碰 DOM）。
 * 显式取值时不跟随系统。
 * @param {object} settings 完整设置（建议先过 `sanitize`）
 * @param {{ prefersDark?: boolean, prefersReducedMotion?: boolean }} media 系统偏好
 * @returns {{ 'data-theme': 'light'|'dark', dark: boolean, 'data-accent': string, 'data-motion': 'reduce'|null, 'data-density': string }}
 */
export function computeHtmlAttrs(settings, { prefersDark = false, prefersReducedMotion = false } = {}) {
  const s = isPlainObject(settings) ? settings : DEFAULT_APPEARANCE
  const layout = isPlainObject(s.layout) ? s.layout : DEFAULT_LAYOUT

  const dark = s.theme === 'dark' || (s.theme !== 'light' && prefersDark)
  const reduce =
    s.reduceMotion === 'on' || (s.reduceMotion !== 'off' && prefersReducedMotion)

  return {
    'data-theme': dark ? 'dark' : 'light',
    dark,
    'data-accent': pickEnum(s.accent, ACCENTS, DEFAULT_APPEARANCE.accent),
    'data-motion': reduce ? 'reduce' : null,
    'data-density': pickEnum(layout.density, DENSITIES, DEFAULT_LAYOUT.density)
  }
}
