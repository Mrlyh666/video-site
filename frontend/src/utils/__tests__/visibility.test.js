import { describe, it, expect } from 'vitest'
import { flipToPublicDisabledReason, cardStatusTags, uploadSuccessMessage } from '../visibility'

describe('flipToPublicDisabledReason', () => {
  it('审核通过且未下架：可转公开（空串）', () => {
    expect(flipToPublicDisabledReason({ reviewStatus: 'APPROVED', isHidden: 0 })).toBe('')
  })
  it('待审核：提示审核通过后才能公开', () => {
    expect(flipToPublicDisabledReason({ reviewStatus: 'PENDING', isHidden: 0 })).toBe('审核通过后才能公开')
  })
  it('已驳回：提示审核通过后才能公开', () => {
    expect(flipToPublicDisabledReason({ reviewStatus: 'REJECTED', isHidden: 0 })).toBe('审核通过后才能公开')
  })
  it('已下架优先于审核状态：提示已下架视频不能公开', () => {
    expect(flipToPublicDisabledReason({ reviewStatus: 'APPROVED', isHidden: 1 })).toBe('已下架视频不能公开')
    expect(flipToPublicDisabledReason({ reviewStatus: 'PENDING', isHidden: 1 })).toBe('已下架视频不能公开')
  })
  it('空视频返回空串', () => {
    expect(flipToPublicDisabledReason(null)).toBe('')
    expect(flipToPublicDisabledReason(undefined)).toBe('')
  })
})

describe('cardStatusTags', () => {
  it('空视频返回空数组', () => {
    expect(cardStatusTags(null)).toEqual([])
  })
  it('公开且审核通过：无角标', () => {
    expect(cardStatusTags({ reviewStatus: 'APPROVED', isHidden: 0, visibility: 'PUBLIC' })).toEqual([])
  })
  it('映射审核中/已驳回/已下架', () => {
    expect(cardStatusTags({ reviewStatus: 'PENDING', isHidden: 0, visibility: 'PUBLIC' }))
      .toEqual([{ key: 'pending', text: '审核中' }])
    expect(cardStatusTags({ reviewStatus: 'REJECTED', isHidden: 0, visibility: 'PUBLIC' }))
      .toEqual([{ key: 'rejected', text: '已驳回' }])
    expect(cardStatusTags({ reviewStatus: 'APPROVED', isHidden: 1, visibility: 'PUBLIC' }))
      .toEqual([{ key: 'hidden', text: '已下架' }])
  })
  it('下架优先于审核中/已驳回', () => {
    expect(cardStatusTags({ reviewStatus: 'PENDING', isHidden: 1, visibility: 'PUBLIC' }))
      .toEqual([{ key: 'hidden', text: '已下架' }])
  })
  it('私密徽标与审核徽标可同时出现', () => {
    expect(cardStatusTags({ reviewStatus: 'APPROVED', isHidden: 0, visibility: 'PRIVATE' }))
      .toEqual([{ key: 'private', text: '私密' }])
    expect(cardStatusTags({ reviewStatus: 'PENDING', isHidden: 0, visibility: 'PRIVATE' }))
      .toEqual([{ key: 'pending', text: '审核中' }, { key: 'private', text: '私密' }])
    expect(cardStatusTags({ reviewStatus: 'PENDING', isHidden: 1, visibility: 'PRIVATE' }))
      .toEqual([{ key: 'hidden', text: '已下架' }, { key: 'private', text: '私密' }])
  })
})

describe('uploadSuccessMessage', () => {
  it('公开：提示提交审核后公开', () => {
    expect(uploadSuccessMessage('PUBLIC', 2)).toBe('全部 2 个视频已提交审核，通过后才会公开')
  })
  it('私密：提示已上传（私密）与主页转公开', () => {
    expect(uploadSuccessMessage('PRIVATE', 3)).toBe('已上传（私密）3 个视频，审核通过后可在主页转公开')
  })
})
