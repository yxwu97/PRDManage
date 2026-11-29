import type { DeviceStatus, ProjectStatus, ProjectType, WarrantyUnit } from '../../api/integration'

export const projectStatuses: Record<ProjectStatus, string> = {
  NOT_STARTED: '未开始', IN_PROGRESS: '实施中', ACCEPTED: '已验收', TERMINATED: '已终止',
}
export const projectTypes: Record<ProjectType, string> = {
  LIBRARY: '图书馆', ARCHIVE: '档案馆', FIXED_ASSET: '固定资产', OTHER: '其他',
}
export const deviceStatuses: Record<DeviceStatus, string> = { ACTIVE: '启用', DISABLED: '停用' }
export const warrantyUnits: Record<WarrantyUnit, string> = { DAY: '天', MONTH: '月', YEAR: '年' }
export const projectSorts = { '': '最近更新', 'name,ASC': '项目名称升序', 'projectNo,ASC': '项目编号升序' }
