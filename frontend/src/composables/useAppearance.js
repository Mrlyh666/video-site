/**
 * 外观设置 composable（第29章：外观与偏好设置中心）。
 *
 * 模块级单例：所有调用方共享同一份 `settings` ref，读写统一走这里。
 * 存储：localStorage key `appearance-settings`（JSON），读取失败/字段非法时逐字段回退默认。
 * 将来若接后端同步，只需要改这一个文件。
 */
import { ref } from 'vue'
import {
  APPEARANCE_STORAGE_KEY,
  THEMES,
  ACCENTS,
  REDUCE_MOTION_MODES,
  BG_TYPES,
  GRADIENTS,
  BG_SCOPES,
  SIDEBAR_MODES,
  DENSITIES,
  DEFAULT_APPEARANCE,
  sanitize,
  computeHtmlAttrs,
  clampBlur,
  clampDim,
  isHexColor
} from '../utils/appearanceAttrs'

const DARK_QUERY = '(prefers-color-scheme: dark)'
const MOTION_QUERY = '(prefers-reduced-motion: reduce)'

/** 从 localStorage 读原始存档；不可用或损坏时返回 null（由 sanitize 兜底） */
function readRaw() {
  try {
    const raw = globalThis.localStorage?.getItem(APPEARANCE_STORAGE_KEY)
    if (!raw) return null
    return JSON.parse(raw)
  } catch {
    return null
  }
}

/** 持久化；存储不可用时静默失败（内存态仍然生效） */
function persist(value) {
  try {
    globalThis.localStorage?.setItem(APPEARANCE_STORAGE_KEY, JSON.stringify(value))
  } catch {
    // 隐私模式 / 配额满：不打断用户操作
  }
}

/** 系统偏好查询；老环境或 jsdom 缺 matchMedia 时返回 null */
function queryMedia(query) {
  try {
    return globalThis.matchMedia?.(query) ?? null
  } catch {
    return null
  }
}

const mqlDark = queryMedia(DARK_QUERY)
const mqlMotion = queryMedia(MOTION_QUERY)

/** 模块级单例状态 */
const settings = ref(sanitize(readRaw()))

/** 写入 `<html>`：data-theme / data-accent / data-density / data-motion + class="dark" */
function apply() {
  const el = globalThis.document?.documentElement
  if (!el) return
  const attrs = computeHtmlAttrs(settings.value, {
    prefersDark: !!mqlDark?.matches,
    prefersReducedMotion: !!mqlMotion?.matches
  })
  el.setAttribute('data-theme', attrs['data-theme'])
  el.setAttribute('data-accent', attrs['data-accent'])
  el.setAttribute('data-density', attrs['data-density'])
  if (attrs['data-motion']) {
    el.setAttribute('data-motion', attrs['data-motion'])
  } else {
    el.removeAttribute('data-motion')
  }
  el.classList.toggle('dark', attrs.dark)
}

/** `normalize` 的"非法值"哨兵：与任何合法取值都不相等 */
const INVALID = Symbol('invalid')

/**
 * 校验并归一化一次 `update` 的写入值。
 * @param {string} path 点号路径
 * @param {*} value 新值
 * @returns {*} 归一化后的值；非法时返回 `INVALID`
 */
function normalize(path, value) {
  switch (path) {
    case 'theme':
      return THEMES.includes(value) ? value : INVALID
    case 'accent':
      return ACCENTS.includes(value) ? value : INVALID
    case 'reduceMotion':
      return REDUCE_MOTION_MODES.includes(value) ? value : INVALID
    case 'background.type':
      return BG_TYPES.includes(value) ? value : INVALID
    case 'background.solid':
      return isHexColor(value) ? value : INVALID
    case 'background.gradient':
      return GRADIENTS.includes(value) ? value : INVALID
    case 'background.imageId':
      return value === null || (typeof value === 'string' && value) ? value : INVALID
    case 'background.blur':
      return typeof value === 'number' && Number.isFinite(value) ? clampBlur(value) : INVALID
    case 'background.dim':
      return typeof value === 'number' && Number.isFinite(value) ? clampDim(value) : INVALID
    case 'background.scope':
      return BG_SCOPES.includes(value) ? value : INVALID
    case 'layout.sidebar':
      return SIDEBAR_MODES.includes(value) ? value : INVALID
    case 'layout.density':
      return DENSITIES.includes(value) ? value : INVALID
    default:
      return INVALID
  }
}

/**
 * 更新单个字段（点号路径）。非法值不写入并返回 false。
 * @param {string} path 如 `'theme'`、`'background.blur'`
 * @param {*} value
 * @returns {boolean} 是否写入成功
 */
function update(path, value) {
  const v = normalize(path, value)
  if (v === INVALID) return false

  const [group, key] = path.split('.')
  if (key === undefined) {
    settings.value[group] = v
  } else {
    settings.value[group][key] = v
  }
  persist(settings.value)
  apply()
  return true
}

/**
 * 删除 IndexedDB 里的背景图。
 * R1：`appearanceBg.js` 由 Task 6 创建，本任务不得 import 它，这里先留空实现。
 * @param {string} id 背景图主键
 */
function dropBgImage(id) {
  // TODO(ch29 Task 6): 删除 IndexedDB 里的背景图（import { deleteBgImage } from '../utils/appearanceBg' 后调用 deleteBgImage(id)）
  void id
}

/** 恢复全部默认值 */
function reset() {
  if (settings.value.background.imageId) dropBgImage(settings.value.background.imageId)
  settings.value = sanitize(null)
  persist(settings.value)
  apply()
}

/**
 * 只恢复某一分组的默认值。
 * @param {'appearance'|'background'|'layout'} group
 * @returns {boolean} 分组是否被识别
 */
function resetGroup(group) {
  if (group === 'appearance') {
    settings.value.theme = DEFAULT_APPEARANCE.theme
    settings.value.accent = DEFAULT_APPEARANCE.accent
    settings.value.reduceMotion = DEFAULT_APPEARANCE.reduceMotion
  } else if (group === 'background') {
    if (settings.value.background.imageId) dropBgImage(settings.value.background.imageId)
    settings.value.background = sanitize(null).background
  } else if (group === 'layout') {
    settings.value.layout = sanitize(null).layout
  } else {
    return false
  }
  persist(settings.value)
  apply()
  return true
}

let initialized = false

/**
 * 应用一次当前设置并挂上系统偏好监听（`theme`/`reduceMotion` 为 `system` 时跟随系统）。
 * 重复调用不会重复挂监听。
 */
export function initAppearance() {
  apply()
  if (initialized) return
  initialized = true
  const onChange = () => apply()
  mqlDark?.addEventListener?.('change', onChange)
  mqlMotion?.addEventListener?.('change', onChange)
}

/**
 * 外观设置 composable（单例）。
 * @returns {{ settings: import('vue').Ref, update: (path: string, value: *) => boolean, reset: () => void, resetGroup: (group: string) => boolean, apply: () => void }}
 */
export function useAppearance() {
  return { settings, update, reset, resetGroup, apply }
}
