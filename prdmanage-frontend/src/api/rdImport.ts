import { http, request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'

export type RdImportStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'PARTIAL_FAILED' | 'FAILED'

export interface RdImportRun {
  runId: EntityId
  status: RdImportStatus
  fileName: string
  sheetCount: number
  processedSheets: number
  currentSheetName: string | null
  totalRows: number
  processedRows: number
  succeededCount: number
  failedCount: number
  createdProjectCount: number
  createdPackageCount: number
  createdTaskCount: number
  updatedTaskCount: number
  importedDocumentCount: number
  batchError: string | null
  failureExportable: boolean
  startedAt: string
  finishedAt: string | null
}

const importsUrl = '/rd-projects/imports'

export const rdImportApi = {
  start: (file: File, attachments: File[] = [], signal?: AbortSignal) => {
    const data = new FormData()
    data.append('file', file)
    for (const attachment of attachments) data.append('attachments', attachment)
    return request<RdImportRun>({ method: 'post', url: importsUrl, data, signal, timeout: 120_000 })
  },
  latest: (signal?: AbortSignal) => request<RdImportRun | null>({ url: `${importsUrl}/latest`, signal }),
  get: (runId: EntityId, signal?: AbortSignal) => request<RdImportRun>({ url: `${importsUrl}/${runId}`, signal }),
  downloadFailures: async (runId: EntityId, signal?: AbortSignal) =>
    (await http.get<Blob>(`${importsUrl}/${runId}/failures.xlsx`, { responseType: 'blob', signal })).data,
}
