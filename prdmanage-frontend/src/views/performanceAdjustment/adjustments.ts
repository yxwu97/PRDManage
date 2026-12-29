import type { AdjustmentLocator, Indicator, ReviewAdjustmentRow, ReviewAdjustments, AdjustmentValue } from '../../api/monthlyReview'

export const adjustmentTypes: Record<Indicator, string> = {
  SUPPORT: '技术支持', RD: '研发任务', STANDARD: '研发规范', TRAINING: '培训体系',
  CUSTOMER: '客户满意度', MANAGEMENT: '人员管理', PROPOSAL: '合理化建议',
}
export const adjustmentStates = { ORIGINAL: '按规则', ADJUSTED: '已核定', MANUAL: '人工登记' }

export function isDeduction(type: string) {
  return type === 'SUPPORT' || type === 'RD'
}

export function deduction(amount?: number | null) {
  return amount == null ? '—' : '扣 ' + amount + ' 分'
}

export function points(value?: number | null) {
  return value == null ? '—' : (value > 0 ? '+' : '') + value + ' 分'
}

export function difference(before?: number | null, after?: number | null) {
  return before == null || after == null ? '—' : points(Number((after - before).toFixed(2)))
}

export function valueLabel(value?: AdjustmentValue | null) {
  if (!value?.present) return '—'
  if (value.kind === 'ZERO') return '已核实零次'
  if (value.scoringMode === 'RECORD_ONLY') return '登记 ' + value.quantity + ' 次'
  return value.effectiveDeduction != null ? deduction(value.effectiveDeduction) : points(value.signedPoints)
}

export function locatorOf(row: ReviewAdjustmentRow): AdjustmentLocator {
  if (row.inputId) return { inputId: row.inputId }
  if (row.eventKey) return { eventKey: row.eventKey }
  throw new Error('未取得该记录的查询标识，请刷新清单。')
}

export function rowIdentity(row: ReviewAdjustmentRow) {
  return JSON.stringify([row.userId, row.indicator, row.sourceType, row.sourceKey, row.eventKey])
}

export function emptyText(list?: ReviewAdjustments) {
  if (!list) return ''
  if (list.availability === 'NOT_STARTED') return '考核月尚未开始'
  if (list.availability === 'NOT_CALCULATED') return list.live || list.roleRefreshPending ? '等待首版成绩' : '该月尚未核算，请先按月核算'
  if (list.emptyReason === 'MISSING_ROLE') return '尚未分配绩效角色，禁止新增'
  if (list.emptyReason === 'EMPTY_ROSTER') return '本月无应考人员'
  if (list.emptyReason === 'NO_VISIBLE_DEDUCTIONS') return '当前可见范围内无扣分记录'
  return '没有符合条件的记录'
}
