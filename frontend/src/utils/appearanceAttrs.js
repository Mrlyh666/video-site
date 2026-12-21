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
 * 模糊半径夹到 0~24 的整数；非有限数值（非 number / NaN / Infinity）按默认值处理。
 * @param {number} v
 * @returns {number}
 */
export function clampBlur(v) {
  if (!isFiniteNumber(v)) return DEFAULT_APPEARANCE.background.blur
  return Math.round(Math.max(0, Math.min(24, v)))
}

/**
 * 遮罩不透明度夹到 0~0.9；非有限数值（非 number / NaN / Infinity）按默认值处理。
 * @param {number} v
 * @returns {number}
 */
export function clampDim(v) {
  if (!isFiniteNumber(v)) return DEFAULT_APPEARANCE.background.dim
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

/** `normalizeField` 的"非法值"哨兵：与任何合法取值都不相等 */
export const INVALID_FIELD = Symbol('invalid-field')

/**
 * 校验并归一化单个字段（点号路径）。
 * `sanitize` 与 `useAppearance().update` 共用这一份规则：新增字段只改这里一处，
 * 否则两套白名单漂移时 `update` 只会静默返回 false。
 * @param {string} path 如 `'theme'`、`'background.blur'`
 * @param {*} value
 * @returns {*} 归一化后的值；路径未知或取值非法时返回 `INVALID_FIELD`
 */
export function normalizeField(path, value) {
  switch (path) {
    case 'theme':
      return THEMES.includes(value) ? value : INVALID_FIELD
    case 'accent':
      return ACCENTS.includes(value) ? value : INVALID_FIELD
    case 'reduceMotion':
      return REDUCE_MOTION_MODES.includes(value) ? value : INVALID_FIELD
    case 'background.type':
      return BG_TYPES.includes(value) ? value : INVALID_FIELD
    case 'background.solid':
      return isHexColor(value) ? value : INVALID_FIELD
    case 'background.gradient':
      return GRADIENTS.includes(value) ? value : INVALID_FIELD
    case 'background.imageId':
      return value === null || (typeof value === 'string' && value) ? value : INVALID_FIELD
    case 'background.blur':
      return isFiniteNumber(value) ? clampBlur(value) : INVALID_FIELD
    case 'background.dim':
      return isFiniteNumber(value) ? clampDim(value) : INVALID_FIELD
    case 'background.scope':
      return BG_SCOPES.includes(value) ? value : INVALID_FIELD
    case 'layout.sidebar':
      return SIDEBAR_MODES.includes(value) ? value : INVALID_FIELD
    case 'layout.density':
      return DENSITIES.includes(value) ? value : INVALID_FIELD
    default:
      return INVALID_FIELD
  }
}

/** 单字段：命中 `normalizeField` 规则则保留归一值，否则回退默认 */
function pickField(path, raw, fallback) {
  const v = normalizeField(path, raw)
  return v === INVALID_FIELD ? fallback : v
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
    theme: pickField('theme', src.theme, DEFAULT_APPEARANCE.theme),
    accent: pickField('accent', src.accent, DEFAULT_APPEARANCE.accent),
    reduceMotion: pickField('reduceMotion', src.reduceMotion, DEFAULT_APPEARANCE.reduceMotion),
    background: {
      type: pickField('background.type', bg.type, DEFAULT_BG.type),
      solid: pickField('background.solid', bg.solid, DEFAULT_BG.solid),
      gradient: pickField('background.gradient', bg.gradient, DEFAULT_BG.gradient),
      imageId: pickField('background.imageId', bg.imageId, DEFAULT_BG.imageId),
      blur: pickField('background.blur', bg.blur, DEFAULT_BG.blur),
      dim: pickField('background.dim', bg.dim, DEFAULT_BG.dim),
      scope: pickField('background.scope', bg.scope, DEFAULT_BG.scope)
    },
    layout: {
      sidebar: pickField('layout.sidebar', layout.sidebar, DEFAULT_LAYOUT.sidebar),
      density: pickField('layout.density', layout.density, DEFAULT_LAYOUT.density)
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
    'data-accent': pickField('accent', s.accent, DEFAULT_APPEARANCE.accent),
    'data-motion': reduce ? 'reduce' : null,
    'data-density': pickField('layout.density', layout.density, DEFAULT_LAYOUT.density)
  }
}
