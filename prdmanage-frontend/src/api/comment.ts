import type { Page, UserOption } from './system'
import type { PrivateFile } from './file'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import { request } from '../utils/http'

export const commentObjectPaths = {
  RD_PROJECT: '/rd-projects',
  RD_TASK: '/tasks',
  ISSUE: '/issues',
  PERFORMANCE_ADJUSTMENT: '/performance-adjustments',
  PRESALES_SUPPORT: '/presales-supports',
  HARDWARE_PRODUCT: '/products/hardware',
  SOFTWARE_PRODUCT: '/software-products',
  DEVICE_MODEL: '/device-models',
  INTEGRATION_PROJECT: '/integration-projects',
  INTEGRATION_TASK: '/integration-tasks',
} as const
export type CommentTarget = keyof typeof commentObjectPaths

export type CommentSegment =
  | { type: 'text'; text: string }
  | { type: 'mention'; userId: EntityId; displayName?: string }

interface CommentAuthor {
  userId: EntityId
  userNo: string
  displayName: string
}

export interface CommentRecord {
  id: EntityId
  parentId: EntityId | null
  rootId: EntityId | null
  depth: number
  author: CommentAuthor
  replyToAuthor: CommentAuthor | null
  body: CommentSegment[]
  attachments: PrivateFile[]
  state: 'ACTIVE' | 'REMOVED'
  version: EntityVersion
  replyCount: number
  hasChildren: boolean
  availableActions: Array<'REPLY' | 'EDIT' | 'DELETE'>
  createTime: string
  updateTime: string
}

interface ThreadPage {
  items: CommentRecord[]
  nextCursor: string | null
}

function base(type: CommentTarget, id: EntityId) {
  return `${commentObjectPaths[type]}/${id}/comments`
}

function list(type: CommentTarget, id: EntityId, parent: EntityId | null, cursor?: string | null) {
  const url = base(type, id) + (parent ? `/${parent}/replies` : '')
  return request<ThreadPage>({ method: 'get', url, params: { cursor: cursor || undefined, limit: 10 } })
}

export const commentApi = {
  list,
  publish: (type: CommentTarget, id: EntityId, data: {
    parentId: EntityId | null
    clientRequestId: string
    body: CommentSegment[]
    attachmentFileIds?: EntityId[]
  }) => request<CommentRecord>({ method: 'post', url: base(type, id), data }),
  edit: (type: CommentTarget, id: EntityId, commentId: EntityId, data: {
    version: EntityVersion
    body: CommentSegment[]
  }) => request<CommentRecord>({ method: 'post', url: `${base(type, id)}/${commentId}`, data }),
  remove: (type: CommentTarget, id: EntityId, commentId: EntityId) =>
    request<CommentRecord>({ method: 'delete', url: `${base(type, id)}/${commentId}` }),
  mentions: (type: CommentTarget, id: EntityId, q: string) => request<Page<UserOption>>({
    method: 'get', url: `${base(type, id)}/mention-candidates`, params: { q, pageSize: 10 },
  }),
  anchor: (type: CommentTarget, id: EntityId, commentId: EntityId) => request<{
    comment: CommentRecord
    ancestors: CommentRecord[]
  }>({ method: 'get', url: `${base(type, id)}/${commentId}/anchor` }),
}
