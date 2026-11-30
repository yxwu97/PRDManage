import type { LocationQueryRaw } from 'vue-router'
import type { Alert, PresalesOwnerMetrics, ProjectFilter, Todo } from '../../api/overview'

export const sourceLabels = { RD_TASK: '研发任务', REQUIREMENT: '需求', BUG: 'Bug', INTEGRATION_TASK: '交付任务' }
export const dutyLabels = { HANDLE: '待我处理', REVIEW: '待我检查', VERIFY_CLOSE: '待我验证关闭' }
export const alertLabels = {
  RD_PROJECT: '研发项目', RD_TASK_PACKAGE: '任务包', RD_TASK: '研发任务',
  INTEGRATION_PROJECT: '集成项目', INTEGRATION_TASK: '交付任务', ISSUE: '工单',
}
export const categoryLabels = { OVERDUE: '已逾期', DUE_THIS_WEEK: '本周到期', WARRANTY_90: '90 天内质保到期' }
const todoPaths = { ISSUE: '/issues/', RD_TASK: '/tasks/', INTEGRATION_TASK: '/integration-tasks/' }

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
