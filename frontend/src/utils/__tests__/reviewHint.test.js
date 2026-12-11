import { describe, it, expect } from 'vitest'
import { hintTag, isAnalyzing, parseHint } from '../reviewHint'

describe('hintTag', () => {
  it('降级提示显示灰色「不可用」，但 in-flight 显示「分析中」', () => {
    expect(hintTag({ degraded: true, degradedReason: 'ai-unavailable' })).toEqual({ type: 'info', label: '不可用' })
    expect(hintTag({ degraded: true, degradedReason: 'bad-json' })).toEqual({ type: 'info', label: '不可用' })
    expect(hintTag({ degraded: true, degradedReason: 'in-flight' })).toEqual({ type: 'info', label: '分析中' })
  })

  it('riskLevel=high / medium 都显示「重点看」，高危用红色、中危用橙色', () => {
    expect(hintTag({ degraded: false, riskLevel: 'high' })).toEqual({ type: 'danger', label: '重点看' })
    expect(hintTag({ degraded: false, riskLevel: 'medium' })).toEqual({ type: 'warning', label: '重点看' })
  })

  it('riskLevel=low 显示绿色「建议通过」', () => {
    expect(hintTag({ degraded: false, riskLevel: 'low' })).toEqual({ type: 'success', label: '建议通过' })
  })

  it('没有提示且不在分析中 → 灰色「—」', () => {
    expect(hintTag(null)).toEqual({ type: 'info', label: '—' })
    expect(hintTag(null, false)).toEqual({ type: 'info', label: '—' })
  })

  it('没有提示但仍在分析中 → 灰色「分析中」', () => {
    expect(hintTag(null, true)).toEqual({ type: 'info', label: '分析中' })
  })
})

describe('isAnalyzing', () => {
  const now = new Date('2026-12-12T10:00:00').getTime()
  const fresh = new Date(now - 30 * 1000).toISOString()
  const stale = new Date(now - 5 * 60 * 1000).toISOString()

  it('待审核、无提示、updatedAt 在 2 分钟内 → 显示「分析中」', () => {
    const video = { reviewStatus: 'PENDING', reviewHint: null, updatedAt: fresh }
    expect(isAnalyzing(video, now)).toBe(true)
    // 列表列的组合方式：hintTag(解析后的 hint, 是否分析中)
    expect(hintTag(parseHint(video.reviewHint), isAnalyzing(video, now))).toEqual({ type: 'info', label: '分析中' })
  })

  it('超过 2 分钟、非待审核、已有提示 → 都不算分析中', () => {
    expect(isAnalyzing({ reviewStatus: 'PENDING', reviewHint: null, updatedAt: stale }, now)).toBe(false)
    expect(isAnalyzing({ reviewStatus: 'APPROVED', reviewHint: null, updatedAt: fresh }, now)).toBe(false)
    expect(isAnalyzing({ reviewStatus: 'PENDING', reviewHint: '{"riskLevel":"low"}', updatedAt: fresh }, now)).toBe(false)
    expect(isAnalyzing(null, now)).toBe(false)
  })
})

describe('parseHint', () => {
  it('解析后端存的 JSON 字符串，坏数据返回 null', () => {
    const raw = JSON.stringify({
      riskLevel: 'high',
      suggestion: '人工重点看',
      reasons: ['标题与内容不符'],
      ruleRefs: [{ ruleId: 3, title: '标题党', similarity: 0.72 }],
      degraded: false
    })
    expect(parseHint(raw)).toMatchObject({ riskLevel: 'high', reasons: ['标题与内容不符'] })
    // 已经是对象时原样返回（重新分析接口直接返回对象）
    expect(parseHint({ riskLevel: 'low' })).toEqual({ riskLevel: 'low' })
    // 空值 / 非法 JSON 一律 null，页面按「暂无提示」处理
    expect(parseHint(null)).toBeNull()
    expect(parseHint('')).toBeNull()
    expect(parseHint('not-json')).toBeNull()
    expect(parseHint('"just a string"')).toBeNull()
  })
})
