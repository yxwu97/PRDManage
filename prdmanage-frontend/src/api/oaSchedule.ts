import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { SupportTab } from './supportTypes'

export type RoundState = 'RUNNING' | 'SUCCEEDED' | 'SKIPPED' | 'MISSED' | 'PARTIAL' | 'FAILED'
export interface ScheduleRound {
  roundId: EntityId
  businessDate: string
  plannedAt: string
  startedAt: string | null
  finishedAt: string | null
  trigger: 'SCHEDULED'
  scheduleVersion: EntityVersion
  state: RoundState
  reasonCode: string | null
}
interface ScheduleItem {
  workflowType: SupportTab
  dateKind: 'APPLY' | 'ARCHIVE'
  startDate: string | null
  configVersion: EntityVersion | null
  runId: EntityId | null
  startedAt: string | null
  finishedAt: string | null
  lastSuccessAt: string | null
  state: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'SKIPPED' | 'PARTIAL_FAILED' | 'FAILED'
  createdCount: number | null
  updatedCount: number | null
  unchangedCount: number | null
  failedCount: number | null
  reasonCode: string | null
  reason: string | null
}
export interface ScheduleDetail extends ScheduleRound { items: ScheduleItem[] }
export interface SchedulePage { items: ScheduleRound[]; pageNum: number; pageSize: number; total: number }
export interface DailySchedule {
  enabled: boolean
  dailyTime: string | null
  version: EntityVersion
  timeZone: string
  nextDueAt: string | null
  updatedAt: string
  latestRound: ScheduleRound | null
  lastSuccesses: Pick<ScheduleItem, 'workflowType' | 'lastSuccessAt'>[]
}

const base = '/oa-sync/schedule'
export const scheduleApi = {
  get: (signal?: AbortSignal) => request<DailySchedule>({ url: base, signal }),
  save: (data: Pick<DailySchedule, 'enabled' | 'dailyTime' | 'version'>) =>
    request<DailySchedule>({ url: base, method: 'post', data }),
  rounds: (pageNum: number, pageSize: number, signal: AbortSignal) =>
    request<SchedulePage>({ url: base + '/rounds', params: { pageNum, pageSize }, signal }),
  detail: (id: EntityId, signal: AbortSignal) => request<ScheduleDetail>({ url: base + '/rounds/' + id, signal }),
}
