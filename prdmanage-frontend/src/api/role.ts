import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { EnabledStatus, Page } from './system'

export type RoleSource = 'BUILTIN' | 'CUSTOM'
export const SYSTEM_ADMIN_ROLE = 'SYS_ADMIN'

export interface RoleOption {
  id: EntityId
  roleCode: string
  name: string
  roleSource: RoleSource
  status: EnabledStatus
}

export interface Role extends RoleOption {
  description: string | null
  sortOrder: number
  version: EntityVersion
  createTime: string
  updateTime: string
  directUserCount: number
  departmentCount: number
}

export interface RoleQuery {
  q?: string
  roleSource?: RoleSource
  status?: EnabledStatus
  pageNum?: number
  pageSize?: number
}

export interface RoleWrite {
  roleCode: string
  name: string
  description: string
  sortOrder: number
  version?: EntityVersion
}

export interface RoleMembers {
  version: EntityVersion
  departmentIds: EntityId[]
  userIds: EntityId[]
}

export const roleApi = {
  list: (params: RoleQuery) => request<Page<Role>>({ url: '/roles', params }),
  options: () => request<RoleOption[]>({ url: '/roles/options' }),
  get: (id: EntityId) => request<Role>({ url: `/roles/${id}` }),
  create: (data: RoleWrite) => request<Role>({ method: 'post', url: '/roles', data }),
  update: (id: EntityId, data: RoleWrite) => request<Role>({ method: 'post', url: `/roles/${id}`, data }),
  setEnabled: (id: EntityId, version: EntityVersion, enabled: boolean) =>
    request<Role>({ method: 'post', url: `/roles/${id}/${enabled ? 'enable' : 'disable'}`, data: { version } }),
  remove: (id: EntityId, version: EntityVersion) =>
    request<null>({ method: 'delete', url: `/roles/${id}`, params: { version } }),
  members: (id: EntityId) => request<RoleMembers>({ url: `/roles/${id}/members` }),
  saveMembers: (id: EntityId, data: RoleMembers) =>
    request<RoleMembers>({ method: 'post', url: `/roles/${id}/members`, data }),
}
