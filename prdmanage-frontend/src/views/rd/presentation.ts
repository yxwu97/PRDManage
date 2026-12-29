import { isDecimalString } from '../../utils/decimalString'
import type { Role, TaskAction, TaskStatus } from '../../api/rd'
import type { LocationQueryValue } from 'vue-router'

export const projectTypes = { HARDWARE: '硬件研发', SOFTWARE: '软件研发' }
export const developmentTypes = { PROJECT_BASED: '项目型开发', ITERATION: '产品迭代', NEW_PRODUCT: '全新开发' }
export const projectSizes = { MICRO: '微型', SMALL: '小型', MEDIUM: '中型', LARGE: '大型' }
export const projectStatuses = { NOT_STARTED: '待启动', IN_PROGRESS: '开发中', ON_HOLD: '已暂停', CLOSED: '已完成' }
export const taskStatuses = {
  NOT_STARTED: '待启动', IN_PROGRESS: '研发中', ON_HOLD: '已暂停', COMPLETED: '已完成', CANCELLED: '已取消',
} satisfies Record<TaskStatus, string>
export const projectActions = { START: '启动', HOLD: '暂停', RESUME: '恢复开发', CLOSE: '完成', REOPEN: '恢复开发', ARCHIVE: '归档', RESTORE: '恢复归档' }
export const taskActions = {
  START: '开始任务', HOLD: '暂停任务', RESUME: '恢复任务', COMPLETE: '完成任务', CANCEL: '取消任务',
} satisfies Record<TaskAction, string>
export const roleLabels: Record<Role, string> = { OWNER: '责任人', REVIEWER: '检查人', ASSISTANT: '协助人' }
export const listSorts = { '': '最近更新', 'name,ASC': '名称升序', 'plannedEndDate,ASC': '预计完成日期升序' }
export const taskListSorts = listSorts
export const UNCOMPLETED_TASK_STATUSES = 'NOT_STARTED,IN_PROGRESS,ON_HOLD'
export const COMPLETED_TASK_STATUSES = 'COMPLETED,CANCELLED'
export const taskStatusFilterChoices = {
  [UNCOMPLETED_TASK_STATUSES]: '未完成',
  [COMPLETED_TASK_STATUSES]: '已完成（含已取消）',
  ...taskStatuses,
}

export function parseTaskStatuses(raw: LocationQueryValue | LocationQueryValue[] | undefined) {
  const parts = (Array.isArray(raw) ? raw.join(',') : raw ?? '').split(',').map(value => value.trim())
  const statuses = [...new Set(parts.filter(value => Object.prototype.hasOwnProperty.call(taskStatuses, value)))]
  if (statuses.length === 3 && UNCOMPLETED_TASK_STATUSES.split(',').every(value => statuses.includes(value))) {
    return UNCOMPLETED_TASK_STATUSES
  }
  if (statuses.length === 2 && COMPLETED_TASK_STATUSES.split(',').every(value => statuses.includes(value))) {
    return COMPLETED_TASK_STATUSES
  }
  return statuses.join(',')
}

export const projectTaskMetrics = [
  { key: 'taskCount', label: '任务数量', status: undefined },
  { key: 'completedCount', label: '完成情况', status: COMPLETED_TASK_STATUSES },
  { key: 'uncompletedCount', label: '未完成数量', status: UNCOMPLETED_TASK_STATUSES },
  { key: 'overdueCount', label: '逾期数量', status: UNCOMPLETED_TASK_STATUSES, overdue: 'true' },
  { key: 'notStartedCount', label: '待启动', status: 'NOT_STARTED' },
  { key: 'inProgressCount', label: '研发中', status: 'IN_PROGRESS' },
  { key: 'onHoldCount', label: '已暂停', status: 'ON_HOLD' },
  { key: 'cancelledCount', label: '已取消', status: 'CANCELLED' },
] as const
export type ProjectTaskMetric = typeof projectTaskMetrics[number]

export function projectTaskQuery(metric: ProjectTaskMetric) {
  return { tab: 'tasks', status: metric.status, overdue: 'overdue' in metric ? metric.overdue : undefined }
}

export function packageDeleteMessage(name: string, visibleTaskCount: number) {
  return `确认删除任务包「${name}」？包内全部研发任务（含当前列表不可见的任务，当前可见 ${visibleTaskCount} 项）及其附件、文档和评论将一并删除。`
}

export function idFrom(value: LocationQueryValue | LocationQueryValue[] | undefined) {
  return isDecimalString(value) && value !== '0' ? value : undefined
}

export function returnPath(value: LocationQueryValue | LocationQueryValue[] | undefined, fallback: string) {
  if (typeof value !== 'string' || value.includes('\\')) return fallback
  const workspace = /^\/(?:\?|$)/.test(value)
  const supported = /^\/(?:rd-projects|tasks|issues|presales-supports|workbench|cockpit|analytics|performance|performance-adjustments|inbox|products|software-products|device-models|integration-projects|integration-tasks|documents|comment-center|system)(?:\/|\?|$)/.test(value)
  return workspace || supported ? value : fallback
}

export function objectBackLabel(from: string, fallback: string) {
  const path = from.split('?')[0]
  if (path === '/' || path === '/workbench') return '返回工作台'
  if (path === '/inbox') return '返回收件箱'
  if (path === '/comment-center') return '返回评论中心'
  if (path === '/documents') return '返回文档中心'
  if (path === '/analytics') return '返回统计分析'
  if (path === '/performance') return '返回绩效考核'
  if (path === '/performance-adjustments') return '返回绩效调整'
  if (/^\/performance-adjustments\/[1-9]\d*$/.test(path ?? '')) return '返回绩效调整详情'
  if (path === '/system/users') return '返回用户管理'
  if (/^\/system\/users\/[1-9]\d*$/.test(path ?? '')) return '返回用户详情'
  if (path === '/system/roles') return '返回角色管理'
  if (path === '/system/permissions') return '返回权限管理'
  if (path === '/cockpit') return '返回管理驾驶舱'
  if (path === '/rd-projects') return '返回研发项目清单'
  if (/^\/rd-projects\/[1-9]\d*$/.test(path ?? '')) return '返回研发项目详情'
  if (path === '/integration-projects') return '返回集成项目清单'
  if (/^\/integration-projects\/[1-9]\d*$/.test(path ?? '')) return '返回集成项目详情'
  if (path === '/integration-tasks') return '返回交付任务清单'
  if (path === '/products') return '返回产品清单'
  if (path === '/device-models') return '返回设备型号清单'
  if (path === '/tasks') return '返回研发任务清单'
  if (path === '/issues') return '返回工单清单'
  if (path === '/presales-supports') return '返回技术支持清单'
  return fallback
}
