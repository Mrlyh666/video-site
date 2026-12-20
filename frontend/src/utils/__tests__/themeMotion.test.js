/**
 * 第29章 Task 8：减少动效（弹幕豁免）。
 *
 * 与 themeGuard / themeContract 同款的"读 theme.css 原文"风格，断言：
 *   - 存在 html[data-motion="reduce"] 规则块，块内含 animation-duration /
 *     animation-iteration-count / transition-duration。
 *   - Review Focus 3：弹幕豁免必须是"从匹配集合里排除"——选择器带
 *     :not(.danmaku-layer) 与 :not(.danmaku-layer *)，而不是"之后再写一条
 *     更高特异度的覆盖"。原因：DanmakuLayer.vue 的 itemStyle() 把每条弹幕的
 *     时长写进内联 animationDuration，内联值无法从样式表恢复（revert /
 *     revert-layer 回到的是 UA/用户层，不是内联）；只有让规则根本不匹配
 *     弹幕元素，内联时长才继续生效，弹幕在减少动效开启时仍然滚动。
 *   - 块内不得出现裸 * { 形式的无排除选择器（防止回退成全局压制）。
 *   - .danmaku-layer 字样在文件中出现次数 ≥ 1（豁免规则确实存在）。
 */
import { existsSync, readFileSync } from 'node:fs'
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

const CSS_PATH = path.join(resolveFrontendDir(), 'src', 'styles', 'theme.css')
const css = readFileSync(CSS_PATH, 'utf-8')

/** 提取第一个 html[data-motion="reduce"] 规则块（从选择器到配对闭花括号），没有则返回 null */
function findReduceMotionBlock() {
  const start = css.indexOf('html[data-motion="reduce"]')
  if (start === -1) return null
  const openBrace = css.indexOf('{', start)
  if (openBrace === -1) return null
  const closeBrace = css.indexOf('}', openBrace)
  if (closeBrace === -1) return null
  return css.slice(start, closeBrace + 1)
}

const block = findReduceMotionBlock()
const selectorText = block ? block.slice(0, block.indexOf('{')) : ''
const bodyText = block ? block.slice(block.indexOf('{') + 1, block.lastIndexOf('}')) : ''

describe('theme.css 减少动效规则块（html[data-motion="reduce"]）', () => {
  it('存在 html[data-motion="reduce"] 规则块', () => {
    expect(block, 'theme.css 里必须存在 html[data-motion="reduce"] 规则块').not.toBeNull()
  })

  it('块内出现 animation-duration / animation-iteration-count / transition-duration', () => {
    expect(block).toContain('animation-duration')
    expect(block).toContain('animation-iteration-count')
    expect(block).toContain('transition-duration')
  })

  it('Review Focus 3：选择器里出现 :not(.danmaku-layer) 与 :not(.danmaku-layer *)，弹幕被排除在匹配集合之外', () => {
    expect(selectorText).toContain(':not(.danmaku-layer)')
    expect(selectorText).toContain(':not(.danmaku-layer *)')
  })

  it('块内不得出现作用于 .danmaku-layer 的 !important 覆盖规则（豁免靠 :not 不靠覆盖）', () => {
    // 选择器里每一处 .danmaku-layer 都必须长在 :not( 里（:not(.danmaku-layer)
    // 与 :not(.danmaku-layer *) 两种形态都满足）；规则体里不允许出现
    // .danmaku-layer——出现即说明走了"覆盖"而不是"排除"。
    const occurrences = [...selectorText.matchAll(/\.danmaku-layer/g)]
    expect(occurrences.length, '选择器里必须出现 .danmaku-layer（豁免）').toBeGreaterThan(0)
    for (const occurrence of occurrences) {
      const before = selectorText.slice(Math.max(0, occurrence.index - 5), occurrence.index)
      expect(before, `选择器里的 .danmaku-layer 必须位于 :not( 内，实际前缀：${before}`).toBe(':not(')
    }
    expect(bodyText).not.toContain('.danmaku-layer')
  })

  it('块内不得出现裸 * { 形式的无排除选择器（防止回退成全局压制）', () => {
    const selectors = selectorText.split(',').map((s) => s.trim()).filter(Boolean)
    expect(selectors.length).toBeGreaterThan(0)
    for (const selector of selectors) {
      // 逗号分隔的每个选择器都必须带 :not(.danmaku-layer) 排除；
      // 裸 * 或 html[data-motion="reduce"] * 这类无排除选择器即视为回退成全局压制。
      expect(selector).toContain(':not(.danmaku-layer)')
    }
  })

  it('.danmaku-layer 字样在 theme.css 中出现次数 ≥ 1（豁免规则确实存在）', () => {
    expect((css.match(/\.danmaku-layer/g) || []).length).toBeGreaterThanOrEqual(1)
  })
})
