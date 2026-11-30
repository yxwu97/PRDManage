import { http, request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'

export const MAX_ATTACHMENT_BYTES = 52_428_800
export type UploadPurpose = 'RD_TASK_ATTACHMENT' | 'ISSUE_ATTACHMENT' | 'ISSUE_PROBLEM_IMAGE' | 'ISSUE_SOLUTION_IMAGE'
  | 'DEVICE_IMAGE' | 'INTEGRATION_TASK_ATTACHMENT' | 'DOCUMENT_VERSION' | 'COMMENT_ATTACHMENT'
  | 'PRESALES_ATTACHMENT' | 'PRESALES_REQUIREMENT_IMAGE' | 'PRESALES_SOLUTION_IMAGE' | 'PRESALES_REPORT_IMAGE'
export interface PrivateFile {
  fileId: EntityId
  originalName: string
  mediaType: string
  sizeBytes: string
  expiresAt?: string
}
export interface CleanupResult {
  cleanedCount: number
  failedCount: number
}
export const fileApi = {
  upload: (file: File, uploadPurpose: UploadPurpose) => {
    const data = new FormData()
    data.append('file', file)
    data.append('uploadPurpose', uploadPurpose)
    return request<PrivateFile>({ method: 'post', url: '/files/uploads', data, timeout: 120_000 })
  },
  cleanup: () => request<CleanupResult>({ method: 'post', url: '/files/cleanup' }),
  preview: async (fileId: EntityId, signal?: AbortSignal) =>
    (await http.get<Blob>(`/files/${fileId}/preview`, { responseType: 'blob', signal })).data,
  download: async (fileId: EntityId) =>
    (await http.get<Blob>(`/files/${fileId}/content`, { responseType: 'blob' })).data,
}
