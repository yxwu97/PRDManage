import type { PrivateFile } from './file'
import type { PageQuery } from './rd'
import type { Page } from './system'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import { request } from '../utils/http'

export type DeliveryTaskStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
export type DeliveryTaskAction = 'START' | 'COMPLETE' | 'CANCEL'
export interface DeliveryTask {
  id: EntityId
  projectId: EntityId
  projectName: string
  projectNo: string
  taskNo: string
  name: string
  ownerId: EntityId | null
  ownerName: string | null
  status: DeliveryTaskStatus
  plannedStartDate: string | null
  plannedEndDate: string | null
  actualStartDate: string | null
  actualEndDate: string | null
  deliverable: string | null
  description: string | null
  version: EntityVersion
  archived: boolean
  overdue: boolean
}
export interface DeliveryDetail extends DeliveryTask {
  attachments: PrivateFile[]
}

export interface DeliveryQuery extends PageQuery {
  q?: string
  projectId?: EntityId
  ownerId?: EntityId
  status?: DeliveryTaskStatus
  plannedEndBefore?: string
}

interface DeliveryProject {
  id: EntityId
  name: string
  status: 'NOT_STARTED' | 'IN_PROGRESS' | 'ACCEPTED' | 'TERMINATED'
  archived: boolean
}

export interface DeliveryWrite {
  taskNo: string
  name: string
  ownerId: EntityId | null
  plannedStartDate: string | null
  plannedEndDate: string | null
  description: string | null
  attachmentFileIds: EntityId[]
  version?: EntityVersion
}

export const deliveryApi = {
  list: (params: DeliveryQuery, project?: EntityId) => request<Page<DeliveryTask>>({
    method: 'get', url: project ? `/integration-projects/${project}/tasks` : '/integration-tasks', params,
  }),
  projects: (params: PageQuery) =>
    request<Page<DeliveryProject>>({ method: 'get', url: '/integration-projects', params }),
  project: (id: EntityId) =>
    request<DeliveryProject>({ method: 'get', url: `/integration-projects/${id}` }),
  detail: (id: EntityId) =>
    request<DeliveryDetail>({ method: 'get', url: `/integration-tasks/${id}` }),
  save: (project: EntityId, data: DeliveryWrite, id?: EntityId) => request<DeliveryDetail>({
    method: id ? 'put' : 'post', url: `/integration-projects/${project}/tasks` + (id ? `/${id}` : ''), data,
  }),
  transition: (id: EntityId, action: DeliveryTaskAction, version: EntityVersion, deliverable?: string) =>
    request<DeliveryDetail>({ method: 'post', url: `/integration-tasks/${id}/transitions`, data: { action, version, deliverable } }),
}
