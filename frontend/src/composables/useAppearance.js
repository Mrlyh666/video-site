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
  DEFAULT_APPEARANCE,
  sanitize,
  computeHtmlAttrs,
  normalizeField,
  INVALID_FIELD
} from '../utils/appearanceAttrs'
import { deleteBgImage } from '../utils/appearanceBg'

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

/**
 * 挂系统偏好监听。老 Safari（<14）只有 `addListener`，可选链会让它们静默不跟随系统，
 * 这里显式降级。`queryMedia` 返回 null（环境没有 matchMedia）时无事可做。
 * @param {MediaQueryList|null} mql
 * @param {() => void} cb
 */
function listenMedia(mql, cb) {
  if (!mql) return
  if (typeof mql.addEventListener === 'function') {
    mql.addEventListener('change', cb)
  } else if (typeof mql.addListener === 'function') {
    mql.addListener(cb)
  }
}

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

/**
 * 更新单个字段（点号路径）。非法值不写入并返回 false。
 * 校验规则与 `sanitize` 共用 `normalizeField`（单一来源，避免两套白名单漂移）。
 * @param {string} path 如 `'theme'`、`'background.blur'`
 * @param {*} value
 * @returns {boolean} 是否写入成功
 */
function update(path, value) {
  const v = normalizeField(path, value)
  if (v === INVALID_FIELD) return false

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
 * 删除 IndexedDB 里的背景图（R1：Task 6 已提供 appearanceBg.js）。
 * 静默失败：删除失败只是本机残留空间，不影响设置重置主流程。
 * @param {string} id 背景图主键
 */
function dropBgImage(id) {
  if (typeof id !== 'string' || !id) return
  deleteBgImage(id).catch(() => {})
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
 * 跨标签页同步（S8）：storage 事件只发给「同源的其他」标签页，本页 setItem 不触发，
 * 所以不会和 update() 自己形成回环。key 为 null 表示另一页 clear() 了整个 localStorage，
 * 此时重读存档：键没了就自然回到默认值。
 * @param {StorageEvent} e
 */
function onStorage(e) {
  if (e.key !== APPEARANCE_STORAGE_KEY && e.key !== null) return
  settings.value = sanitize(readRaw())
  apply()
}

/**
 * 应用一次当前设置并挂上系统偏好监听（`theme`/`reduceMotion` 为 `system` 时跟随系统）。
 * 重复调用不会重复挂监听。
 */
export function initAppearance() {
  apply()
  if (initialized) return
  initialized = true
  const onChange = () => apply()
  listenMedia(mqlDark, onChange)
  listenMedia(mqlMotion, onChange)
  globalThis.addEventListener?.('storage', onStorage)
}

/**
 * 外观设置 composable（单例）。
 * @returns {{ settings: import('vue').Ref, update: (path: string, value: *) => boolean, reset: () => void, resetGroup: (group: string) => boolean, apply: () => void }}
 */
export function useAppearance() {
  return { settings, update, reset, resetGroup, apply }
}
