/**
 * 第29章 Task 2 契约测试：主题变量体系 + 首屏防闪烁预置。
 *
 * 纯文本解析（不跑 CSS 引擎）：
 *   - `.vue` 里用到的每个 `--yt-*` 必须在 `theme.css` 的 `:root` 里有定义；
 *   - 每个颜色变量必须在深色下有取值（`html[data-theme="dark"]` 块或任一 `html.dark[data-accent="…"]` 块）；
 *   - 5 套主题色块必须覆盖 `--yt-red` / `--yt-red-hover` / `--yt-red-light` / `--el-color-primary`；
 *   - `main.js` 里 Element 深色变量必须先于 `theme.css` 引入；
 *   - `index.html` 必须有同步内联预置脚本，且行为与 `computeHtmlAttrs` 一致。
 *
 * 新增变量时：要么在深色块里给值，要么加进下面两个白名单。
 */
import { readFileSync, readdirSync, existsSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect } from 'vitest'

/** 从 cwd 往上找含 src/styles/theme.css 的目录（vitest 的 cwd 就是 frontend） */
function resolveFrontendDir() {
  let dir = process.cwd()
  for (let i = 0; i < 6; i++) {
    if (existsSync(path.join(dir, 'src', 'styles', 'theme.css'))) return dir
    const parent = path.dirname(dir)
    if (parent === dir) break
    dir = parent
  }
  throw new Error('找不到 frontend/src/styles/theme.css')
}

const FRONTEND_DIR = resolveFrontendDir()
const SRC_DIR = path.join(FRONTEND_DIR, 'src')

const themeCss = readFileSync(path.join(SRC_DIR, 'styles', 'theme.css'), 'utf8')
const mainJs = readFileSync(path.join(SRC_DIR, 'main.js'), 'utf8')
const indexHtml = readFileSync(path.join(FRONTEND_DIR, 'index.html'), 'utf8')

const ACCENTS = ['red', 'blue', 'pink', 'green', 'purple']

/** 永远深色的区域（播放器、后台等）：不参与主题切换 */
const DARK_REGION_VARS = [
  '--yt-dark-bg',
  '--yt-dark-elevated',
  '--yt-dark-border',
  '--yt-dark-text',
  '--yt-dark-text-secondary',
  '--yt-player-bg',
  '--yt-bg',
  '--yt-bg-elevated',
  '--yt-text-on-dark',
  '--yt-text-on-dark-secondary',
  '--yt-border-dark',
  '--yt-glass-bg',
  '--yt-glass-border'
]
/** 整组 `--yt-dark-*` 前缀都是深色区域变量（含页头控件长尾值），不要求在深色块里取值 */
function isDarkRegionVar(name) {
  return DARK_REGION_VARS.includes(name) || name.startsWith('--yt-dark-')
}

/** 非颜色变量：尺寸 / 圆角 / 字体 / 网格密度，深色下不变 */
const NON_COLOR_VARS = [
  '--yt-header-height',
  '--yt-sidebar-width',
  '--yt-sidebar-mini-width',
  '--yt-content-max-width',
  '--yt-radius-sm',
  '--yt-radius-md',
  '--yt-radius-pill',
  '--yt-font',
  '--yt-grid-min',
  '--yt-grid-gap',
  '--yt-glass-blur',
  '--yt-glass-saturate'
]

/** 浅色状态色必须等于现有字面量（换算成变量后不能变像素） */
/* 唯一例外：--yt-status-success-border 没有任何 .vue 用到、没有可对齐的字面量，
   所以 pin 的是 Element 的 success 边框 token 引用，而不是某个 hex。 */
const REQUIRED_LIGHT_VALUES = {
  '--yt-status-warn-bg': '#fff7e6',
  '--yt-status-warn-fg': '#b26a00',
  '--yt-status-warn-border': '#ffe0a3',
  '--yt-status-info-bg': '#f0f5ff',
  '--yt-status-info-fg': '#1c4dbd',
  '--yt-status-info-border': '#c6d9ff',
  '--yt-status-danger-bg': '#fdecec',
  '--yt-status-danger-fg': '#a8071a',
  '--yt-status-danger-border': '#ffccc7',
  '--yt-status-danger-bg-alt': '#fff1f0',
  '--yt-status-success-bg': '#f0f9eb',
  '--yt-status-success-fg': '#4caf50',
  '--yt-status-success-border': 'var(--el-color-success-light-7)',
  '--yt-status-success-fg-alt': '#67c23a'
}

/** 每个主题色块都必须覆盖的变量：品牌色 trio(3) + Element 主色(1) + light-3/5/7/8/9(5) + dark-2(1) = 10 个 */
const ACCENT_REQUIRED_VARS = [
  '--yt-red',
  '--yt-red-hover',
  '--yt-red-light',
  '--el-color-primary',
  '--el-color-primary-light-3',
  '--el-color-primary-light-5',
  '--el-color-primary-light-7',
  '--el-color-primary-light-8',
  '--el-color-primary-light-9',
  '--el-color-primary-dark-2'
]

/** red 主题色块必须保持现状的全部 10 个取值（换成变量后一个像素都不能变） */
const RED_ACCENT_VALUES = {
  '--yt-red': '#ff0000',
  '--yt-red-hover': '#cc0000',
  '--yt-red-light': 'rgba(255,0,0,0.1)',
  '--el-color-primary': '#ff0000',
  '--el-color-primary-light-3': '#ff5252',
  '--el-color-primary-light-5': '#ff8080',
  '--el-color-primary-light-7': '#ffaeae',
  '--el-color-primary-light-8': '#ffcccc',
  '--el-color-primary-light-9': '#ffe5e5',
  '--el-color-primary-dark-2': '#cc0000'
}

/** 取出某个选择器后第一个 `{ … }` 块的内容；选择器不存在返回 null */
function extractBlock(css, selector) {
  const start = css.indexOf(selector)
  if (start === -1) return null
  const open = css.indexOf('{', start)
  if (open === -1) return null
  let depth = 0
  for (let i = open; i < css.length; i++) {
    if (css[i] === '{') depth++
    else if (css[i] === '}') {
      depth--
      if (depth === 0) return css.slice(open + 1, i)
    }
  }
  return null
}

/** 选择器文本（从上一个 `}` 或文件头到 `{`） */
function selectorText(css, selector) {
  const start = css.indexOf(selector)
  if (start === -1) return null
  const open = css.indexOf('{', start)
  if (open === -1) return null
  const prevEnd = css.lastIndexOf('}', open)
  return css.slice(prevEnd + 1, open).trim()
}

/** 块内声明的变量名 → 取值（去空白、小写，便于比较） */
function declaredMap(block) {
  const map = new Map()
  if (!block) return map
  const re = /(--[a-zA-Z0-9-]+)\s*:\s*([^;]+);/g
  let m
  while ((m = re.exec(block)) !== null) {
    map.set(m[1], m[2].replace(/\s+/g, '').toLowerCase())
  }
  return map
}

function declaredNames(block) {
  return new Set(declaredMap(block).keys())
}

function collectVueFiles(dir) {
  return readdirSync(dir, { recursive: true })
    .map((rel) => path.join(dir, rel))
    .filter((p) => p.endsWith('.vue') && !p.split(path.sep).includes('__tests__'))
}

const vueFiles = collectVueFiles(SRC_DIR)

/** `.vue` 里 `var(--yt-xxx` 用到的变量名 → 出现位置（用于报错定位） */
const usedVars = new Map()
for (const file of vueFiles) {
  const src = readFileSync(file, 'utf8')
  const re = /var\(\s*(--yt-[a-z0-9-]+)/g
  let m
  while ((m = re.exec(src)) !== null) {
    if (!usedVars.has(m[1])) {
      const line = src.slice(0, m.index).split('\n').length
      usedVars.set(m[1], `${path.relative(SRC_DIR, file)}:${line}`)
    }
  }
}

const rootBlock = extractBlock(themeCss, ':root')
const rootVars = declaredNames(rootBlock)
const darkBlock = extractBlock(themeCss, 'html[data-theme="dark"]')
const accentBlocks = new Map(
  ACCENTS.map((a) => [a, extractBlock(themeCss, `html[data-accent="${a}"]`)])
)
const accentDarkBlocks = ACCENTS.map((a) =>
  extractBlock(themeCss, `html.dark[data-accent="${a}"]`)
)

/** 深色下的取值来源：`html[data-theme="dark"]` 块 + 任一 `html.dark[data-accent]` 块 */
const darkCoverage = new Set([
  ...declaredNames(darkBlock),
  ...accentDarkBlocks.flatMap((b) => [...declaredNames(b)])
])

describe('theme.css 变量契约', () => {
  it('存在 :root 块', () => {
    expect(rootBlock, 'theme.css 应包含 :root 块').not.toBeNull()
  })

  it('玻璃 token 在 :root 有定义且取值固定（ch32）', () => {
    const map = declaredMap(rootBlock)
    expect(map.get('--yt-glass-bg')).toBe('rgba(15,15,15,0.55)')
    expect(map.get('--yt-glass-border')).toBe('rgba(255,255,255,0.12)')
    expect(map.get('--yt-glass-blur')).toBe('16px')
    expect(map.get('--yt-glass-saturate')).toBe('1.5')
  })

  it('.vue 用到的每个 --yt-* 都在 :root 里定义', () => {
    const missing = [...usedVars.entries()]
      .filter(([name]) => !rootVars.has(name))
      .map(([name, at]) => `${name}（${at}）`)
      .sort()
    expect(missing).toEqual([])
  })

  it('.vue 用到的每个颜色变量在深色下都有取值', () => {
    const missing = [...usedVars.keys()]
      .filter((n) => !isDarkRegionVar(n) && !NON_COLOR_VARS.includes(n))
      .filter((n) => !darkCoverage.has(n))
      .sort()
    expect(missing).toEqual([])
  })

  it(':root 里每个颜色变量在深色下都有取值（白名单除外）', () => {
    const missing = [...rootVars]
      .filter((n) => !isDarkRegionVar(n) && !NON_COLOR_VARS.includes(n))
      .filter((n) => !darkCoverage.has(n))
      .sort()
    expect(missing).toEqual([])
  })

  it('浅色状态色取值等于现有字面量', () => {
    const map = declaredMap(rootBlock)
    const wrong = Object.entries(REQUIRED_LIGHT_VALUES)
      .filter(([name, value]) => map.get(name) !== value.replace(/\s+/g, '').toLowerCase())
      .map(([name, value]) => `${name} 期望 ${value} 实际 ${map.get(name) ?? '未定义'}`)
    expect(wrong).toEqual([])
  })

  it('深色块给全部状态色（含两个 -alt）取值', () => {
    const dark = declaredNames(darkBlock)
    const missing = Object.keys(REQUIRED_LIGHT_VALUES)
      .filter((n) => !dark.has(n))
      .sort()
    expect(missing).toEqual([])
  })

  it('存在 html.dark[data-accent="red"]（Review Focus 5 锚点）', () => {
    expect(themeCss).toContain('html.dark[data-accent="red"]')
  })

  it('5 套主题色块齐全，且每个都声明全部 10 个变量（品牌色 trio + Element 主色全档）', () => {
    const problems = []
    for (const accent of ACCENTS) {
      const block = accentBlocks.get(accent)
      if (!block) {
        problems.push(`${accent}: 缺少 html[data-accent="${accent}"] 块`)
        continue
      }
      const names = declaredNames(block)
      for (const name of ACCENT_REQUIRED_VARS) {
        if (!names.has(name)) problems.push(`${accent}: 未覆盖 ${name}`)
      }
      if (names.size !== ACCENT_REQUIRED_VARS.length) {
        const extra = [...names].filter((n) => !ACCENT_REQUIRED_VARS.includes(n))
        if (extra.length) problems.push(`${accent}: 多出未登记变量 ${extra.join(', ')}`)
      }
    }
    expect(problems).toEqual([])
  })

  it('每个主题色块的选择器都是两段（html[data-accent] + html.dark[data-accent]）', () => {
    const problems = []
    for (const accent of ACCENTS) {
      const sel = selectorText(themeCss, `html[data-accent="${accent}"]`)
      if (!sel) {
        problems.push(`${accent}: 缺少块`)
        continue
      }
      if (!sel.includes(`html[data-accent="${accent}"]`)) {
        problems.push(`${accent}: 选择器缺 html[data-accent="${accent}"]`)
      }
      if (!sel.includes(`html.dark[data-accent="${accent}"]`)) {
        problems.push(`${accent}: 选择器缺 html.dark[data-accent="${accent}"]（压不过 Element 的 html.dark）`)
      }
    }
    expect(problems).toEqual([])
  })

  it('red 主题色块保持现状取值：10 个变量全部 pin 死（不改变任何像素）', () => {
    const map = declaredMap(accentBlocks.get('red'))
    const wrong = Object.entries(RED_ACCENT_VALUES)
      .filter(([name, value]) => map.get(name) !== value.replace(/\s+/g, '').toLowerCase())
      .map(([name, value]) => `${name} 期望 ${value} 实际 ${map.get(name) ?? '未定义'}`)
    expect(wrong).toEqual([])
    expect(map.size, 'red 块变量数应正好 10 个').toBe(Object.keys(RED_ACCENT_VALUES).length)
  })

  it('存在紧凑密度块', () => {
    const compact = declaredMap(extractBlock(themeCss, 'html[data-density="compact"]'))
    expect(compact.get('--yt-grid-min')).toBe('240px')
    expect(compact.get('--yt-grid-gap')).toBe('12px')
  })

  it('body 仍然用 var(--yt-bg-page) 做背景', () => {
    const body = extractBlock(themeCss, 'body')
    expect(body).toContain('background: var(--yt-bg-page)')
  })
})

describe('main.js CSS 引入顺序', () => {
  it('Element 深色变量先于 theme.css 引入', () => {
    const base = mainJs.indexOf('element-plus/dist/index.css')
    const dark = mainJs.indexOf('element-plus/theme-chalk/dark/css-vars.css')
    const theme = mainJs.indexOf('./styles/theme.css')
    expect(base, '应引入 element-plus/dist/index.css').toBeGreaterThan(-1)
    expect(dark, '应引入 element-plus/theme-chalk/dark/css-vars.css').toBeGreaterThan(-1)
    expect(theme, '应引入 ./styles/theme.css').toBeGreaterThan(-1)
    expect(dark).toBeGreaterThan(base)
    expect(theme).toBeGreaterThan(dark)
  })
})

/** 取出 index.html 里带 appearance-settings 的内联脚本 */
function findInlineScript(html) {
  const re = /<script\b([^>]*)>([\s\S]*?)<\/script>/g
  let m
  while ((m = re.exec(html)) !== null) {
    if (m[2].includes('appearance-settings')) {
      return { attrs: m[1], body: m[2], index: m.index }
    }
  }
  return null
}

const inlineScript = findInlineScript(indexHtml)

/** 用假的 window / document 执行内联脚本，返回记录到的属性写入。
 *  presetAttrs / presetClasses 用来模拟"上一次渲染留下的旧属性"，
 *  这样才能断言 removeAttribute('data-motion') 与 classList.remove('dark') 真的把旧值清掉。 */
function runInlineScript({
  stored = null,
  prefersDark = false,
  prefersReducedMotion = false,
  storageThrows = false,
  matchMediaThrows = false,
  noRoot = false,
  presetAttrs = {},
  presetClasses = []
} = {}) {
  const attrs = { ...presetAttrs }
  const classes = new Set(presetClasses)
  const root = {
    setAttribute(name, value) { attrs[name] = value },
    removeAttribute(name) { delete attrs[name] },
    classList: {
      add(c) { classes.add(c) },
      remove(c) { classes.delete(c) },
      contains(c) { return classes.has(c) }
    }
  }
  const win = {
    get localStorage() {
      if (storageThrows) throw new Error('SecurityError: storage disabled')
      return { getItem: () => stored }
    },
    matchMedia(query) {
      if (matchMediaThrows) throw new Error('matchMedia unavailable')
      if (query.includes('prefers-color-scheme')) return { matches: prefersDark }
      if (query.includes('prefers-reduced-motion')) return { matches: prefersReducedMotion }
      return { matches: false }
    }
  }
  const doc = noRoot ? { documentElement: null } : { documentElement: root }
  // eslint-disable-next-line no-new-func
  const fn = new Function('window', 'document', inlineScript.body)
  fn(win, doc)
  return { attrs, classes }
}

describe('index.html 首屏预置脚本', () => {
  it('存在含 appearance-settings 的内联脚本', () => {
    expect(inlineScript, 'index.html 应包含读 appearance-settings 的内联预置脚本').not.toBeNull()
  })

  it('这段脚本是同步内联脚本（无 type / defer / src），且不 import 模块', () => {
    const { attrs, body } = inlineScript
    expect(attrs).not.toMatch(/\btype\s*=/)
    expect(attrs).not.toMatch(/\bdefer\b/)
    expect(attrs).not.toMatch(/\bsrc\s*=/)
    expect(body).not.toMatch(/\bimport\b/)
  })

  it('位于 <meta name="viewport"> 之后、<title> 之前', () => {
    const viewport = indexHtml.indexOf('name="viewport"')
    const title = indexHtml.indexOf('<title>')
    expect(viewport).toBeGreaterThan(-1)
    expect(title).toBeGreaterThan(-1)
    expect(inlineScript.index).toBeGreaterThan(viewport)
    expect(inlineScript.index).toBeLessThan(title)
  })

  it('写 data-theme / data-accent / data-density / data-motion，并注明同步 appearanceAttrs.js', () => {
    const { body } = inlineScript
    expect(body).toContain('data-theme')
    expect(body).toContain('data-accent')
    expect(body).toContain('data-density')
    expect(body).toContain('data-motion')
    expect(body).toContain('appearanceAttrs.js')
  })

  it('整段包在 try/catch 里，读取与写属性都不抛', () => {
    expect(inlineScript.body).toMatch(/\btry\b/)
    expect(inlineScript.body).toMatch(/\bcatch\b/)
  })

  it('模块入口脚本仍然存在', () => {
    expect(indexHtml).toContain('src="/src/main.js"')
  })

  it('无存档时按系统偏好回退默认（system / red / comfortable）', () => {
    const { attrs, classes } = runInlineScript({ stored: null, prefersDark: true })
    expect(attrs['data-theme']).toBe('dark')
    expect(attrs['data-accent']).toBe('red')
    expect(attrs['data-density']).toBe('comfortable')
    expect(classes.has('dark')).toBe(true)
  })

  it('显式 dark / light 不跟随系统', () => {
    const dark = runInlineScript({
      stored: JSON.stringify({ theme: 'dark', accent: 'blue', reduceMotion: 'on', layout: { density: 'compact' } }),
      prefersDark: false,
      prefersReducedMotion: false
    })
    expect(dark.attrs['data-theme']).toBe('dark')
    expect(dark.attrs['data-accent']).toBe('blue')
    expect(dark.attrs['data-density']).toBe('compact')
    expect(dark.attrs['data-motion']).toBe('reduce')
    expect(dark.classes.has('dark')).toBe(true)

    const light = runInlineScript({
      stored: JSON.stringify({ theme: 'light', accent: 'pink', reduceMotion: 'off', layout: { density: 'comfortable' } }),
      prefersDark: true,
      prefersReducedMotion: true
    })
    expect(light.attrs['data-theme']).toBe('light')
    expect(light.attrs['data-accent']).toBe('pink')
    expect(light.attrs['data-density']).toBe('comfortable')
    expect(light.attrs['data-motion']).toBeUndefined()
    expect(light.classes.has('dark')).toBe(false)
  })

  it('删除路径：旧属性与 dark 类会被清掉（不残留上一次渲染的值）', () => {
    // 预置上一次渲染留下的 data-motion / class="dark"，这次是 light + 关闭动效
    const cleared = runInlineScript({
      stored: JSON.stringify({ theme: 'light', reduceMotion: 'off' }),
      prefersDark: true,
      prefersReducedMotion: true,
      presetAttrs: { 'data-motion': 'reduce' },
      presetClasses: ['dark']
    })
    expect(cleared.attrs['data-theme']).toBe('light')
    expect('data-motion' in cleared.attrs, 'data-motion 应被 removeAttribute 掉').toBe(false)
    expect(cleared.classes.has('dark'), 'dark 类应被 classList.remove 掉').toBe(false)

    // 对照：reduceMotion 显式 on 时，data-motion 必须留着（证明上面的删除不是"总是删"）
    const kept = runInlineScript({
      stored: JSON.stringify({ theme: 'dark', reduceMotion: 'on' }),
      prefersDark: false,
      prefersReducedMotion: false,
      presetAttrs: { 'data-motion': 'reduce' },
      presetClasses: ['dark']
    })
    expect(kept.attrs['data-motion']).toBe('reduce')
    expect(kept.classes.has('dark')).toBe(true)
  })

  it('system 跟随系统偏好（含 reduce-motion）', () => {
    const { attrs } = runInlineScript({
      stored: JSON.stringify({ theme: 'system', accent: 'green', reduceMotion: 'system' }),
      prefersDark: false,
      prefersReducedMotion: true
    })
    expect(attrs['data-theme']).toBe('light')
    expect(attrs['data-motion']).toBe('reduce')
  })

  it('存档损坏 / 字段非法时逐字段回退默认，仍写属性且不抛', () => {
    for (const stored of ['not json', 'null', '123', '"str"', '[]', JSON.stringify({ theme: 42, accent: 'orange', reduceMotion: {}, layout: 'x' })]) {
      const { attrs } = runInlineScript({ stored, prefersDark: false, prefersReducedMotion: false })
      expect(attrs['data-theme'], `stored=${stored}`).toBe('light')
      expect(attrs['data-accent'], `stored=${stored}`).toBe('red')
      expect(attrs['data-density'], `stored=${stored}`).toBe('comfortable')
      expect(attrs['data-motion'], `stored=${stored}`).toBeUndefined()
    }
  })

  it('localStorage 不可用 / matchMedia 抛错时仍写默认属性且不抛', () => {
    const noStorage = runInlineScript({ storageThrows: true })
    expect(noStorage.attrs['data-theme']).toBe('light')
    expect(noStorage.attrs['data-accent']).toBe('red')

    const noMedia = runInlineScript({ matchMediaThrows: true, stored: JSON.stringify({ theme: 'system' }) })
    expect(noMedia.attrs['data-theme']).toBe('light')
  })

  it('连 documentElement 都拿不到时也不抛', () => {
    expect(() => runInlineScript({ noRoot: true })).not.toThrow()
  })
})
