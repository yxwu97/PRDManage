export const statusLabels: Record<string, string> = {
  ACTIVE: '启用',
  DISABLED: '停用',
}

const dateTime = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai',
})

export function formatTime(value: string | null | undefined) {
  return value && Number.isFinite(Date.parse(value)) ? dateTime.format(new Date(value)) : '—'
}
