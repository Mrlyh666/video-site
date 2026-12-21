/**
 * 第29章 Task 3：颜色闸门（themeGuard）。
 *
 * 只对 CONVERTED_FILES 里的文件断言；清单用例有两条：每个路径真实存在，以及
 * 完整性闸门——清单排序后必须等于 src 下全部 `.vue`（排除 `__tests__`）排序后，
 * 此后任何新增 `.vue` 不加入清单都会让闸门失败。
 * 新增已完成颜色变量化的 `.vue` 时，把路径（相对 frontend/src，用 `/` 分隔）追加到清单。
 *
 * 扫描范围（Ruling R4）：
 *   - `<style>` 块全文：任何十六进制颜色都要变量化，或在该行行尾标
 *     `theme-keep: <category>` 注释（块注释形式，见 THEME_KEEP_HINT）；合法 category 只有
 *     dark-region / brand / decor。
 *   - `<template>` 块里只认属性形式的颜色（fill / stroke / color / background 后面直接跟
 *     `="#hex"`）。JS 表达式里的字符串字面量（如 `v || '#ffffff'`）是数据值，不扫。
 *   - `<script>` 不扫（DanmakuLayer 的 props 默认色 `#ffffff` 就是数据值，R7）。
 *   - 标了 theme-keep 的行里若出现高频语义保留色，仍然失败（必须变量化）。
 *
 * 失败信息统一为 `文件:行号: 原文`，便于直接定位。
 */
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'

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

/** 已变量化的 .vue 清单；路径相对 frontend/src，统一用 `/` 分隔 */
export const CONVERTED_FILES = [
  'components/AppHeader.vue',
  'components/AppSidebar.vue',
  'components/AppBackground.vue',
  'components/AppLayout.vue',
  'components/VideoCard.vue',
  'components/DanmakuLayer.vue',
  'components/AdminLayout.vue',
  'views/Home.vue',
  'views/Collection.vue',
  'views/Search.vue',
  'views/Settings.vue',
  'views/Notifications.vue',
  'views/Upload.vue',
  'views/Login.vue',
  'views/Register.vue',
  'views/Messages.vue',
  'views/UserProfile.vue',
  'views/VideoPlayer.vue',
  'views/admin/AdminAuditRules.vue',
  'views/admin/AdminComments.vue',
  'views/admin/AdminDashboard.vue',
  'views/admin/AdminLogin.vue',
  'views/admin/AdminUsers.vue',
  'views/admin/AdminVideos.vue',
  'views/admin/AiSettings.vue',
  'App.vue'
]

const THEME_KEEP_CATEGORIES = ['dark-region', 'brand', 'decor']
const THEME_KEEP_HINT = `/* theme-keep: ${THEME_KEEP_CATEGORIES.join(' | ')} */`

/** src 下全部 `.vue`（排除 `__tests__`），相对 frontend/src、用 `/` 分隔；Task 5 的完整性断言也会用 */
export function collectVueFiles() {
  return readdirSync(SRC_DIR, { recursive: true })
    .map((rel) => rel.split(path.sep).join('/'))
    .filter((rel) => rel.endsWith('.vue') && !rel.split('/').includes('__tests__'))
    .sort()
}

/** 高频语义色：必须变量化，标 theme-keep 也不算数（大小写、三位简写归一后比较） */
const RESERVED_COLORS = new Set([
  '#0f0f0f', '#ffffff', '#fff', '#606060', '#909090', '#e5e5e5', '#f2f2f2',
  '#f9f9f9', '#f5f5f5', '#fafafa', '#ff0000', '#fb7299', '#00aeec', '#065fd4',
  '#3ea6ff', '#fff7e6', '#f0f5ff', '#fdecec', '#f0f9eb', '#fff1f0', '#ffccc7'
].map(canonicalHex))

/** 3/4 位简写展开成 6/8 位，并转小写；只用于比较，不改原文 */
function canonicalHex(hex) {
  const lower = hex.toLowerCase()
  if (lower.length === 4 || lower.length === 5) {
    return '#' + [...lower.slice(1)].map((ch) => ch + ch).join('')
  }
  return lower
}

function hexTokens(line) {
  return line.match(/#[0-9a-fA-F]{3,8}/g) || []
}

/** `<template>` 里只认属性形式的颜色（R4）；不认 JS 表达式里的字符串字面量 */
const TEMPLATE_COLOR_ATTR_RE = /(?:fill|stroke|color|background)\s*=\s*"#[0-9a-fA-F]{3,8}"/i
/** 行尾的 theme-keep 标注 */
const THEME_KEEP_AT_END_RE = /\/\*\s*theme-keep:\s*([a-z-]+)\s*\*\/\s*$/

/**
 * 抽出顶层 `<template>` 与 `<style>` 块（本仓的 SFC 顶层标签与闭合标签都在行首）。
 * 缩进的 `<template v-if>` 等嵌套标签在块内部，打开一个块后直接跳到行首的闭合标签才继续
 * 扫描，所以不会被嵌套标签截断；行号从 1 开始。
 */
function extractStyleAndTemplateBlocks(source) {
  const lines = source.split(/\r?\n/)
  const blocks = []
  for (let i = 0; i < lines.length; i++) {
    const open = /^<(template|style)\b[^>]*>/.exec(lines[i])
    if (!open) continue
    const tag = open[1]
    const closeRe = new RegExp('^</' + tag + '\\s*>')
    let end = i + 1
    while (end < lines.length && !closeRe.test(lines[end])) end++
    if (end >= lines.length) throw new Error(`未闭合的 <${tag}>（第 ${i + 1} 行开始）`)
    blocks.push({ type: tag, firstLine: i + 2, lines: lines.slice(i + 1, end) })
    i = end
  }
  return blocks
}

/**
 * 扫描一份 `.vue` 原文，返回违规列表。
 * 每条违规：{ line: 行号, text: 该行原文（trim 后）, reason: 原因 }。
 */
function findHexViolations(source) {
  const violations = []
  for (const block of extractStyleAndTemplateBlocks(source)) {
    block.lines.forEach((rawLine, index) => {
      const inScope = block.type === 'style'
        ? /#[0-9a-fA-F]{3,8}/.test(rawLine)
        : TEMPLATE_COLOR_ATTR_RE.test(rawLine)
      if (!inScope) return

      const lineNo = block.firstLine + index
      const text = rawLine.trim()
      const keep = THEME_KEEP_AT_END_RE.exec(rawLine.trimEnd())
      if (!keep) {
        violations.push({
          line: lineNo,
          text,
          reason: rawLine.includes('theme-keep')
            ? `theme-keep 标注必须位于行尾（格式 ${THEME_KEEP_HINT}）`
            : `十六进制颜色未变量化（确需保留时在行尾标 ${THEME_KEEP_HINT}）`
        })
        return
      }

      const reasons = []
      if (!THEME_KEEP_CATEGORIES.includes(keep[1])) {
        reasons.push(`非法 theme-keep 类别 "${keep[1]}"（只允许 ${THEME_KEEP_CATEGORIES.join(' / ')}）`)
      }
      const reserved = [...new Set(hexTokens(rawLine).map(canonicalHex))]
        .filter((hex) => RESERVED_COLORS.has(hex))
      if (reserved.length) {
        reasons.push(`高频语义色 ${reserved.join(', ')} 必须变量化，不能标 theme-keep`)
      }
      if (reasons.length) {
        violations.push({ line: lineNo, text, reason: reasons.join('；') })
      }
    })
  }
  return violations
}

/** 统一输出 `文件:行号: 原文`，后面附上原因 */
function formatViolations(displayPath, violations) {
  return violations.map((v) => `${displayPath}:${v.line}: ${v.text}  // ${v.reason}`)
}

describe('themeGuard 颜色闸门', () => {
  it('CONVERTED_FILES 里的每个路径都真实存在', () => {
    const allVueFiles = new Set(collectVueFiles())
    const missing = CONVERTED_FILES.filter((rel) => !allVueFiles.has(rel))
    expect(missing, '清单里路径相对 frontend/src，用 / 分隔').toEqual([])
  })

  it('CONVERTED_FILES 排序后等于 src 下全部 .vue（完整性闸门：新增 .vue 必须加入清单）', () => {
    expect([...CONVERTED_FILES].sort()).toEqual(collectVueFiles())
  })

  const allVueFiles = new Set(collectVueFiles())
  for (const rel of CONVERTED_FILES) {
    it(`${rel} 不含未变量化的十六进制颜色`, () => {
      expect(allVueFiles.has(rel), `${rel} 不存在`).toBe(true)
      const abs = path.join(SRC_DIR, ...rel.split('/'))
      const displayPath = `src/${rel}`
      const violations = findHexViolations(readFileSync(abs, 'utf8'))
      expect(formatViolations(displayPath, violations)).toEqual([])
    })
  }
})

describe('themeGuard 扫描规则', () => {
  const scan = (source) => formatViolations('demo.vue', findHexViolations(source))

  it('<style> 块里未标注的十六进制失败，并打印 文件:行号: 原文', () => {
    const source = [
      '<template>',
      '  <div />',
      '</template>',
      '<style scoped>',
      '.a {',
      '  color: #123456;',
      '}',
      '</style>'
    ].join('\n')
    const out = scan(source)
    expect(out).toHaveLength(1)
    expect(out[0]).toContain('demo.vue:6: color: #123456;')
    expect(out[0]).toContain('未变量化')
  })

  it('三种合法 theme-keep 类别（写在行尾）可以通过', () => {
    const source = [
      '<style scoped>',
      '.a {',
      '  color: #123456; /* theme-keep: decor */',
      '}',
      '.b {',
      '  color: #abcdef; /* theme-keep: brand */',
      '}',
      '.c {',
      '  color: #654321; /* theme-keep: dark-region */',
      '}',
      '</style>'
    ].join('\n')
    expect(scan(source)).toEqual([])
  })

  it('非法 theme-keep 类别失败', () => {
    const out = scan('<style>\n.a {\n  color: #123456; /* theme-keep: whatever */\n}\n</style>')
    expect(out).toHaveLength(1)
    expect(out[0]).toContain('demo.vue:3: color: #123456; /* theme-keep: whatever */')
    expect(out[0]).toContain('非法 theme-keep 类别 "whatever"')
  })

  it('theme-keep 行里的保留色照样失败（大小写与三位简写归一）', () => {
    const out = scan([
      '<style>',
      '.a { color: #606060; /* theme-keep: brand */',
      '.b { color: #FFF; /* theme-keep: decor */',
      '.c { border-color: #e5e5e5; /* theme-keep: dark-region */',
      '</style>'
    ].join('\n'))
    expect(out).toHaveLength(3)
    expect(out[0]).toContain('#606060')
    expect(out[1]).toContain('#ffffff')
    expect(out[2]).toContain('#e5e5e5')
    for (const line of out) expect(line).toContain('必须变量化')
  })

  it('theme-keep 不在行尾不算标注', () => {
    const out = scan('<style>\n.a { color: #123456; /* theme-keep: decor */ opacity: 1; }\n</style>')
    expect(out).toHaveLength(1)
    expect(out[0]).toContain('theme-keep 标注必须位于行尾')
  })

  it('<template> 只拦属性形式的颜色；JS 表达式与 <script> 不扫；嵌套 template 不截断扫描', () => {
    const source = [
      '<template>',
      '  <svg>',
      '    <rect fill="#FF0000" />',
      '    <path :style="{ color: \'#ffffff\' }" />',
      '  </svg>',
      '  <div :title="ok ? \'#fff\' : \'#000\'" />',
      '  <template v-if="ok">',
      '    <span :style="{ background: \'#f2f2f2\' }" />',
      '  </template>',
      '</template>',
      '<script setup>',
      "const color = '#ffffff'",
      '</script>',
      '<style scoped>',
      '.after { color: #123456; }',
      '</style>'
    ].join('\n')
    const out = scan(source)
    expect(out).toHaveLength(2)
    expect(out[0]).toContain('demo.vue:3: <rect fill="#FF0000" />')
    expect(out[0]).toContain('未变量化')
    expect(out[1]).toContain('demo.vue:15: .after { color: #123456; }')
  })
})
