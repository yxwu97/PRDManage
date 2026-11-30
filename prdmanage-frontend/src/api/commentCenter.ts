import type { CommentTarget } from './comment'
import type { PageQuery } from './rd'
import type { Page } from './system'
import { request } from '../utils/http'

export type CollaborationGroup = 'RD_PROJECT' | 'INTEGRATION_PROJECT' | 'TASK' | 'ISSUE' | 'PRESALES_SUPPORT' | 'PRODUCT' | 'DEVICE_MODEL'

export interface CollaborationTarget {
  targetType: CommentTarget
  targetId: string
  objectType: CollaborationGroup
  name: string
  number: string
  readOnly: boolean
  detailPath: string
}

interface TargetQuery extends PageQuery {
  q?: string
  objectType?: CollaborationGroup
  targetType?: CommentTarget
  targetId?: string
}

export const commentCenterApi = {
  list: (params: TargetQuery) => request<Page<CollaborationTarget>>({ url: '/comment-center/targets', params }),
  get: async (targetType: CommentTarget, targetId: string) =>
    (await commentCenterApi.list({ targetType, targetId })).items.at(0),
}
