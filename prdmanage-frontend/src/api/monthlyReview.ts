import { ApiError, request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { Page } from './system'

export const roleNames = {
  SUPPORT_MEMBER: '支持组员', SUPPORT_LEAD: '支持组长', RD_MEMBER: '研发组员', RD_LEAD: '研发组长',
}
export const indicators = {
  SUPPORT: '技术支持', RD: '产品研发', STANDARD: '规范', TRAINING: '培训',
  MANAGEMENT: '人员管理', CUSTOMER: '客户评价', PROPOSAL: '提案',
}
export type RoleCode = keyof typeof roleNames
export type Indicator = keyof typeof indicators
export type FeedbackField = 'rating' | 'feedback' | 'selfConfirmation' | 'approval'
export type Feedback = Partial<Record<FeedbackField, string | null>>
export type ReviewPermission = 'CALCULATE' | 'EVENT' | 'RATING' | 'FEEDBACK' | 'SELF_CONFIRMATION' | 'APPROVAL' | 'FREEZE'
export type Revision = EntityVersion | null
export type Visibility = 'FULL' | 'LIMITED'

export type ManualIndicator = Exclude<Indicator, 'RD' | 'SUPPORT'>
export type AdjustmentOperation = 'SET' | 'RESTORE' | 'ADD' | 'EDIT' | 'REMOVE'
export type AdjustmentActions = Partial<Record<Indicator, AdjustmentOperation[]>>
export type AdjustmentChoice = Pick<AdjustmentPerson, 'userId' | 'displayName' | 'userNo'>
  & Partial<Pick<AdjustmentPerson, 'roleCode' | 'actions' | 'disabledReason'>>
export interface AdjustmentPerson extends MemberChange {
  displayName: string
  userNo: string
  actions: AdjustmentActions
  disabledReason: string | null
}
type ScoringMode = 'RECORD_ONLY' | 'SCORED'
export interface AdjustmentEditorContext extends Omit<AdjustmentPerson, 'actions'>, AdjustmentTarget {
  actions: AdjustmentOperation[]
  periodVersion: EntityVersion
  scoringMode: ScoringMode
  provider: string | null
  confirmedZero: boolean
  eventCount: number
}
export interface AdjustmentSearch {
  userId?: EntityId
  indicator?: Indicator
  q?: string
  pageNum: number
  pageSize: number
}
interface AdjustmentTask {
  inputId: EntityId
  sourceType: string
  sourceKey: string
  overdueDays: number
  originalDeduction: number
  fixedDeduction: number | null
  effectiveDeduction: number
}
export interface ReviewAdjustmentRow extends Omit<AdjustmentPerson, 'actions'>, Partial<AdjustmentTask>, Partial<Omit<ReviewEvent, 'description'>> {
  month: string
  indicator: Indicator
  title?: string | null
  businessNo: string | null
  description: string | null
  retainedDescription?: string | null
  status: 'ORIGINAL' | 'ADJUSTED' | 'MANUAL'
  changedByName: string | null
  changedAt: string | null
  changeId: EntityId | null
  actions: AdjustmentOperation[]
  signedPoints: number | null
  scoringMode?: ScoringMode
  scoreDelta?: number | null
  totalDelta?: number | null
  previousSignedPoints: number | null
}
export interface ReviewLive {
  attemptSeq?: string
  state: 'WAITING' | 'RUNNING' | 'CURRENT' | 'FAILED' | 'BLOCKED'
  cutoffDate: string | null
  checkedAt: string | null
  publishedAt: string | null
  lastSuccessAt: string | null
  reasonCode: string | null
}
interface LiveResult {
  serverMonth: string
  live: ReviewLive | null
  roleRefreshPending?: boolean
}
export interface ReviewRefreshStatus extends LiveResult {
  month: string
  revision: Revision
  periodVersion: EntityVersion | null
  accessStamp: string
  previousAccessStamp?: string | null
}
export interface ReviewAdjustments extends LiveResult {
  accessStamp?: string | null
  month: string
  cutoffDate: string | null
  revision: Revision
  periodVersion: EntityVersion | null
  ruleVersion: string | null
  periodState: string | null
  availability: 'READY' | 'NOT_STARTED' | 'NOT_CALCULATED'
  emptyReason: 'NO_MATCH' | 'NO_VISIBLE_DEDUCTIONS' | 'MISSING_ROLE' | 'EMPTY_ROSTER' | null
  allowedCreates: ManualIndicator[]
  page: Page<ReviewAdjustmentRow>
}
export interface AdjustmentTarget {
  userId: EntityId
  indicator: Indicator
  revision: EntityVersion
}
export type AdjustmentLocator = { inputId: EntityId } | { eventKey: string }
  | { sourceType: string; sourceKey: string } | { changeId: EntityId }
export type AdjustmentHistoryLocator = AdjustmentLocator | { batchRevision: EntityVersion }
export interface AdjustmentValue extends Partial<AdjustmentTask>, Partial<ReviewEvent> {
  scoringMode?: ScoringMode
  present: boolean
  description?: string | null
  signedPoints?: number | null
  baselineScore?: number | null
  baselineTotal?: number | null
  bonus?: number | null
  deduction?: number | null
  score?: number | null
  total?: number | null
}
interface AdjustmentImpact {
  scoringMode?: ScoringMode
  scoreDelta?: number | null
  totalDelta?: number | null
  beforeValue: AdjustmentValue | null
  afterValue: AdjustmentValue | null
}
export interface AdjustmentHistoryEntry extends AdjustmentImpact {
  roleCode?: RoleCode | null
  displayName: string
  userNo: string
  businessNo?: string | null
  plannedOn?: string | null
  completedOn?: string | null
  overdueStart?: string | null
  overdueEnd?: string | null
  overdueDays?: number | null
  changeId: EntityId
  requestId: string
  userId: EntityId
  indicator: Indicator
  sourceType?: string | null
  sourceKey?: string | null
  eventKey?: string | null
  operation: AdjustmentOperation | 'ZERO' | 'CLEAR_ZERO'
  origin: 'LIST' | 'SHEET'
  changedByName: string | null
  changedAt: string | null
  description: string | null
  fromRevision: EntityVersion
  toRevision: EntityVersion
  cutoffDate: string
  ruleVersion: string
}
export interface ReviewAdjustmentDetail extends ReviewAdjustmentRow, AdjustmentImpact {
  fromRevision: EntityVersion | null
  toRevision: EntityVersion | null
  origin: AdjustmentHistoryEntry['origin'] | null
  plannedOn: string | null
  completedOn: string | null
  cutoffDate: string
  overdueStart: string | null
  overdueEnd: string | null
  nodeName: string | null
  completionField: string | null
  limitReason: string | null
  score: number | null
  total: number | null
  deleted: boolean
}
export type AdjustmentCommand = AdjustmentTarget & {
  version: EntityVersion
  periodVersion: EntityVersion
  description: string
} & (
  | { operation: 'SET'; inputId: EntityId; fixedDeduction: number }
  | { operation: 'RESTORE'; inputId: EntityId }
  | { operation: 'ADD'; event: EventContent; confirmReplaceZero?: true }
  | { operation: 'EDIT'; event: EventContent; eventKey: string }
  | { operation: 'REMOVE'; eventKey: string }
)
export interface AdjustmentReceipt extends AdjustmentTarget {
  requestId: string
  month: string
  periodVersion: EntityVersion
  version: EntityVersion
  state: string
  changeId: EntityId
  locator: { inputId: EntityId; sourceType: string; sourceKey: string } | { eventKey: string; deleted: boolean }
}

export interface ReviewRole {
  code: RoleCode
  name: string
  department: string
  template: string
  scopeKind: string
}
export interface MemberChange {
  userId: EntityId
  version: EntityVersion
  roleCode: RoleCode | null
}
export interface RoleEditContext {
  mode: 'CURRENT' | 'PRESET' | 'READ_ONLY'
  effectiveMonth: string | null
  cutoverVersion: EntityVersion
}
export interface ReviewMember extends MemberChange, RoleEditContext {
  displayName: string
  nextRoleCode: RoleCode | null
  futureMonth: string | null
  futureRoleCode: RoleCode | null
}
export interface RoleHistoryRow {
  changeId: EntityId
  userId: EntityId
  beforeRoleCode: RoleCode | null
  afterRoleCode: RoleCode | null
  effectiveMonth: string | null
  isPreset: boolean
  actorId: EntityId
  actorName: string
  changedAt: string
}
interface ReviewQuery {
  month: string
  roleCode?: RoleCode | 'UNASSIGNED'
  q?: string
  pageNum: number
  pageSize: number
}
export interface ReviewRow extends MemberChange {
  displayName: string
  state: string
  reason?: string | null
  restrictedIndicators?: Indicator[]
  scores: Partial<Record<Indicator, number | null>>
  total: number | null
  visibility?: Visibility
}
export interface ReviewList extends LiveResult {
  emptyRoster?: boolean
  accessStamp?: string | null
  cutoffDate: string | null
  revision: Revision
  periodVersion: EntityVersion | null
  periodState: string
  coverageReason?: string | null
  ruleVersion?: string
  oaWarnings?: string[]
  permissions: ReviewPermission[]
  legacyLastMonth: string | null
  page: Page<ReviewRow>
}
export interface ReviewLine {
  indicator: Indicator
  category: string
  number: string
  name: string
  target: string
  actual: string | null
  formula: string
  weight: number | null
  method: string
  provider: string
  score: number | null
  reason: string | null
}
export interface ReviewSheet extends ReviewRow, Feedback, LiveResult {
  ruleVersion?: string
  periodVersion: EntityVersion | null
  adjustmentActions?: AdjustmentActions
  revision: Revision
  lines: ReviewLine[]
  memberCount: number | null
  completedCount: number | null
  incompleteCount: number | null
  reason: string | null
}
export interface EventContent {
  kind: string
  quantity: number
  recognizedPoints: number | null
  provider: string
  evidenceRef: string
}
export interface ReviewEvent extends EventContent {
  eventKey: string
  description?: string | null
}
export interface EvidenceItem extends Partial<ReviewEvent> {
  changeId?: EntityId | null
  description?: string | null
  originalDeduction?: number | null
  fixedDeduction?: number | null
  effectiveDeduction?: number | null
  limitReason?: string | null
  ownerName?: string
  nodeName?: string
  planField?: string
  completionField?: string
  overdueStart?: string
  overdueEnd?: string
  deduction?: number
  sourceType?: string
  sourceKey?: string
  businessNo?: string | null
  label?: string
  plannedOn?: string
  completedOn?: string
  overdueDays?: number
  state?: string
  reason?: string
}
export interface ReviewEvidence extends LiveResult {
  average?: {
    count: number
    personalScore: number | null
    participants: { userId: EntityId; displayName: string; personalScore: number | null }[]
  } | null
  revision: Revision
  periodVersion: EntityVersion | null
  visibility: Visibility
  base: number | null
  bonus: number | null
  deduction: number | null
  score: number | null
  confirmedZero: boolean
  page: Page<EvidenceItem>
}
interface WriteVersion {
  requestId: string
  revision: EntityVersion
  version: EntityVersion
}
interface EventWrite extends WriteVersion {
  indicator: Indicator
  events: ReviewEvent[]
  confirmedZero: boolean
  auditVersion: 2
  removalReasons: { eventKey: string; reason: string }[]
  confirmReplaceZero?: true
}
interface WriteResult {
  revision: EntityVersion
  version: EntityVersion
  state: string
}
export function isReviewConflict(error: unknown): error is ApiError {
  return error instanceof ApiError && error.status === 409
}

const roles = '/performance/review-roles'
const reviews = '/performance/reviews'
const adjustments = (month: string) => `${reviews}/${month}/adjustments`
const sheet = (month: string, id: EntityId) => `${reviews}/${month}/users/${id}`
export const monthlyReview = {
  status: (month: string, signal?: AbortSignal, previousRevision?: Revision) =>
    request<ReviewRefreshStatus>({ url: reviews + '/' + month + '/refresh-status', params: {previousRevision}, signal, timeout: 9000 }),
  adjustments: (month: string, params: AdjustmentSearch & { revision?: EntityVersion }, signal?: AbortSignal) =>
    request<ReviewAdjustments>({ url: adjustments(month), params, signal }),
  adjustmentPeople: (month: string, params: AdjustmentSearch, signal?: AbortSignal) =>
    request<Page<AdjustmentPerson>>({ url: adjustments(month) + '/people', params, signal }),
  editorContext: (month: string, params: AdjustmentTarget, signal?: AbortSignal) =>
    request<AdjustmentEditorContext>({ url: adjustments(month) + '/editor-context', params, signal }),
  adjustmentDetail: (month: string, params: AdjustmentTarget & AdjustmentLocator, signal?: AbortSignal) =>
    request<ReviewAdjustmentDetail>({ url: adjustments(month) + '/detail', params, signal }),
  adjustmentHistory: (month: string, params: AdjustmentTarget & { pageNum: number; pageSize: number; focus?: boolean } & Partial<AdjustmentHistoryLocator>, signal?: AbortSignal) =>
    request<Page<AdjustmentHistoryEntry>>({ url: adjustments(month) + '/history', params, signal }),
  changeAdjustment: (month: string, data: AdjustmentCommand & { requestId: string }) =>
    request<AdjustmentReceipt>({ url: adjustments(month) + '/changes', method: 'post', data }),
  roles: () => request<ReviewRole[]>({ url: roles }),
  members: (params: Omit<ReviewQuery, 'month'> & { month?: string; userId?: EntityId }) =>
    request<Page<ReviewMember>>({ url: roles + '/members', params }),
  roleHistory: (params: { userId: EntityId; month?: string; pageNum: number; pageSize: number }) =>
    request<Page<RoleHistoryRow>>({ url: roles + '/changes', params }),
  assign: (data: { requestId: string; editContext: RoleEditContext; changes: MemberChange[] }) =>
    request<ReviewMember[]>({ url: roles + '/members', method: 'post', data }),
  list: (params: ReviewQuery, signal?: AbortSignal) => request<ReviewList>({ url: reviews, params, signal }),
  sheet: (month: string, id: EntityId, revision: Revision, signal?: AbortSignal) =>
    request<ReviewSheet>({ url: sheet(month, id), params: { revision }, signal }),
  evidence: (month: string, id: EntityId, indicator: Indicator, revision: EntityVersion, pageNum: number, pageSize: number,
             periodVersion?: EntityVersion | null, signal?: AbortSignal) =>
    request<ReviewEvidence>({ url: sheet(month, id) + '/lines/' + indicator, params: { revision, periodVersion, pageNum, pageSize }, signal }),
  async eventGroup(month: string, userId: EntityId, indicator: Indicator, revision: EntityVersion,
                   periodVersion?: EntityVersion | null, signal?: AbortSignal) {
    const events: ReviewEvent[] = []
    let first: ReviewEvidence | undefined
    for (let n = 1; ; n++) {
      const data = await monthlyReview.evidence(month, userId, indicator, revision, n, 100, periodVersion, signal)
      first ??= data
      if (data.revision !== revision || (periodVersion != null && data.periodVersion !== periodVersion) ||
          data.roleRefreshPending || data.visibility !== 'FULL' || data.page.total !== first.page.total ||
          data.confirmedZero !== first.confirmedZero || (data.page.total && !data.page.items.length)) {
        throw new Error('事件范围变化，请刷新后重新核对。')
      }
      for (const item of data.page.items) {
        const { eventKey, kind, quantity, provider, evidenceRef, recognizedPoints, description } = item
        if (!eventKey || !kind || !quantity || !provider || !evidenceRef) throw new Error('事件资料不完整，无法编辑。')
        events.push({ eventKey, kind, quantity, provider, evidenceRef, recognizedPoints: recognizedPoints ?? null, description })
      }
      if (events.length >= first.page.total) break
    }
    if (new Set(events.map(e => e.eventKey)).size !== first.page.total || events.length !== first.page.total ||
        (first.confirmedZero && events.length)) throw new Error('事件不一致，请重新核对。')
    return { events, confirmedZero: first.confirmedZero, score: first.score }
  },
  events: (month: string, id: EntityId, data: EventWrite) =>
    request<WriteResult>({ url: sheet(month, id) + '/events', method: 'post', data }),
  feedback: (month: string, id: EntityId, data: WriteVersion & Feedback) =>
    request<WriteResult>({ url: sheet(month, id) + '/feedback', method: 'patch', data }),
  calculate: (month: string, data: { requestId: string; revision: Revision }) =>
    request<{ revision: EntityVersion; cutoffDate: string; state: string; pendingCount: number }>({
      url: reviews + '/' + month + '/calculate', method: 'post', data,
    }),
  freeze: (month: string, data: WriteVersion) =>
    request<{ revision: EntityVersion; periodState: string; version: EntityVersion }>({
      url: reviews + '/' + month + '/freeze', method: 'post', data,
    }),
}
