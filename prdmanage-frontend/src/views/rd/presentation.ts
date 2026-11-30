import { isDecimalString } from '../../utils/decimalString'
import type { Role } from '../../api/rd'
import type { LocationQueryValue } from 'vue-router'

export const projectTypes = { HARDWARE: '硬件研发', SOFTWARE: '软件研发' }
export const developmentTypes = { PROJECT_BASED: '项目型开发', ITERATION: '产品迭代', NEW_PRODUCT: '全新开发' }
export const projectSizes = { MICRO: '微型', SMALL: '小型', MEDIUM: '中型', LARGE: '大型' }
export const projectStatuses = { NOT_STARTED: '待启动', IN_PROGRESS: '开发中', ON_HOLD: '已暂停', CLOSED: '已完成' }
export const taskStatuses = { NOT_STARTED: '未开始', IN_PROGRESS: '执行中', COMPLETED: '已完成', CANCELLED: '已取消' }
export const projectActions = { START: '启动', HOLD: '暂停', RESUME: '恢复开发', CLOSE: '完成', ARCHIVE: '归档', RESTORE: '恢复归档' }
export const taskActions = { START: '开始任务', COMPLETE: '完成任务', CANCEL: '取消任务' }
export const roleLabels: Record<Role, string> = { OWNER: '责任人', REVIEWER: '检查人', ASSISTANT: '协助人' }
export const listSorts = { '': '最近更新', 'name,ASC': '名称升序', 'plannedEndDate,ASC': '预计完成日期升序' }

export function idFrom(value: LocationQueryValue | LocationQueryValue[] | undefined) {
  return isDecimalString(value) && value !== '0' ? value : undefined
}

export function returnPath(value: LocationQueryValue | LocationQueryValue[] | undefined, fallback: string) {
  if (typeof value !== 'string' || value.includes('\\')) return fallback
  const workspace = /^\/(?:\?|$)/.test(value)
  const supported = /^\/(?:rd-projects|tasks|issues|presales-supports|workbench|cockpit|analytics|inbox|products|software-products|device-models|integration-projects|integration-tasks|documents|comment-center)(?:\/|\?|$)/.test(value)
  return workspace || supported ? value : fallback
}

export function objectBackLabel(from: string, fallback: string) {
  const path = from.split('?')[0]
  if (path === '/' || path === '/workbench') return '返回工作台'
  if (path === '/inbox') return '返回收件箱'
  if (path === '/comment-center') return '返回评论中心'
  if (path === '/documents') return '返回文档中心'
  if (path === '/analytics') return '返回统计分析'
  if (path === '/cockpit') return '返回管理驾驶舱'
  if (path === '/tasks') return '返回研发任务清单'
  if (path === '/issues') return '返回工单清单'
  if (path === '/presales-supports') return '返回售前技术支持清单'
  return fallback
}
