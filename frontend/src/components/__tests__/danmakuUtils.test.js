import { describe, it, expect } from 'vitest'
import {
  computeScrollTravel,
  computeAnimationDuration,
  computeDisplayDuration,
  pickRow,
  normalizeColor
} from '../danmakuUtils'

describe('danmakuUtils 弹幕渲染纯函数', () => {
  describe('computeScrollTravel 滚动行进距离', () => {
    it('正常情况：容器宽度 + 弹幕宽度', () => {
      expect(computeScrollTravel(800, 120)).toBe(920)
    })

    it('弹幕比容器宽时仍返回两者之和', () => {
      expect(computeScrollTravel(400, 800)).toBe(1200)
    })

    it('零宽度不产生负值', () => {
      expect(computeScrollTravel(0, 0)).toBe(0)
    })

    it('负值被钳制为 0', () => {
      expect(computeScrollTravel(-100, 50)).toBe(50)
    })
  })

  describe('computeAnimationDuration 滚动动画时长', () => {
    it('短文本基础时长 7.1s（2字符 → 7 + 2/20）', () => {
      expect(computeAnimationDuration('你好', 1)).toBeCloseTo(7.1, 5)
    })

    it('长文本时长递增，上限 10s', () => {
      const long = 'a'.repeat(200)
      expect(computeAnimationDuration(long, 1)).toBeCloseTo(10, 5)
    })

    it('速度倍率加快：speed=2 时时长减半', () => {
      expect(computeAnimationDuration('你好', 2)).toBeCloseTo(3.55, 5)
    })

    it('速度倍率极小值不产生无限时长', () => {
      expect(computeAnimationDuration('你好', 0.1)).toBeCloseTo(71, 5)
    })
  })

  describe('computeDisplayDuration 弹幕展示总时长', () => {
    it('滚动弹幕 = 动画时长 + 1s 缓冲', () => {
      expect(computeDisplayDuration('你好', 1, 'scroll')).toBeCloseTo(8.1, 5)
    })

    it('顶部弹幕 4s，受速度倍率影响', () => {
      expect(computeDisplayDuration('你好', 1, 'top')).toBeCloseTo(4, 5)
      expect(computeDisplayDuration('你好', 2, 'top')).toBeCloseTo(2, 5)
    })

    it('底部弹幕同顶部', () => {
      expect(computeDisplayDuration('你好', 1, 'bottom')).toBeCloseTo(4, 5)
    })
  })

  describe('pickRow 选行', () => {
    it('空占用时选第 0 行', () => {
      expect(pickRow([], 5)).toBe(0)
    })

    it('选择弹幕最少的行', () => {
      // 第 2 行只有 1 条，其余 3 条
      expect(pickRow([3, 3, 1, 3, 3], 5)).toBe(2)
    })

    it('密度为 1 时始终返回 0', () => {
      expect(pickRow([5, 5, 5], 1)).toBe(0)
    })

    it('密度小于 1 时钳制为 1 行', () => {
      expect(pickRow([], 0)).toBe(0)
    })

    it('密度大于实际占用数组长度时不越界', () => {
      expect(pickRow([1, 2], 10)).toBe(0)
    })
  })

  describe('normalizeColor 颜色校验', () => {
    it('合法十六进制原样返回', () => {
      expect(normalizeColor('#ff0000')).toBe('#ff0000')
      expect(normalizeColor('#ABC')).toBe('#ABC')
    })

    it('非法颜色返回默认白色', () => {
      expect(normalizeColor('red')).toBe('#ffffff')
      expect(normalizeColor('')).toBe('#ffffff')
      expect(normalizeColor(null)).toBe('#ffffff')
    })
  })
})
