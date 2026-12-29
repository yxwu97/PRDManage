import type { EventContent, Indicator, ReviewEvent } from '../../../api/monthlyReview'

export const eventKinds: Partial<Record<Indicator, Record<string, string>>> = {
  STANDARD: { VIOLATION: '规范违规' },
  TRAINING: { PLANNED: '按计划完成', EXTRA: '超额培训', MISSED: '未完成培训' },
  CUSTOMER: { GENERAL: '一般投诉', SERIOUS: '严重投诉', MAJOR: '重大投诉', PRAISE: '终端客户正式书面表扬' },
  MANAGEMENT: { VIOLATION: '未按制度执行' },
  PROPOSAL: { PROPOSAL: '合理化建议及提案' },
}
const eventHints: Partial<Record<Indicator, string>> = {
  STANDARD: '每次违规扣 3 分。',
  TRAINING: '按计划完成计 0 分，超额培训每次加 2 分，未完成每次扣 5 分。',
  CUSTOMER: '一般、严重、重大投诉分别扣 1、2、5 分。终端客户正式书面表扬每次认定 2 至 5 分。',
  MANAGEMENT: '仅适用于组长，每次未按制度执行扣 2 分。',
  PROPOSAL: '同一员工每月仅登记一笔，认定 0 至 5 分，0 分仍保留事项。',
}
export function eventHint(indicator: Indicator, ruleVersion?: string | null) {
  if (ruleVersion === '3') {
    if (indicator === 'PROPOSAL') return '每笔提案单独认定 0 至 5 分，保留每笔原分，当月合计最高计 5 分。'
    if (indicator === 'STANDARD') return '从第一次违规起，每次扣 3 分，扣完为止。'
    if (indicator === 'CUSTOMER') return '内外部投诉按一般、严重、重大分别扣 1、2、5 分。终端客户书面表扬每项加 2 至 5 分，须填写原因，附件可选。'
  }
  return eventHints[indicator]
}

export function blankEvent(indicator: Indicator, provider: string, eventKey = ''): ReviewEvent {
  return { eventKey, kind: Object.keys(eventKinds[indicator] ?? {})[0], quantity: 1, recognizedPoints: null,
    evidenceRef: '', provider, description: '' }
}
export function eventContent(event: ReviewEvent): EventContent {
  const { kind, quantity, recognizedPoints, provider, evidenceRef } = event
  return { kind, quantity, recognizedPoints, provider: provider.trim(), evidenceRef: evidenceRef.trim() }
}

export function eventChanged(event: ReviewEvent, original?: ReviewEvent) {
  return !original || original.kind !== event.kind || original.quantity !== event.quantity ||
    original.recognizedPoints !== event.recognizedPoints || original.provider !== event.provider.trim() ||
    original.evidenceRef !== event.evidenceRef.trim() || (original.description ?? '') !== (event.description?.trim() ?? '')
}

export function eventIssue(event: ReviewEvent, original?: ReviewEvent) {
  const { provider, evidenceRef, quantity, kind, recognizedPoints } = eventContent(event)
  if (!provider || !evidenceRef) return '请填写提供部门和依据编号'
  if (provider.length > 100 && provider !== original?.provider) return '新增或修改的提供部门不能超过 100 字'
  if (evidenceRef.length > 200 && evidenceRef !== original?.evidenceRef) return '新增或修改的依据编号不能超过 200 字'
  if (!Number.isInteger(quantity) || quantity <= 0 || quantity > 2147483647) return '次数须为有效的正整数'
  if (kind === 'PRAISE' || kind === 'PROPOSAL') {
    const min = kind === 'PRAISE' ? 2 : 0
    if (quantity !== 1) return '表扬和提案须逐项登记'
    if (typeof recognizedPoints !== 'number' || recognizedPoints < min || recognizedPoints > 5 ||
        Number(recognizedPoints.toFixed(2)) !== recognizedPoints) return '认定分值须为 ' + min + ' 至 5 分，最多两位小数'
  }
  if (eventChanged(event, original) && !event.description?.trim())
    return kind === 'PRAISE' ? '请填写表扬加分原因' : '请填写新增或修改事项的说明'
  return ''
}

export function noEventsText(indicator: Indicator, score: number | null, zero: boolean) {
  if (zero) return '已核实为零次'
  if (score == null) return '尚未核实'
  return indicator === 'PROPOSAL' ? '未登记提案，默认计 0 分' : '未登记调整事件，默认计基础分'
}
