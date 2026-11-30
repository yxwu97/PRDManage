export const issueTypes = { REQUIREMENT: '需求', BUG: 'Bug' }
export const issueStatuses = { UNASSIGNED: '未分派', IN_PROGRESS: '处理中', RESOLVED: '已解决', CLOSED: '已关闭' }
export const issueActions = { ASSIGN: '分派', RESOLVE: '解决', RETURN: '退回', CLOSE: '关闭工单' }
export const issueTransitionActions = { ...issueActions, EDIT_STATUS: '编辑改状态', BATCH_STATUS: '批量标志' }
export const issueSorts = { '': '最近更新', 'issueNo,ASC': '编号升序', 'title,ASC': '标题升序', 'proposedOn,DESC': '最近提出' }
export const issueWorkOrderFields = [
  { name: 'customIntegrationType', label: '定制对接类型' },
  { name: 'oaTaskType', label: '任务类型' },
  { name: 'codeOrStructureChange', label: '修改代码或结构' },
  { name: 'operationsSelfHandling', label: '运维自行处理' },
  { name: 'requiredCompletionDate', label: '要求完成日期' },
  { name: 'expectedCompletionDate', label: '预计完成日期' },
] as const
export const issueAssociations = [
  { id: 'integrationProjectId', name: 'integrationProjectName', label: '集成项目', path: '/integration-projects/' },
  { id: 'productId', name: 'productName', label: '硬件产品', path: '/products/hardware/' },
  { id: 'deviceModelId', name: 'deviceModelName', label: '设备型号', path: '/device-models/' },
  { id: 'softwareProductId', name: 'softwareProductName', label: '软件产品', path: '/software-products/' },
] as const
export type IssueAssociation = typeof issueAssociations[number]

export function dateFrom(value: string) {
  if (!/^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$/.test(value)) return ''
  const date = new Date(`${value}T00:00:00Z`)
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value ? value : ''
}
