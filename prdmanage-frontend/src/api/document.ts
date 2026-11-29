import type { CommentTarget } from './comment'
import type { CollaborationGroup } from './commentCenter'
import type { PageQuery } from './rd'
import type { Page } from './system'
import { http, request } from '../utils/http'

export interface DocumentVersion {
  id: string
  versionNo: string
  fileId: string
  originalName: string
  mediaType: string
  sizeBytes: string
  description: string | null
  uploadedBy: string
  uploaderName: string
  createTime: string
}

export interface DocumentItem {
  id: string
  version: string
  targetType: CommentTarget
  targetId: string
  targetName: string
  targetNo: string
  targetPath: string
  readOnly: boolean
  name: string
  categoryItemId: string
  categoryLabel: string
  currentVersion: DocumentVersion
  createTime: string
  updateTime: string
}

interface DocumentQuery extends PageQuery {
  q?: string
  categoryItemId?: string
  objectType?: CollaborationGroup
  targetType?: CommentTarget
  targetId?: string
}

interface VersionWrite {
  versionNo: string
  fileId: string
  clientRequestId: string
  description?: string
}

export interface DocumentCreate extends VersionWrite {
  targetType: CommentTarget
  targetId: string
  categoryItemId: string
  name: string
}

export interface DocumentAppend extends VersionWrite {
  version: string
}

export interface DocumentWriteResult {
  id: string
  version: string
  savedVersion: DocumentVersion
}

export type BatchResultItem =
  | { clientRequestId: string; status: 'SUCCESS'; data: DocumentWriteResult; error: null }
  | { clientRequestId: string; status: 'FAILED'; data: null; error: { status: number; errorCode: string; message: string } }

const base = '/documents'
const versions = (id: string) => base + '/' + id + '/versions'

export const documentApi = {
  list: (params: DocumentQuery) => request<Page<DocumentItem>>({ url: base, params }),
  create: (data: DocumentCreate) => request<DocumentWriteResult>({ method: 'post', url: base, data }),
  batch: (items: DocumentCreate[]) => request<{ items: BatchResultItem[] }>({ method: 'post', url: base + '/batch', data: { items } }),
  versions: (id: string, params: PageQuery) => request<Page<DocumentVersion>>({ url: versions(id), params }),
  append: (id: string, data: DocumentAppend) => request<DocumentWriteResult>({ method: 'post', url: versions(id), data }),
  preview: async (id: string, versionId: string, signal?: AbortSignal) =>
    (await http.get<Blob>(versions(id) + '/' + versionId + '/preview', { responseType: 'blob', signal })).data,
  download: async (id: string, versionId: string) =>
    (await http.get<Blob>(versions(id) + '/' + versionId + '/download', { responseType: 'blob' })).data,
}
