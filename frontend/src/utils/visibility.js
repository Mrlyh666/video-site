// ch29：私密视频可见性的纯逻辑（文案映射与前置条件），供 Upload / UserProfile / VideoPlayer / VideoCard 复用

/**
 * 转公开的前置条件，与后端 flipVisibility 的校验保持一致：审核通过且未下架。
 * 返回空串表示可转公开；否则返回置灰提示文案（与后端业务错误文案一致）。
 */
export function flipToPublicDisabledReason(video) {
  if (!video) return ''
  if (video.isHidden === 1) return '已下架视频不能公开'
  if (video.reviewStatus !== 'APPROVED') return '审核通过后才能公开'
  return ''
}

/**
 * VideoCard 角标映射：审核/上下架状态 + 私密徽标（可同时出现）。
 * 下架优先于审核中/已驳回（同一时间只展示一个审核类徽标）。
 * 返回 [{ key, text }]，key 用于 status-{key} 样式类。
 */
export function cardStatusTags(video) {
  if (!video) return []
  const tags = []
  if (video.isHidden === 1) tags.push({ key: 'hidden', text: '已下架' })
  else if (video.reviewStatus === 'PENDING') tags.push({ key: 'pending', text: '审核中' })
  else if (video.reviewStatus === 'REJECTED') tags.push({ key: 'rejected', text: '已驳回' })
  if (video.visibility === 'PRIVATE') tags.push({ key: 'private', text: '私密' })
  return tags
}

/**
 * 上传成功提示文案（按可见性区分）。
 */
export function uploadSuccessMessage(visibility, count) {
  return visibility === 'PRIVATE'
    ? `已上传（私密）${count} 个视频，审核通过后可在主页转公开`
    : `全部 ${count} 个视频已提交审核，通过后才会公开`
}
