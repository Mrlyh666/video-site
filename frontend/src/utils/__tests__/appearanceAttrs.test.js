import { describe, it, expect } from 'vitest'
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
  normalizeField,
  INVALID_FIELD,
  clampBlur,
  clampDim,
  isHexColor
} from '../appearanceAttrs'

describe('appearanceAttrs 常量与默认值', () => {
  it('导出存储 key 与全部枚举', () => {
    expect(APPEARANCE_STORAGE_KEY).toBe('appearance-settings')
    expect(THEMES).toEqual(['light', 'dark', 'system'])
    expect(ACCENTS).toEqual(['red', 'blue', 'pink', 'green', 'purple'])
    expect(REDUCE_MOTION_MODES).toEqual(['system', 'on', 'off'])
    expect(BG_TYPES).toEqual(['none', 'solid', 'gradient', 'image'])
    expect(GRADIENTS).toEqual(['dawn', 'dusk', 'forest', 'ocean', 'mono'])
    expect(BG_SCOPES).toEqual(['all', 'home'])
    expect(SIDEBAR_MODES).toEqual(['auto', 'expanded', 'mini'])
    expect(DENSITIES).toEqual(['comfortable', 'compact'])
  })

  it('DEFAULT_APPEARANCE 字段与取值', () => {
    expect(DEFAULT_APPEARANCE.theme).toBe('system')
    expect(DEFAULT_APPEARANCE.accent).toBe('red')
    expect(DEFAULT_APPEARANCE.reduceMotion).toBe('system')
    expect(DEFAULT_APPEARANCE.background.type).toBe('none')
    expect(DEFAULT_APPEARANCE.background.solid).toBe('#f9f9f9')
    expect(DEFAULT_APPEARANCE.background.gradient).toBe('dawn')
    expect(DEFAULT_APPEARANCE.background.imageId).toBe(null)
    expect(DEFAULT_APPEARANCE.background.blur).toBe(8)
    expect(DEFAULT_APPEARANCE.background.dim).toBe(0.55)
    expect(DEFAULT_APPEARANCE.background.scope).toBe('all')
    expect(DEFAULT_APPEARANCE.layout.sidebar).toBe('auto')
    expect(DEFAULT_APPEARANCE.layout.density).toBe('comfortable')
  })

  it('DEFAULT_APPEARANCE 不含 fontScale（字号缩放已按用户决定移除）', () => {
    expect('fontScale' in DEFAULT_APPEARANCE).toBe(false)
  })
})

describe('sanitize 逐字段校验', () => {
  it('坏 JSON 字符串、null、数组、undefined 一律回退默认', () => {
    expect(sanitize('not-json{')).toEqual(DEFAULT_APPEARANCE)
    expect(sanitize('{"theme":"dark"}')).toEqual(DEFAULT_APPEARANCE)
    expect(sanitize(null)).toEqual(DEFAULT_APPEARANCE)
    expect(sanitize(undefined)).toEqual(DEFAULT_APPEARANCE)
    expect(sanitize([1, 2, 3])).toEqual(DEFAULT_APPEARANCE)
  })

  it('缺字段时用默认值补齐', () => {
    expect(sanitize({})).toEqual(DEFAULT_APPEARANCE)
    const s = sanitize({ accent: 'blue' })
    expect(s.accent).toBe('blue')
    expect(s.theme).toBe('system')
    expect(s.background).toEqual(DEFAULT_APPEARANCE.background)
    expect(s.layout).toEqual(DEFAULT_APPEARANCE.layout)
  })

  it('字段类型错时回退默认', () => {
    expect(sanitize({ theme: 'purple' }).theme).toBe('system')
    expect(sanitize({ accent: 5 }).accent).toBe('red')
    expect(sanitize({ reduceMotion: true }).reduceMotion).toBe('system')
    expect(sanitize({ background: { blur: 'abc' } }).background.blur).toBe(8)
    expect(sanitize({ background: { dim: 'x' } }).background.dim).toBe(0.55)
    expect(sanitize({ background: { solid: 'red' } }).background.solid).toBe('#f9f9f9')
    expect(sanitize({ background: { imageId: 42 } }).background.imageId).toBe(null)
    expect(sanitize({ layout: 5 }).layout).toEqual(DEFAULT_APPEARANCE.layout)
    expect(sanitize({ background: 'nope' }).background).toEqual(DEFAULT_APPEARANCE.background)
  })

  it('非法字段回退默认时保留合法兄弟字段', () => {
    const s = sanitize({ theme: 'dark', background: { type: 'solid', solid: 'red' } })
    expect(s.theme).toBe('dark')
    expect(s.background.type).toBe('solid')
    expect(s.background.solid).toBe('#f9f9f9')
    expect(s.background.blur).toBe(8)
    expect(s.background.dim).toBe(0.55)
    expect(s.background.scope).toBe('all')
  })

  it('合法值原样保留（含数值夹取与子树深合并）', () => {
    const s = sanitize({
      theme: 'light',
      accent: 'green',
      reduceMotion: 'on',
      background: { type: 'image', solid: '#123456', gradient: 'ocean', imageId: 'abc', blur: 99, dim: 2, scope: 'home' },
      layout: { sidebar: 'mini', density: 'compact' }
    })
    expect(s.theme).toBe('light')
    expect(s.accent).toBe('green')
    expect(s.reduceMotion).toBe('on')
    expect(s.background).toEqual({
      type: 'image', solid: '#123456', gradient: 'ocean', imageId: 'abc', blur: 24, dim: 0.9, scope: 'home'
    })
    expect(s.layout).toEqual({ sidebar: 'mini', density: 'compact' })
  })

  it('返回全新对象，不与 DEFAULT_APPEARANCE 共享子树', () => {
    const s = sanitize(null)
    expect(s).not.toBe(DEFAULT_APPEARANCE)
    expect(s.background).not.toBe(DEFAULT_APPEARANCE.background)
    expect(s.layout).not.toBe(DEFAULT_APPEARANCE.layout)
  })
})

describe('clampBlur / clampDim / isHexColor', () => {
  it('clampBlur 夹到 0~24 整数', () => {
    expect(clampBlur(-5)).toBe(0)
    expect(clampBlur(99)).toBe(24)
    expect(clampBlur(7.6)).toBe(8)
    expect(clampBlur(0)).toBe(0)
    expect(clampBlur(24)).toBe(24)
  })

  it('clampDim 夹到 0~0.9', () => {
    expect(clampDim(2)).toBe(0.9)
    expect(clampDim(-1)).toBe(0)
    expect(clampDim(0.55)).toBe(0.55)
  })

  it('isHexColor 只认 6 位十六进制', () => {
    expect(isHexColor('#f9f9f9')).toBe(true)
    expect(isHexColor('#FF0000')).toBe(true)
    expect(isHexColor('red')).toBe(false)
    expect(isHexColor('#fff')).toBe(false)
    expect(isHexColor('f9f9f9')).toBe(false)
    expect(isHexColor('#gggggg')).toBe(false)
    expect(isHexColor(null)).toBe(false)
  })

  it('clampBlur / clampDim 遇到非有限数值按默认值处理，不返回 NaN', () => {
    expect(clampBlur('abc')).toBe(8)
    expect(clampBlur(NaN)).toBe(8)
    expect(clampBlur(undefined)).toBe(8)
    expect(clampBlur(null)).toBe(8)
    expect(clampBlur(Infinity)).toBe(8)
    expect(clampDim('abc')).toBe(0.55)
    expect(clampDim(NaN)).toBe(0.55)
    expect(clampDim(undefined)).toBe(0.55)
    expect(clampDim(null)).toBe(0.55)
    expect(clampDim(Infinity)).toBe(0.55)
  })
})

describe('normalizeField（sanitize 与 update 共用的单一校验来源）', () => {
  it('合法值返回归一化后的值', () => {
    expect(normalizeField('theme', 'dark')).toBe('dark')
    expect(normalizeField('accent', 'blue')).toBe('blue')
    expect(normalizeField('background.solid', '#123456')).toBe('#123456')
    expect(normalizeField('background.imageId', null)).toBe(null)
    expect(normalizeField('background.imageId', 'id-1')).toBe('id-1')
    expect(normalizeField('background.blur', 30)).toBe(24)
    expect(normalizeField('background.dim', 2)).toBe(0.9)
  })

  it('非法值与未知路径返回 INVALID_FIELD', () => {
    expect(normalizeField('theme', 'purple')).toBe(INVALID_FIELD)
    expect(normalizeField('accent', 5)).toBe(INVALID_FIELD)
    expect(normalizeField('background.solid', 'red')).toBe(INVALID_FIELD)
    expect(normalizeField('background.blur', 'abc')).toBe(INVALID_FIELD)
    expect(normalizeField('background.dim', null)).toBe(INVALID_FIELD)
    expect(normalizeField('background.imageId', 42)).toBe(INVALID_FIELD)
    expect(normalizeField('layout.sidebar', 'wide')).toBe(INVALID_FIELD)
    expect(normalizeField('nope', 1)).toBe(INVALID_FIELD)
  })

  it('DEFAULT_APPEARANCE 的每个叶子路径都被 normalizeField 覆盖（防两套白名单漂移）', () => {
    const leafPaths = (obj, prefix = '') =>
      Object.entries(obj).flatMap(([k, v]) => {
        const path = prefix ? `${prefix}.${k}` : k
        return v && typeof v === 'object' && !Array.isArray(v) ? leafPaths(v, path) : [path]
      })

    const paths = leafPaths(DEFAULT_APPEARANCE)
    expect(paths).toEqual([
      'theme', 'accent', 'reduceMotion',
      'background.type', 'background.solid', 'background.gradient',
      'background.imageId', 'background.blur', 'background.dim', 'background.scope',
      'layout.sidebar', 'layout.density'
    ])
    for (const path of paths) {
      const fallback = path.split('.').reduce((o, k) => o[k], DEFAULT_APPEARANCE)
      expect(normalizeField(path, fallback)).not.toBe(INVALID_FIELD)
    }
  })
})

describe('computeHtmlAttrs', () => {
  const base = () => sanitize(null)

  it('theme=system 跟随系统', () => {
    const a = computeHtmlAttrs(base(), { prefersDark: true, prefersReducedMotion: false })
    expect(a['data-theme']).toBe('dark')
    expect(a.dark).toBe(true)
    const b = computeHtmlAttrs(base(), { prefersDark: false, prefersReducedMotion: false })
    expect(b['data-theme']).toBe('light')
    expect(b.dark).toBe(false)
  })

  it('显式 light 不跟随系统，显式 dark 不跟随系统', () => {
    const light = base()
    light.theme = 'light'
    const a = computeHtmlAttrs(light, { prefersDark: true, prefersReducedMotion: false })
    expect(a['data-theme']).toBe('light')
    expect(a.dark).toBe(false)

    const dark = base()
    dark.theme = 'dark'
    const b = computeHtmlAttrs(dark, { prefersDark: false, prefersReducedMotion: false })
    expect(b['data-theme']).toBe('dark')
    expect(b.dark).toBe(true)
  })

  it('reduceMotion=system 跟随系统', () => {
    const a = computeHtmlAttrs(base(), { prefersDark: false, prefersReducedMotion: true })
    expect(a['data-motion']).toBe('reduce')
    const b = computeHtmlAttrs(base(), { prefersDark: false, prefersReducedMotion: false })
    expect(b['data-motion']).toBe(null)
  })

  it('reduceMotion 显式取值不跟随系统', () => {
    const on = base()
    on.reduceMotion = 'on'
    expect(computeHtmlAttrs(on, { prefersDark: false, prefersReducedMotion: false })['data-motion']).toBe('reduce')

    const off = base()
    off.reduceMotion = 'off'
    expect(computeHtmlAttrs(off, { prefersDark: false, prefersReducedMotion: true })['data-motion']).toBe(null)
  })

  it('透传 accent 与 density', () => {
    const s = base()
    s.accent = 'purple'
    s.layout.density = 'compact'
    const a = computeHtmlAttrs(s, { prefersDark: false, prefersReducedMotion: false })
    expect(a['data-accent']).toBe('purple')
    expect(a['data-density']).toBe('compact')
  })
})
