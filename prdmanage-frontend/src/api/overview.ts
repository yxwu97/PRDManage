import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { IssueStatus, IssueType } from './issue'
import type { Page } from './system'

export type Source = 'RD_TASK' | 'REQUIREMENT' | 'BUG' | 'INTEGRATION_TASK'
export type Duty = 'HANDLE' | 'REVIEW' | 'VERIFY_CLOSE'
export type Category = 'OVERDUE' | 'DUE_THIS_WEEK' | 'WARRANTY_90'
export type ProjectType = 'RD_PROJECT' | 'INTEGRATION_PROJECT'
export type AlertType = ProjectType | 'RD_TASK_PACKAGE' | 'RD_TASK' | 'INTEGRATION_TASK' | 'ISSUE'
export type ProjectFilter = { projectType: ProjectType; projectId: EntityId }
export type AlertPeopleFilter = { ownerId: EntityId; unassigned?: never } | { ownerId?: never; unassigned: true }
export interface Snapshot { asOf: string; businessDate: string; enabledSources: string[] }
export interface ProjectKey { targetType: ProjectType; targetId: EntityId }
export interface ProjectOption { projectKey: ProjectKey; code: string; name: string }
export interface Todo {
  targetType: 'RD_TASK' | 'INTEGRATION_TASK' | 'ISSUE'
  targetId: EntityId
  source: Source
  code: string
  title: string
  projectKey: ProjectKey | null
  projectName: string | null
  duties: Duty[]
  status: string
  dueDate: string | null
  deadlineState: 'NO_DUE_DATE' | 'NORMAL' | 'DUE_7' | 'OVERDUE'
  overdueDays: number | null
}
export interface Workbench extends Snapshot {
  counts: { all: number; handle: number; review: number; verifyClose: number; overdue: number; dueIn7: number }
  todos: Page<Todo>
  reminders: { items: Todo[]; total: number }
}
export type WorkbenchIssueSort = 'PROPOSED_DESC' | 'PRIORITY'
interface WorkbenchIssueOwner { userId: EntityId | null; displayName: string; userNo: string | null }
export interface PeriodIssueOwner extends WorkbenchIssueOwner { completedCount: number; incompleteCount: number }
type IssuePeriod = { total: number; byOwner: PeriodIssueOwner[] }
export interface RecentIssue {
  id: EntityId
  version: EntityVersion
  issueNo: string
  title: string
  type: IssueType
  status: IssueStatus
  priorityItemId: EntityId | null
  priorityLabel: string | null
  proposedOn: string
}
export interface WorkbenchIssues {
  asOf: string
  businessDate: string
  openCount: number
  currentByOwner: (WorkbenchIssueOwner & { openCount: number; overdueCount: number })[]
  periods: { month: IssuePeriod; year: IssuePeriod }
  monthly: IssueMonthly[]
  recent: Page<RecentIssue>
}
export interface Owner { userId: EntityId; displayName: string; userNo: string }
export interface Alert {
  category: Category
  objectType: AlertType
  objectId: EntityId
  code: string
  title: string
  projectKey: ProjectKey | null
  projectName: string | null
  owners: Owner[]
  dueDate: string
  deviceCount?: number | null
  overdueDays: number | null
  superOverdue: boolean
}
type Load = { total: number; overdue: number }
type Warranty = { projects: number; devices: number }
export interface Cockpit extends Snapshot {
  metrics: {
    overdueTasks: { rdTask: number; integrationTask: number }
    unassignedIssues: { requirement: number; bug: number }
    rdProjectHealth: { healthy: number; attention: number; highRisk: number; total: number }
    warranty90: Warranty
    presalesSupports: { total: number; incomplete: number }
  }
  priorityAlerts: Alert[]
  memberLoad: { ownerId: EntityId; displayName: string; rdTask: Load; integrationTask: Load }[]
  bugsByModule: { moduleItemId: EntityId | null; moduleName: string; count: number }[]
}
export interface Alerts extends Snapshot {
  counts: { overdue: number; dueThisWeek: number; warranty90: Warranty; affectedProjects: number | null }
  page: Page<Alert>
  ownerOptions: Owner[]
}
export interface IssueMonthly {
  month: string
  count: number
  previousMonth: string
  previousCount: number
  throughDate: string
  previousThroughDate: string
}
export interface IssueOwnerOverdue {
  ownerId: EntityId | null
  displayName: string
  userNo: string | null
  overdue: number
  superOverdue: number
  monthCompleted: number
  unresolvedCount: number
  openCount: number
}
export interface IssueOwnerOption extends Owner { status: 'ACTIVE' | 'DISABLED' }
interface IssueDaily { date: string; overdue: number }
export interface IssueDailySeries { key: string; label: string; points: IssueDaily[] }
export interface IssueMetricsFilter {
  includeTotal: boolean
  unassigned: boolean
  ownerIds: EntityId[]
  includeInactive: boolean
}
export interface IssueMetrics {
  asOf: string
  businessDate: string
  superOverdueDays: number
  overdue: number
  superOverdue: number
  byOwner: IssueOwnerOverdue[]
  ownerOptions: IssueOwnerOption[]
  missingEndDateCount: number
  daily: IssueDaily[]
  dailySeries: IssueDailySeries[]
  monthly: IssueMonthly[]
}

export interface PresalesOwnerMetrics {
  ownerId: EntityId | null
  displayName: string
  userNo: string | null
  incompleteCount: number
  monthCompleted: number
  yearCompleted: number
}
export interface PresalesDailySeries {
  key: string
  label: string
  points: { date: string; incomplete: number }[]
}
export interface PresalesMetrics {
  asOf: string
  businessDate: string
  total: number
  incomplete: number
  byOwner: PresalesOwnerMetrics[]
  ownerOptions: IssueOwnerOption[]
  missingEndDateCount: number
  dailySeries: PresalesDailySeries[]
  monthly: IssueMonthly[]
}

function ownerMetricsParams(project: ProjectFilter | undefined, filter: IssueMetricsFilter) {
  const params = new URLSearchParams({ ...project, includeTotal: String(filter.includeTotal) })
  if (filter.unassigned) params.set('unassigned', 'true')
  if (filter.includeInactive) params.set('includeInactive', 'true')
  for (const id of filter.ownerIds) params.append('ownerIds', id)
  return params
}

export const overviewApi = {
  workbench: (params: Record<string, string | number>) => request<Workbench>({ url: '/workbench', params }),
  workbenchIssues: (params: { pageNum: number; pageSize: number; sort: WorkbenchIssueSort }) =>
    request<WorkbenchIssues>({ url: '/workbench/issues', params }),
  projects: (params: { q: string; pageNum: number; pageSize: number }) =>
    request<Page<ProjectOption> & Snapshot>({ url: '/cockpit/projects', params }),
  cockpit: (params?: ProjectFilter) => request<Cockpit>({ url: '/cockpit/overview', params }),
  issueMetrics: (project: ProjectFilter | undefined, filter: IssueMetricsFilter) =>
    request<IssueMetrics>({ url: '/cockpit/issue-metrics', params: ownerMetricsParams(project, filter) }),
  presalesMetrics: (project: ProjectFilter | undefined, filter: IssueMetricsFilter) =>
    request<PresalesMetrics>({ url: '/cockpit/presales-metrics', params: ownerMetricsParams(project, filter) }),
  alerts: (params: Record<string, string | number | boolean | undefined>) => request<Alerts>({ url: '/cockpit/alerts', params }),
}
