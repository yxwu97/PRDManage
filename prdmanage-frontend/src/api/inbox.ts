import { request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'
import type { CommentTarget } from './comment'
import type { Page } from './system'

export interface InboxMessage {
  id: EntityId
  actorId: EntityId
  actorName: string
  reasons: Array<'MENTION' | 'REPLY'>
  targetType: CommentTarget
  targetId: EntityId
  commentId: EntityId
  createTime: string
  readAt: string | null
}

export const inboxApi = {
  list: (params: { unreadOnly: boolean; pageNum: number; pageSize: number }) =>
    request<Page<InboxMessage>>({ method: 'get', url: '/inbox', params }),
  unreadCount: () => request<{ count: number }>({ method: 'get', url: '/inbox/unread-count' }),
  read: (id: EntityId) => request<InboxMessage>({ method: 'post', url: `/inbox/${id}/read` }),
}
