import { request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'
import type { RoleOption } from './role'
import type { Page } from './system'

export const actionLabels = { VIEW: '查看', CREATE: '新建', EDIT: '编辑', DELETE: '删除', EXPORT: '导出' }
export const scopeLabels = {
  ALL: '全部数据', DEPT_AND_SUB: '本部门及下级', DEPT_ONLY: '仅本部门',
  PARTICIPATED: '本人参与', SELF: '仅本人', NOT_APPLICABLE: '不适用',
}
export type Action = keyof typeof actionLabels
export type DataScope = keyof typeof scopeLabels

export interface PermissionModule {
  code: string
  label: string
  actions: Action[]
  scopes: DataScope[]
  menuSupported: boolean
}

export interface ModuleWrite {
  menuVisible: boolean
  actions: Action[]
  scopeCode: DataScope
}

export interface PermissionRow extends ModuleWrite {
  roleId: EntityId | null
  roleCode: string | null
  roleName: string | null
  moduleCode: string
  moduleLabel: string
  sourceRoles: RoleOption[]
}

export interface PermissionQuery {
  roleId?: EntityId
  moduleCode?: string
  pageNum?: number
  pageSize?: number
}

function path(roleId: EntityId, moduleCode: string) {
  return `/permissions/roles/${roleId}/modules/${encodeURIComponent(moduleCode)}`
}

export const permissionApi = {
  catalog: () => request<PermissionModule[]>({ url: '/permissions/catalog' }),
  matrix: (params: PermissionQuery) => request<Page<PermissionRow>>({ url: '/permissions/matrix', params }),
  get: (roleId: EntityId, moduleCode: string) => request<PermissionRow>({ url: path(roleId, moduleCode) }),
  save: (roleId: EntityId, moduleCode: string, data: ModuleWrite) =>
    request<PermissionRow>({ method: 'post', url: path(roleId, moduleCode), data }),
}
