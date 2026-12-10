import { describe, it, expect } from 'vitest'
import { highlight, snippet } from '../highlight'

describe('highlight', () => {
  it('转义 HTML 防止标题注入', () => {
    const html = highlight('<script>alert(1)</script>', '')
    expect(html).not.toContain('<script>')
    expect(html).toContain('&lt;script&gt;')
  })

  it('关键词（大小写不敏感）被包进 mark', () => {
    expect(highlight('TestUser', 'test')).toBe('<mark class="search-highlight">Test</mark>User')
  })

  it('正则特殊字符当普通字符处理', () => {
    expect(highlight('a.b', '.')).toBe('a<mark class="search-highlight">.</mark>b')
    expect(highlight('abc', 'a(')).toBe('abc')
  })

  it('空文本或无关关键词原样返回（仍转义）', () => {
    expect(highlight('', 'x')).toBe('')
    expect(highlight('abc', 'z')).toBe('abc')
  })
})

describe('snippet', () => {
  it('关键词在开头时只补尾部省略号', () => {
    const text = '测试视频的简介内容'.repeat(5)
    const part = snippet(text, '测试', 4)
    expect(part.startsWith('测试')).toBe(true)
    expect(part.endsWith('…')).toBe(true)
  })

  it('关键词在中间时两侧都补省略号', () => {
    const text = 'a'.repeat(60) + '关键词' + 'b'.repeat(60)
    const part = snippet(text, '关键词', 5)
    expect(part.startsWith('…')).toBe(true)
    expect(part.endsWith('…')).toBe(true)
    expect(part).toContain('关键词')
  })

  it('文本短于片段时原样返回，不加省略号', () => {
    expect(snippet('短简介关键词', '关键词', 30)).toBe('短简介关键词')
  })

  it('未命中或空参数返回空串', () => {
    expect(snippet('随便一段话', '不存在', 30)).toBe('')
    expect(snippet('', 'x')).toBe('')
    expect(snippet('abc', '')).toBe('')
  })

  it('大小写不敏感匹配', () => {
    expect(snippet('Hello World', 'hello', 30)).toBe('Hello World')
  })
})