export const supportLabels = {
  COM04: '工作任务',
  SER01: '售前支持',
  BSAL05: '施工申请',
  BSCM04: '运维支持',
  SER02: '售后支持',
} as const
export type SupportTab = keyof typeof supportLabels
export type SupportWorkflow = Exclude<SupportTab, 'BSCM04'>

export function supportTab(value: unknown): SupportTab | undefined {
  if (value === undefined) return 'SER01'
  return typeof value === 'string' && Object.hasOwn(supportLabels, value) ? value as SupportTab : undefined
}

export function supportType(value: unknown): SupportWorkflow {
  const tab = supportTab(value)
  if (!tab || tab === 'BSCM04') throw new Error('不支持的技术支持类型')
  return tab
}
