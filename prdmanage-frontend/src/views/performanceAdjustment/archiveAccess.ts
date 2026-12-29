import { performanceAdjustmentApi } from '../../api/performanceAdjustment'
import { compactAdjustmentMonth } from './presentation'

export async function readArchiveStatus(month: string, signal?: AbortSignal) {
  const archive = await performanceAdjustmentApi.context(signal, compactAdjustmentMonth(month))
  if (!archive.canViewLegacy || !archive.legacyAccessStamp) {
    if (archive.canViewMonthly) return {month, serverMonth: archive.currentMonth, revision: null,
      periodVersion: null, live: null, accessStamp: 'NO_LEGACY'}
    throw new Error('当前无权查看历史调整。')
  }
  return {month, serverMonth: archive.currentMonth, revision: null, periodVersion: null,
    live: null, accessStamp: archive.legacyAccessStamp}
}
