import { issueStatuses } from '../issue/presentation'

export const presalesStatuses = issueStatuses
export const presalesActions = { ASSIGN: '分派', RESOLVE: '解决', RETURN: '退回', CLOSE: '关闭' }
export const presalesTransitionActions = {
  ...presalesActions, EDIT_STATUS: '编辑改状态', BATCH_STATUS: '批量标志', OA_UPDATE: 'OA 同步',
}
export const presalesSorts = {
  '': '最近更新', 'supportNo,ASC': '编号升序', 'title,ASC': '名称升序', 'proposedOn,DESC': '最近提出',
}
export const presalesDictionaries = [
  { name: 'importanceItemId', code: 'ISSUE_IMPORTANCE', label: '重要程度', oldLabel: 'importanceLabel' },
  { name: 'urgencyItemId', code: 'ISSUE_URGENCY', label: '紧急程度', oldLabel: 'urgencyLabel' },
] as const

export const presalesRichFields = [
  { name: 'requirementHtml', label: '客户需求描述', purpose: 'PRESALES_REQUIREMENT_IMAGE', images: 'requirementImageFileIds' },
  { name: 'solutionHtml', label: '解决方案（处理人意见）', purpose: 'PRESALES_SOLUTION_IMAGE', images: 'solutionImageFileIds' },
  { name: 'reportHtml', label: '支持报告', purpose: 'PRESALES_REPORT_IMAGE', images: 'reportImageFileIds' },
] as const
