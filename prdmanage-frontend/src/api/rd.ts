import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { OwnerRef, Page, UserOption } from './system'
import type { PrivateFile } from './file'
import type { PerformanceTaskMetric } from './performance'

export type ProjectType = 'HARDWARE' | 'SOFTWARE'
export type DevelopmentType = 'PROJECT_BASED' | 'ITERATION' | 'NEW_PRODUCT'
export type ProjectSize = 'MICRO' | 'SMALL' | 'MEDIUM' | 'LARGE'
export type ProjectStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'ON_HOLD' | 'CLOSED'
export type ProjectAction = 'START' | 'HOLD' | 'RESUME' | 'CLOSE' | 'REOPEN' | 'ARCHIVE' | 'RESTORE'
export type TaskStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'ON_HOLD' | 'COMPLETED' | 'CANCELLED'
export type TaskAction = 'START' | 'HOLD' | 'RESUME' | 'COMPLETE' | 'CANCEL'
export type Role = 'OWNER' | 'REVIEWER' | 'ASSISTANT'
export type PageQuery = { pageNum?: number; pageSize?: number; sort?: string }
export interface ProjectQuery extends PageQuery {
  q?: string
  projectType?: ProjectType
  status?: ProjectStatus
  archive?: 'ACTIVE' | 'ARCHIVED'
  parentId?: EntityId
  tree?: boolean
}
export interface TaskQuery extends PageQuery {
  q?: string
  projectId?: EntityId
  packageId?: EntityId
  ownerId?: EntityId
  assessmentMonth?: string
  assessmentMetric?: PerformanceTaskMetric
  plannedEndBefore?: string
  status?: string
  participantId?: EntityId
  participantRole?: Role
  unpackaged?: boolean
  unassignedOwner?: boolean
  visibleProjectOnly?: boolean
  activeProjectOnly?: boolean
  abnormalOnly?: boolean
  mine?: boolean
  overdue?: boolean
  superOverdue?: boolean
  completedFrom?: string
  completedTo?: string
}
export interface TaskPackageQuery extends Pick<PageQuery, 'pageNum' | 'pageSize'> {
  q?: string
  projectId?: EntityId
}
export interface ProjectWrite {
  projectNo: string
  name: string
  parentId?: EntityId | null
  managerId?: EntityId | null
  projectType: ProjectType
  developmentType: DevelopmentType
  projectSize: ProjectSize
  plannedEndDate: string | null
  description: string | null
  version?: EntityVersion
}
export interface Project extends Omit<ProjectWrite, 'version'> {
  id: EntityId
  parentId: EntityId | null
  managerId: EntityId | null
  managerName: string | null
  status: ProjectStatus
  startDate: string | null
  actualEndDate: string | null
  version: EntityVersion
  archivedAt: string | null
  archived: boolean
  canRestore: boolean
  canReopen: boolean
  hasChildren: boolean
  startedLate: boolean
  taskCount: number
  completedCount: number
  uncompletedCount: number
  overdueCount: number
  notStartedCount: number
  inProgressCount: number
  onHoldCount: number
  cancelledCount: number
}
export interface Member extends UserOption {
  status: string
  responsibility: string | null
  description: string | null
  taskCount: number
  notStartedCount: number
  inProgressCount: number
  onHoldCount: number
  completedCount: number
  overdueCount: number
}
export interface MemberWrite {
  userId: EntityId
  responsibility: string
  description: string
}
export interface PackageWrite {
  name: string
  sourceDescription: string | null
  dueDate: string | null
  description: string | null
  version?: EntityVersion
}
export interface TaskPackage extends Omit<PackageWrite, 'version'> {
  id: EntityId
  projectId: EntityId
  projectName: string
  projectNo: string
  packageNo: string
  issuedBy: EntityId
  issuedByName: string
  issuedOn: string
  version: EntityVersion
  archived: boolean
  taskCount: number
  notStartedCount: number
  inProgressCount: number
  onHoldCount: number
  completedCount: number
  cancelledCount: number
  uncompletedCount: number
}
export interface ParticipantWrite {
  role: Role
  userId: EntityId
}
export interface Participant extends ParticipantWrite, UserOption {
  status: string
}
export interface TaskWrite {
  name: string
  packageId: EntityId | null
  sourceIssueId: EntityId | null
  priorityItemId: EntityId | null
  plannedStartDate: string | null
  plannedEndDate: string | null
  description: string | null
  participants: ParticipantWrite[]
  attachmentFileIds: EntityId[]
  sortOrder?: number | null
  predecessorTaskIds?: string | null
  version?: EntityVersion
}
export interface PredecessorRef {
  id: EntityId
  taskNo: string
  sortOrder: number
  name: string
}
export interface Task extends Omit<TaskWrite, 'participants' | 'attachmentFileIds' | 'version'> {
  id: EntityId
  projectId: EntityId
  projectName: string
  projectNo: string
  packageName: string | null
  sourceIssueNo: string | null
  sourceIssueTitle: string | null
  taskNo: string
  status: TaskStatus
  priorityLabel: string | null
  ownerNames: string | null
  owners: OwnerRef[]
  assistants: OwnerRef[]
  reviewers: OwnerRef[]
  sortOrder: number
  predecessorTaskIds: string
  predecessors: PredecessorRef[]
  actualStartDate: string | null
  actualEndDate: string | null
  deliverable: string | null
  version: EntityVersion
  archived: boolean
  overdue: boolean
  completedLate: boolean
}
export interface UnpackagedTaskSummary {
  taskCount: number
  completedCount: number
  uncompletedCount: number
}
export interface ActiveTaskSummary {
  activeProjectCount: number
  activeTaskCount: number
  completedTaskCount: number
  uncompletedTaskCount: number
  overdueTaskCount: number
}
export interface TaskDetail extends Task {
  participants: Participant[]
  attachments: PrivateFile[]
}
export type GanttOutputFormat = 'PNG' | 'PDF' | 'PRINT'

export interface RdGanttGraph {
  project: Project
  packages: TaskPackage[]
  tasks: Task[]
}
export interface TaskDeleteItem {
  id: EntityId
  version: EntityVersion
}

export interface TaskHistoricalDateCandidate extends TaskDeleteItem {
  taskNo: string
  name: string
  projectId: EntityId
  projectNo: string
  projectName: string
  plannedEndDate: string
  actualEndDate: string | null
  targetActualEndDate: string
}

export type TaskHistoricalDateWrite =
  | { scope: 'SELECTED'; items: TaskDeleteItem[] }
  | { scope: 'ALL_MATCHING'; confirmAll: true }

export async function allPages<T>(load: (params: PageQuery) => Promise<Page<T>>): Promise<T[]> {
  const pageSize = 100
  const first = await load({ pageNum: 1, pageSize })
  const items = [...first.items]
  for (let pageNum = 2; pageNum <= Math.ceil(first.total / pageSize); pageNum++) {
    const page = await load({ pageNum, pageSize })
    items.push(...page.items)
  }
  return items
}

const projectUrl = (id: EntityId) => `/rd-projects/${id}`
const packagesUrl = (projectId: EntityId) => `${projectUrl(projectId)}/task-packages`
const taskUrl = (id: EntityId) => `/tasks/${id}`

export const projectApi = {
  list: (params: ProjectQuery) => request<Page<Project>>({ url: '/rd-projects', params }),
  get: (id: EntityId, signal?: AbortSignal) => request<Project>({ url: projectUrl(id), signal }),
  create: (data: ProjectWrite) => request<Project>({ method: 'post', url: '/rd-projects', data }),
  update: (id: EntityId, data: ProjectWrite) => request<Project>({ method: 'post', url: projectUrl(id), data }),
  move: (id: EntityId, parentId: EntityId | null, version: EntityVersion) =>
    request<Project>({ method: 'post', url: `${projectUrl(id)}/parent`, data: { parentId, version } }),
  transition: (id: EntityId, action: ProjectAction, version: EntityVersion) =>
    request<Project>({ method: 'post', url: `${projectUrl(id)}/transitions`, data: { action, version } }),
  remove: (id: EntityId, version: EntityVersion) =>
    request<null>({ method: 'delete', url: projectUrl(id), params: { version } }),
  gantt: (projectId: EntityId, packageId?: EntityId, signal?: AbortSignal) =>
    request<RdGanttGraph>({ url: `${projectUrl(projectId)}/gantt`, params: { packageId }, signal }),
  acknowledgeGanttOutput: (projectId: EntityId, format: GanttOutputFormat, packageId: EntityId | undefined,
    signal: AbortSignal) => request<null>({
      method: 'post', url: `${projectUrl(projectId)}/gantt/output-audit`, data: { format, packageId }, signal,
    }),
}

export const memberApi = {
  list: (projectId: EntityId, params: PageQuery) =>
    request<Page<Member>>({ url: `${projectUrl(projectId)}/members`, params }),
  save: (projectId: EntityId, data: MemberWrite, edit: boolean) =>
    request<Member>({ method: 'post', url: `${projectUrl(projectId)}/members${edit ? '/' + data.userId : ''}`, data }),
  remove: (projectId: EntityId, userId: EntityId) =>
    request<null>({ method: 'delete', url: `${projectUrl(projectId)}/members/${userId}` }),
}

export const packageApi = {
  list: (projectId: EntityId, params: PageQuery) =>
    request<Page<TaskPackage>>({ url: packagesUrl(projectId), params }),
  get: (projectId: EntityId, id: EntityId, signal?: AbortSignal) =>
    request<TaskPackage>({ url: `${packagesUrl(projectId)}/${id}`, signal }),
  listAll: (params: TaskPackageQuery, signal?: AbortSignal) =>
    request<Page<TaskPackage>>({ url: '/task-packages', params, signal }),
  save: (projectId: EntityId, data: PackageWrite, id?: EntityId) =>
    request<TaskPackage>({ method: 'post', url: `${packagesUrl(projectId)}${id ? '/' + id : ''}`, data }),
  remove: (projectId: EntityId, id: EntityId, version: EntityVersion) =>
    request<null>({ method: 'delete', url: `${packagesUrl(projectId)}/${id}`, params: { version } }),
}

export const taskApi = {
  summary: () => request<ActiveTaskSummary>({ url: '/tasks/summary' }),
  historicalDateCandidates: (params: Pick<PageQuery, 'pageNum' | 'pageSize'>, signal?: AbortSignal) =>
    request<Page<TaskHistoricalDateCandidate>>({ url: '/tasks/historical-dates/candidates', params, signal }),
  historicalDates: (data: TaskHistoricalDateWrite) =>
    request<{ updatedCount: number; skippedCount: number }>({ method: 'post', url: '/tasks/historical-dates', data }),
  unpackagedSummary: (projectId: EntityId) =>
    request<UnpackagedTaskSummary>({ url: `${projectUrl(projectId)}/tasks/unpackaged-summary` }),
  list: (params: TaskQuery, projectId?: EntityId) =>
    request<Page<Task>>({ url: projectId ? `${projectUrl(projectId)}/tasks` : '/tasks', params }),
  get: (id: EntityId, signal?: AbortSignal) => request<TaskDetail>({ url: taskUrl(id), signal }),
  create: (projectId: EntityId, data: TaskWrite) =>
    request<TaskDetail>({ method: 'post', url: `${projectUrl(projectId)}/tasks`, data }),
  update: (id: EntityId, data: TaskWrite) =>
    request<TaskDetail>({ method: 'post', url: taskUrl(id), data }),
  transition: (id: EntityId, action: TaskAction, version: EntityVersion, deliverable?: string) =>
    request<TaskDetail>({ method: 'post', url: `${taskUrl(id)}/transitions`, data: { action, version, deliverable } }),
  updateSortOrder: (id: EntityId, sortOrder: number, version: EntityVersion) =>
    request<Task>({ method: 'patch', url: `${taskUrl(id)}/sort-order`, data: { sortOrder, version } }),
  remove: (id: EntityId, version: EntityVersion) =>
    request<null>({ method: 'delete', url: taskUrl(id), params: { version } }),
  batchRemove: (items: TaskDeleteItem[]) =>
    request<{ deletedCount: number }>({ method: 'post', url: '/tasks/batch-delete', data: { items } }),
}
