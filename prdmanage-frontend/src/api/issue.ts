import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { PrivateFile } from './file'
import type { PageQuery, Participant, ParticipantWrite } from './rd'
import type { OaReason } from './oaSync'
import type { OwnerRef, Page } from './system'

export type IssueType = 'REQUIREMENT' | 'BUG'
export type IssueStatus = 'UNASSIGNED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
export type IssueAction = 'ASSIGN' | 'RESOLVE' | 'RETURN' | 'CLOSE'
export type IssueTransitionAction = IssueAction | 'EDIT_STATUS' | 'BATCH_STATUS'
export interface IssueAssociationIds<T> {
  integrationProjectId: T
  productId: T
  deviceModelId: T
  softwareProductId: T
}
export interface IssueQuery extends PageQuery, Partial<IssueAssociationIds<EntityId>> {
  q?: string
  type?: IssueType
  status?: string
  rdProjectId?: EntityId
  priorityItemId?: EntityId
  moduleItemId?: EntityId | 'UNCLASSIFIED'
  ownerId?: EntityId
  unassignedOwner?: boolean
  overdue?: boolean
  superOverdue?: boolean
  completedFrom?: string
  completedTo?: string
  proposedBy?: EntityId
  proposedFrom?: string
  proposedTo?: string
  userId?: EntityId
  oaPending?: 'ALL' | OaReason
  unlinked?: boolean
}
interface IssueWorkOrderFields {
  customIntegrationType: string | null
  oaTaskType: string | null
  codeOrStructureChange: string | null
  operationsSelfHandling: string | null
  requiredCompletionDate: string | null
  expectedCompletionDate: string | null
}
export interface IssueWrite extends IssueAssociationIds<EntityId | null>, Partial<IssueWorkOrderFields> {
  title: string
  priorityItemId?: EntityId | null
  importanceItemId: EntityId | null
  urgencyItemId: EntityId | null
  moduleItemId?: EntityId | null
  rdProjectId: EntityId | null
  problemHtml: string
  reproductionSteps: string | null
  description: string | null
  attachmentFileIds: EntityId[]
  problemImageFileIds: EntityId[]
  solutionHtml?: string | null
  solutionImageFileIds?: EntityId[]
}
export interface IssueCreate extends IssueWrite {
  type: IssueType
  priorityItemId: EntityId
}
export interface IssueUpdate extends Partial<IssueWrite> {
  version: EntityVersion
  type?: IssueType
  confirmOaType?: boolean
  participants?: ParticipantWrite[]
  status?: IssueStatus
  actualCompletionDate?: string | null
  closedOn?: string | null
}
export interface Issue extends IssueAssociationIds<EntityId | null> {
  hasOaSource: boolean
  id: EntityId
  issueNo: string
  title: string
  type: IssueType
  status: IssueStatus
  priorityItemId: EntityId | null
  priorityLabel: string | null
  importanceItemId: EntityId | null
  importanceLabel: string | null
  urgencyItemId: EntityId | null
  urgencyLabel: string | null
  moduleItemId: EntityId | null
  moduleLabel: string | null
  rdProjectId: EntityId | null
  rdProjectNo: string | null
  rdProjectName: string | null
  integrationProjectName: string | null
  productName: string | null
  deviceModelName: string | null
  softwareProductName: string | null
  proposerName: string
  proposedOn: string
  requiredCompletionDate: IssueWorkOrderFields['requiredCompletionDate']
  expectedCompletionDate: IssueWorkOrderFields['expectedCompletionDate']
  actualCompletionDate: string | null
  closedOn: string | null
  ownerNames: string | null
  owners: OwnerRef[]
  updateTime: string
  version: EntityVersion
}
export interface IssueAttachment extends PrivateFile {
  purpose: 'ATTACHMENT' | 'PROBLEM_IMAGE' | 'SOLUTION_IMAGE'
}
export interface IssueTransition {
  id: EntityId
  actorName: string
  action: IssueTransitionAction
  fromStatus: IssueStatus
  toStatus: IssueStatus
  reason: string | null
  verificationNote: string | null
  createTime: string
}
export interface IssueDetail extends Issue, Omit<IssueWorkOrderFields, 'requiredCompletionDate' | 'expectedCompletionDate'> {
  problemHtml: string
  solutionHtml: string | null
  reproductionSteps: string | null
  description: string | null
  assignerName: string | null
  resolverName: string | null
  closerName: string | null
  assignedAt: string | null
  resolvedOn: string | null
  participants: Participant[]
  attachments: IssueAttachment[]
  transitions: IssueTransition[]
}
export interface TransitionWrite {
  action: IssueAction
  version: EntityVersion
  participants?: ParticipantWrite[]
  solutionHtml?: string
  solutionImageFileIds?: EntityId[]
  reason?: string
  verificationNote?: string
}

export type IssueBatchTarget = 'CLOSED' | 'RESOLVED'
export type IssueBatchDateMode = 'TODAY' | 'REQUIRED' | 'EXPLICIT'
export interface IssueBatchStatusWrite {
  items: { id: EntityId; version: EntityVersion }[]
  targetStatus: IssueBatchTarget
  completionDateMode: IssueBatchDateMode
  actualCompletionDate?: string
}
export interface IssueBatchStatusResult {
  changedCount: number
  skippedCount: number
}

interface HistoricalCandidateFields {
  id: EntityId
  version: EntityVersion
  title: string
  status: IssueStatus
  proposedOn: string
  actualCompletionDate: string | null
  expectedCompletionDate: string | null
  requiredCompletionDate: string | null
  targetActualCompletionDate: string
}

export type HistoricalCandidate = HistoricalCandidateFields & (
  { issueNo: string; supportNo?: never } | { issueNo?: never; supportNo: string }
)

export interface HistoricalCandidatePage {
  defaultCutoffDate: string
  cutoffDate: string
  page: Page<HistoricalCandidate>
}

export interface HistoricalDateCandidate extends HistoricalCandidateFields {
  issueNo: string
  status: 'CLOSED'
  closedOn: string | null
  targetExpectedCompletionDate: string
  expectedDateSource: string | null
  actualDateSource: string | null
}

export interface HistoricalDateCandidatePage {
  defaultCutoffDate: string
  cutoffDate: string
  page: Page<HistoricalDateCandidate>
}

export interface HistoricalCandidateQuery {
  cutoffDate?: string
  pageNum: number
  pageSize: number
}

export type HistoricalScope = 'SELECTED' | 'ALL_MATCHING'
export type HistoricalStatusWrite = { cutoffDate: string } & (
  { scope: 'SELECTED'; items: { id: EntityId; version: EntityVersion }[] }
  | { scope: 'ALL_MATCHING' }
)

export interface HistoricalStatusResult {
  updatedCount: number
  skippedCount: number
}

export function historicalStatusApi(base: string) {
  const url = `${base}/historical-status`
  return {
    historicalCandidates: (params: HistoricalCandidateQuery) =>
      request<HistoricalCandidatePage>({ url: `${url}/candidates`, params }),
    historicalStatus: (data: HistoricalStatusWrite) =>
      request<HistoricalStatusResult>({ method: 'post', url, data }),
  }
}

export const operationsBase = '/technical-support/operations'
export function issueApiFor(operations: boolean) {
  const base = operations ? operationsBase : '/issues'
  return {
    ...historicalStatusApi(base),
    historicalDateCandidates: (params: HistoricalCandidateQuery) =>
      request<HistoricalDateCandidatePage>({ url: `${base}/historical-dates/candidates`, params }),
    historicalDates: (data: HistoricalStatusWrite) =>
      request<HistoricalStatusResult>({ method: 'post', url: `${base}/historical-dates`, data }),
    list: (params: IssueQuery) => request<Page<Issue>>({ url: base, params }),
    get: (id: EntityId) => request<IssueDetail>({ url: `${base}/${id}` }),
    create: (data: IssueCreate) =>
      request<IssueDetail>({ method: 'post', url: base, data }),
    update: (id: EntityId, data: IssueUpdate) =>
      request<IssueDetail>({ method: 'post', url: `${base}/${id}`, data }),
    updatePriority: (id: EntityId, version: EntityVersion, priorityItemId: EntityId | null) =>
      request<Issue>({ method: 'patch', url: `${base}/${id}/priority`, data: { priorityItemId, version } }),
    batchStatus: (data: IssueBatchStatusWrite) =>
      request<IssueBatchStatusResult>({ method: 'post', url: `${base}/batch-status`, data }),
    transition: (id: EntityId, data: TransitionWrite) =>
      request<IssueDetail>({ method: 'post', url: `${base}/${id}/transitions`, data }),
  }
}

export const issueApi = issueApiFor(false)
