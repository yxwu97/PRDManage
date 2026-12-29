import { operationsBase } from './issue'
import type { SupportWorkflow } from './supportTypes'
import { http, request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'

export const reasonLabels = {
  CUSTOMER: '客户待维护', PRODUCT: '产品待关联', TYPE: '类型待确认', CONFLICT: '来源差异待核实',
} as const
export type OaReason = keyof typeof reasonLabels
export const presalesReasonLabels = { CUSTOMER: '客户待关联', CONFLICT: reasonLabels.CONFLICT } as const
export type PresalesOaReason = keyof typeof presalesReasonLabels
export interface OaSettings {
  enabled: boolean
  workflowType: string
  endpointUrl: string
  startDate: string
  timeoutSeconds: number
  priorityItemId: EntityId | null
  version: EntityVersion
}
export type PresalesOaSettings = Omit<OaSettings, 'priorityItemId'>
export interface OaRun {
  runId: EntityId
  trigger?: 'MANUAL' | 'SCHEDULED'
  roundId?: EntityId | null
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'PARTIAL_FAILED' | 'FAILED'
  stage: 'QUEUED' | 'FETCHING' | 'APPLYING' | 'REPLAYING' | 'DONE'
  startDate: string | null
  workflowType?: string
  mode?: SyncMode
  rawRowCount: number | null
  totalCount: number | null
  processedCount: number
  createdCount: number
  updatedCount: number
  unchangedCount: number
  failedCount: number
  pendingCount: number
  batchError: string | null
  failureExportable: boolean
  stopping: boolean
  startedAt: string
  finishedAt: string | null
}
export interface OaSource {
  danh: string
  rawRows: Record<string, unknown>[]
  contentHash: string
  syncedAt: string
  pendingReasons: OaReason[]
  customerId: EntityId | null
  customerName: string | null
  version: EntityVersion
}
export interface PresalesOaSource extends Omit<OaSource, 'pendingReasons'> {
  expectedState?: 'UNVERIFIED' | 'VALUE' | 'CARRIED' | 'MISSING' | 'CLEARED' | 'INVALID' | null
  expectedDate?: string | null
  pendingReasons: PresalesOaReason[]
}

export type SyncMode = 'DEFAULT' | 'INCREMENTAL' | 'FULL'

function syncApi<T extends PresalesOaSettings>(base: string, workflowType?: SupportWorkflow) {
  const params = workflowType ? { workflowType } : undefined
  const runs = base + '/runs'
  const settings = base + '/settings'
  return {
    settings: (signal?: AbortSignal) => request<T>({ url: settings, params, signal }),
    save: (data: Omit<T, 'workflowType'>) => request<T>({ method: 'post', url: settings, params, data }),
    start: (data?: { startDate?: string; mode?: SyncMode }, signal?: AbortSignal) =>
      request<{ runId: EntityId; reused: boolean }>({ method: 'post', url: runs, data, params, signal }),
    latest: (signal?: AbortSignal) => request<OaRun | null>({ url: runs + '/latest', params, signal }),
    run: (id: EntityId, signal?: AbortSignal) => request<OaRun>({ url: runs + '/' + id, params, signal }),
    stop: (id: EntityId, signal?: AbortSignal) =>
      request<OaRun>({ method: 'post', url: runs + '/' + id + '/cancel', params, signal }),
    failures: async (id: EntityId, signal?: AbortSignal) =>
      (await http.get<Blob>(runs + '/' + id + '/failures.xlsx', { responseType: 'blob', params, signal })).data,
  }
}

export function issueSyncFor(operations: boolean) {
  const base = operations ? operationsBase : '/issues'
  return {
    ...syncApi<OaSettings>('/oa-sync'),
    source: (id: EntityId) => request<OaSource | null>({ url: base + '/' + id + '/oa-source' }),
    acknowledge: (id: EntityId, contentHash: string) => request<OaSource>({
      url: base + '/' + id + '/oa-source/acknowledge', method: 'post', data: { contentHash },
    }),
    customer: (id: EntityId, version: EntityVersion, customerName: string) => request<OaSource>({
      url: '/oa-sync/issues/' + id + '/customer', method: 'post', data: { version, customerName },
    }),
  }
}

export const oaSyncApi = issueSyncFor(false)

export function supportSyncFor(workflowType: SupportWorkflow) {
  const params = { workflowType }
  return {
    ...syncApi<PresalesOaSettings>('/oa-sync/presales', workflowType),
    source: (id: EntityId) => request<PresalesOaSource | null>({ params, url: '/presales-supports/' + id + '/oa-source' }),
    acknowledge: (id: EntityId, contentHash: string) => request<PresalesOaSource>({
      params, url: '/presales-supports/' + id + '/oa-source/acknowledge', method: 'post', data: { contentHash },
    }),
    customer: (id: EntityId, version: EntityVersion, customerName: string) => request<PresalesOaSource>({
      params, url: '/oa-sync/presales/' + id + '/customer', method: 'post', data: { version, customerName },
    }),
  }
}
