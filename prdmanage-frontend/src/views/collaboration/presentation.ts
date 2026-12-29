import type { LocationQuery } from 'vue-router'
import { commentObjectPaths, type CommentTarget } from '../../api/comment'
import type { CollaborationGroup, CollaborationTarget } from '../../api/commentCenter'
import { idFrom, returnPath } from '../rd/presentation'

export const typeLabels: Record<CommentTarget, string> = {
  RD_PROJECT: '研发项目', INTEGRATION_PROJECT: '集成项目', RD_TASK: '研发任务', INTEGRATION_TASK: '交付任务',
  PERFORMANCE_ADJUSTMENT: '绩效调整',
  ISSUE: '需求与 Bug', PRESALES_SUPPORT: '技术支持',
  HARDWARE_PRODUCT: '硬件产品', SOFTWARE_PRODUCT: '软件产品', DEVICE_MODEL: '设备型号',
}

export const groupLabels: Record<CollaborationGroup, string> = {
  INTEGRATION_PROJECT: '集成项目', RD_PROJECT: '研发项目', TASK: '任务', ISSUE: '需求与 Bug',
  PERFORMANCE_ADJUSTMENT: '绩效调整',
  PRESALES_SUPPORT: '技术支持', PRODUCT: '产品', DEVICE_MODEL: '设备',
}

const { PERFORMANCE_ADJUSTMENT: _adjustmentType, ...documentTypeLabels } = typeLabels
const { PERFORMANCE_ADJUSTMENT: _adjustmentGroup, ...documentGroupLabels } = groupLabels
export { documentTypeLabels, documentGroupLabels }

export function targetFrom(query: LocationQuery) {
  if (typeof query.targetType !== 'string' || !Object.hasOwn(typeLabels, query.targetType)) return
  const id = idFrom(query.targetId)
  if (id) return { type: query.targetType as CommentTarget, id }
}

export function targetKey(target: Pick<CollaborationTarget, 'targetType' | 'targetId'>) {
  return target.targetType + ':' + target.targetId
}

export function objectPath(type: CommentTarget, id: string) {
  return commentObjectPaths[type] + '/' + id
}

export function documentReturn(query: LocationQuery) {
  const from = query.from
  if (typeof from === 'string' && !from.includes('\\') && /^\/documents(?:\?|$)/.test(from)) return from
  return returnPath(from, '/documents')
}

export function newRequestId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), number => number.toString(16).padStart(2, '0')).join('')
}

export function requestIdForPayload() {
  let previous = ''
  let id = ''
  return (payload: object) => {
    const serialized = JSON.stringify(payload)
    if (serialized !== previous) {
      previous = serialized
      id = newRequestId()
    }
    return id
  }
}

export function imagePreviewable(media: string) {
  return ['image/png', 'image/jpeg', 'image/webp'].includes(media)
}
