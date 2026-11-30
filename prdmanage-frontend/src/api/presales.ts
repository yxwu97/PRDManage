import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { PrivateFile } from './file'
import { historicalStatusApi, type IssueAssociationIds, type IssueBatchStatusResult, type IssueBatchStatusWrite } from './issue'
import type { PresalesOaReason } from './oaSync'
import type { PageQuery, Participant, ParticipantWrite } from './rd'
import type { OwnerRef, Page } from './system'

export type PresalesStatus = 'UNASSIGNED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
export type PresalesAction = 'ASSIGN' | 'RESOLVE' | 'RETURN' | 'CLOSE'
export type PresalesTransitionAction = PresalesAction | 'EDIT_STATUS' | 'BATCH_STATUS' | 'OA_UPDATE'

export interface PresalesQuery extends PageQuery, Partial<IssueAssociationIds<EntityId>> {
  q?: string
  status?: string
  oaPending?: 'ALL' | PresalesOaReason
  importanceItemId?: EntityId
  urgencyItemId?: EntityId
  rdProjectId?: EntityId
  proposedBy?: EntityId
  proposedFrom?: string
  proposedTo?: string
  ownerId?: EntityId
  unassignedOwner?: boolean
  overdue?: boolean
  superOverdue?: boolean
  completedFrom?: string
  completedTo?: string
  unlinked?: boolean
}

export interface PresalesSupport extends IssueAssociationIds<EntityId | null> {
  id: EntityId
  version: EntityVersion
  supportNo: string
  title: string
  status: PresalesStatus
  importanceItemId: EntityId | null
  importanceLabel: string | null
  urgencyItemId: EntityId | null
  urgencyLabel: string | null
  rdProjectId: EntityId | null
  rdProjectNo: string | null
  rdProjectName: string | null
  integrationProjectName: string | null
  productName: string | null
  deviceModelName: string | null
  softwareProductName: string | null
  proposedBy: EntityId
  proposerName: string
  proposedOn: string
  requiredCompletionDate: string | null
  expectedCompletionDate: string | null
  actualCompletionDate: string | null
  ownerNames: string | null
  owners: OwnerRef[]
  updateTime: string
}

interface PresalesAttachment extends PrivateFile {
  purpose: 'ATTACHMENT' | 'REQUIREMENT_IMAGE' | 'SOLUTION_IMAGE' | 'REPORT_IMAGE'
}

interface PresalesTransition {
  id: EntityId
  actorId: EntityId
  actorName: string
  action: PresalesTransitionAction
  fromStatus: PresalesStatus
  toStatus: PresalesStatus
  reason: string | null
  createTime: string
}

export interface PresalesDetail extends PresalesSupport {
  requirementHtml: string
  solutionHtml: string | null
  reportHtml: string | null
  description: string | null
  customerId: EntityId | null
  assignedBy: EntityId | null
  assignerName: string | null
  assignedOn: string | null
  assignedAt: string | null
  resolvedBy: EntityId | null
  resolverName: string | null
  resolvedOn: string | null
  resolvedAt: string | null
  closedBy: EntityId | null
  closerName: string | null
  closedOn: string | null
  hasOaSource: boolean
  participants: Participant[]
  attachments: PresalesAttachment[]
  transitions: PresalesTransition[]
}

export interface PresalesWrite extends IssueAssociationIds<EntityId | null> {
  title: string
  requirementHtml: string
  solutionHtml: string | null
  reportHtml: string | null
  description: string | null
  importanceItemId: EntityId | null
  urgencyItemId: EntityId | null
  rdProjectId: EntityId | null
  proposedBy: EntityId | null
  proposedOn?: string
  requiredCompletionDate: string | null
  expectedCompletionDate?: string | null
  attachmentFileIds: EntityId[]
  requirementImageFileIds: EntityId[]
  solutionImageFileIds: EntityId[]
  reportImageFileIds: EntityId[]
}

export interface PresalesUpdate extends Partial<PresalesWrite> {
  version: EntityVersion
  participants?: ParticipantWrite[]
  status?: PresalesStatus
  actualCompletionDate?: string | null
}

export interface PresalesTransitionWrite {
  action: PresalesAction
  version: EntityVersion
  participants?: ParticipantWrite[]
  solutionHtml?: string
  solutionImageFileIds?: EntityId[]
  reportHtml?: string | null
  reportImageFileIds?: EntityId[]
  reason?: string
}

const base = '/presales-supports'
export const presalesApi = {
  ...historicalStatusApi(base),
  list: (params: PresalesQuery) => request<Page<PresalesSupport>>({ url: base, params }),
  get: (id: EntityId) => request<PresalesDetail>({ url: `${base}/${id}` }),
  create: (data: PresalesWrite) => request<PresalesDetail>({ method: 'post', url: base, data }),
  update: (id: EntityId, data: PresalesUpdate) =>
    request<PresalesDetail>({ method: 'put', url: `${base}/${id}`, data }),
  transition: (id: EntityId, data: PresalesTransitionWrite) =>
    request<PresalesDetail>({ method: 'post', url: `${base}/${id}/transitions`, data }),
  batchStatus: (data: IssueBatchStatusWrite) =>
    request<IssueBatchStatusResult>({ method: 'post', url: `${base}/batch-status`, data }),
}
