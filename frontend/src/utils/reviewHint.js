/**
 * AI 审核提示的展示规则（第二十六章：AI 审核辅助）。
 *
 * 后端把 {@code videos.review_hint} 存成 JSON 字符串（契约见 {@code AiAuditService.AuditHint}）：
 * `{ riskLevel, suggestion, reasons[], ruleRefs[], contentHash, rulesVersion, model, at,
 *    elapsedMs, degraded, degradedReason }`。
 * 列表列与详情弹窗都走这里，保证「风险等级 → tag / 文案」只维护一份。
 */

/** 待审核视频超过这个时间仍没有提示，就不再显示「分析中」（对应设计 §5.4）。 */
export const ANALYZING_WINDOW_MS = 2 * 60 * 1000

/**
 * 把后端存的 review_hint 解析成对象。
 * 兼容三种入参：JSON 字符串、已经是对象（重新分析接口直接返回对象）、空值。
 *
 * @param {string|object|null|undefined} json
 * @returns {object|null} 解析失败一律 null，页面按「暂无提示」处理
 */
export function parseHint(json) {
  if (!json) return null
  if (typeof json === 'object') return json
  try {
    const parsed = JSON.parse(json)
    return parsed && typeof parsed === 'object' ? parsed : null
  } catch {
    return null
  }
}

/**
 * 风险等级 → Element Plus tag 属性。
 *
 * @param {object|null} hint 已经 parseHint 过的提示对象
 * @param {boolean} [analyzing] 无提示但仍在分析窗口内（由 {@link isAnalyzing} 计算）
 * @returns {{type: 'success'|'warning'|'danger'|'info', label: string}}
 */
export function hintTag(hint, analyzing = false) {
  if (analyzing) return { type: 'info', label: '分析中' }
  if (!hint) return { type: 'info', label: '—' }
  if (hint.degraded) {
    // in-flight 只是还没等到结果（重新分析撞上同一视频正在判定），不能写成「不可用」
    if (hint.degradedReason === 'in-flight') return { type: 'info', label: '分析中' }
    return { type: 'info', label: '不可用' }
  }
  if (hint.riskLevel === 'high') return { type: 'danger', label: '重点看' }
  if (hint.riskLevel === 'medium') return { type: 'warning', label: '重点看' }
  if (hint.riskLevel === 'low') return { type: 'success', label: '建议通过' }
  return { type: 'info', label: '—' }
}

/**
 * 视频是否正处于「已进入待审核、AI 还没写回提示」的分析窗口中。
 * 只对 PENDING 且 review_hint 为空、且 updatedAt 距今不超过 2 分钟的视频成立。
 *
 * @param {object|null} video 管理端列表行（需要 reviewStatus / reviewHint / updatedAt）
 * @param {number} [nowMs] 当前时间戳（测试注入用）
 * @returns {boolean}
 */
export function isAnalyzing(video, nowMs = Date.now()) {
  if (!video) return false
  if (video.reviewStatus !== 'PENDING') return false
  if (parseHint(video.reviewHint)) return false
  const ts = video.updatedAt || video.createdAt
  if (!ts) return false
  const at = new Date(ts).getTime()
  if (Number.isNaN(at)) return false
  return nowMs - at <= ANALYZING_WINDOW_MS
}
