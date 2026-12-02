import type { DeviceStatus, ProjectStatus, ProjectType, WarrantyUnit } from '../../api/integration'
import type { DeliveryTaskStatus } from '../../api/delivery'

export const projectStatuses: Record<ProjectStatus, string> = {
  NOT_STARTED: '未开始', IN_PROGRESS: '实施中', ACCEPTED: '已验收', TERMINATED: '已终止',
}
export const deliveryTaskStatuses = {
  NOT_STARTED: '未开始', IN_PROGRESS: '执行中', COMPLETED: '已完成', CANCELLED: '已取消',
} satisfies Record<DeliveryTaskStatus, string>
export const projectTypes: Record<ProjectType, string> = {
  LIBRARY: '图书馆', ARCHIVE: '档案馆', FIXED_ASSET: '固定资产', OTHER: '其他',
}
export const deviceStatuses: Record<DeviceStatus, string> = { ACTIVE: '启用', DISABLED: '停用' }
export const warrantyUnits: Record<WarrantyUnit, string> = { DAY: '天', MONTH: '月', YEAR: '年' }
export const projectSorts = { '': '最近更新', 'name,ASC': '项目名称升序', 'projectNo,ASC': '项目编号升序' }

// Mirrors the Java whitespace and separator categories used by OaCustomerNames.
const spaces = /[\p{Z}\u0009-\u000d\u001c-\u001f]+/gu
const edgeSpaces = new RegExp(`^${spaces.source}|${spaces.source}$`, 'gu')

export function trimCustomerName(name: string) {
  return name.replace(edgeSpaces, '')
}

export function stripProjectSeparators(name: string) {
  return name.replace(/[|｜]/g, '')
}

export function normalizeCustomerNameKey(name: string) {
  return trimCustomerName(name.normalize('NFKC').replace(spaces, ' '))
}
