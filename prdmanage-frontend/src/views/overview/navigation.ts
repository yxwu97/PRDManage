import type { LocationQueryRaw } from 'vue-router'
import type { Alert, AlertType, IssueMetric, IssueOwnerOverdue, PresalesOwnerMetrics, ProjectFilter, RdTaskMetric, RdTaskOwnerMetrics, Todo } from '../../api/overview'
import { deliveryTaskStatuses, projectStatuses as integrationStatuses } from '../integration/presentation'
import { issueStatuses } from '../issue/presentation'
import { projectStatuses, taskStatuses, UNCOMPLETED_TASK_STATUSES } from '../rd/presentation'

export const sourceLabels = { RD_TASK: '研发任务', REQUIREMENT: '需求', BUG: 'Bug', INTEGRATION_TASK: '交付任务' }
export const dutyLabels = { HANDLE: '待我处理', REVIEW: '待我检查', VERIFY_CLOSE: '待我验证关闭' }
export const alertLabels = {
  RD_PROJECT: '研发项目', RD_TASK_PACKAGE: '任务包', RD_TASK: '研发任务',
  INTEGRATION_PROJECT: '集成项目', INTEGRATION_TASK: '交付任务', ISSUE: '工单',
}
export const categoryLabels = { OVERDUE: '已逾期', DUE_THIS_WEEK: '本周到期', WARRANTY_90: '90 天内质保到期' }
const todoPaths = { ISSUE: '/issues/', RD_TASK: '/tasks/', INTEGRATION_TASK: '/integration-tasks/' }
const alertStatuses: Partial<Record<AlertType, Readonly<Record<string, string>>>> = {
  ISSUE: issueStatuses,
  RD_PROJECT: projectStatuses,
  RD_TASK: taskStatuses,
  INTEGRATION_PROJECT: integrationStatuses,
  INTEGRATION_TASK: deliveryTaskStatuses,
}

export function alertStatusLabel(objectType: AlertType, status: string | null) {
  return status ? alertStatuses[objectType]?.[status] ?? status : '—'
}

export function todoLink(todo: Todo) {
  return todoPaths[todo.targetType] + todo.targetId
}

export function presalesLink(project: ProjectFilter | undefined, from: string, incomplete = false,
                             owner?: Pick<PresalesOwnerMetrics, 'ownerId' | 'displayName'>) {
  return { name: 'presales-supports', query: {
    rdProjectId: project?.projectType === 'RD_PROJECT' ? project.projectId : undefined,
    integrationProjectId: project?.projectType === 'INTEGRATION_PROJECT' ? project.projectId : undefined,
    status: incomplete ? ['UNASSIGNED', 'IN_PROGRESS', 'RESOLVED'] : undefined,
    ownerId: owner?.ownerId ?? undefined,
    ownerName: owner?.ownerId ? owner.displayName : undefined,
    unassignedOwner: owner?.ownerId === null ? 'true' : undefined,
    from,
  } }
}

export function cockpitIssueMetricLink(metric: IssueMetric, businessDate: string, project: ProjectFilter | undefined,
                                       from: string, owner?: Pick<IssueOwnerOverdue, 'ownerId' | 'displayName'>) {
  const filters: Record<IssueMetric, LocationQueryRaw> = {
    overdue: { status: '', overdue: 'true' },
    superOverdue: { status: '', superOverdue: 'true' },
    monthCompleted: { status: 'RESOLVED,CLOSED', completedFrom: `${businessDate.slice(0, 7)}-01`, completedTo: businessDate },
    unresolvedCount: { status: 'UNASSIGNED,IN_PROGRESS' },
    openCount: { status: 'UNASSIGNED,IN_PROGRESS,RESOLVED' },
  }
  return { name: 'issues', query: {
    ...filters[metric],
    rdProjectId: project?.projectType === 'RD_PROJECT' ? project.projectId : undefined,
    integrationProjectId: project?.projectType === 'INTEGRATION_PROJECT' ? project.projectId : undefined,
    ownerId: owner?.ownerId ?? undefined,
    ownerName: owner?.ownerId ? owner.displayName : undefined,
    unassignedOwner: owner?.ownerId === null ? 'true' : undefined,
    from,
  } }
}

export function cockpitRdTaskMetricLink(metric: RdTaskMetric, businessDate: string, project: ProjectFilter | undefined,
                                       from: string, owner?: Pick<RdTaskOwnerMetrics, 'ownerId' | 'displayName'>) {
  const filters: Record<RdTaskMetric, LocationQueryRaw> = {
    overdue: { status: UNCOMPLETED_TASK_STATUSES, overdue: 'true' },
    superOverdue: { status: UNCOMPLETED_TASK_STATUSES, superOverdue: 'true' },
    monthCompleted: { status: 'COMPLETED', completedFrom: `${businessDate.slice(0, 7)}-01`, completedTo: businessDate },
    inProgressCount: { status: 'IN_PROGRESS' },
    uncompletedCount: { status: UNCOMPLETED_TASK_STATUSES },
  }
  return { name: 'tasks', query: {
    ...filters[metric], mine: 'false', from,
    projectId: project?.projectType === 'RD_PROJECT' ? project.projectId : undefined,
    visibleProjectOnly: project ? undefined : 'true',
    ownerId: owner?.ownerId ?? undefined,
    ownerName: owner?.ownerId ? owner.displayName : undefined,
    unassignedOwner: owner?.ownerId === null ? 'true' : undefined,
  } }
}

export function workbenchRdOwnerLink(owner: Pick<RdTaskOwnerMetrics, 'ownerId' | 'displayName'>,
                                     from: string, overdue = false) {
  return cockpitRdTaskMetricLink(overdue ? 'overdue' : 'uncompletedCount', '', undefined, from, owner)
}

export function alertLink(alert: Alert, from: string, businessDate: string) {
  const query: LocationQueryRaw = { from }
  if (alert.objectType === 'ISSUE') return { path: '/issues/' + alert.objectId, query }
  if (alert.objectType === 'INTEGRATION_TASK') {
    return { path: '/integration-tasks/' + alert.objectId, query }
  }
  if (alert.objectType === 'INTEGRATION_PROJECT') {
    const end = new Date(businessDate + 'T00:00:00Z')
    end.setUTCDate(end.getUTCDate() + 90)
    query.tab = 'devices'
    query.warrantyFrom = businessDate
    query.warrantyTo = end.toISOString().slice(0, 10)
    return { path: '/integration-projects/' + (alert.projectKey?.targetId ?? alert.objectId), query }
  }
  if (alert.objectType === 'RD_TASK_PACKAGE') {
    query.tab = 'tasks'
    query.packageId = alert.objectId
  }
  const path = alert.objectType === 'RD_TASK' ? '/tasks/' + alert.objectId : '/rd-projects/' + (alert.projectKey?.targetId ?? alert.objectId)
  return { path, query }
}
