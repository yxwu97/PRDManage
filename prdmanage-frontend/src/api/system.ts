import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { PermissionRow } from './permission'
import type { RoleOption } from './role'

export type EnabledStatus = 'ACTIVE' | 'DISABLED'
export type AccountStatus = EnabledStatus
export type EmploymentStatus = 'IN_SERVICE' | 'LEFT'

export interface Page<T> {
  items: T[]
  total: number
  pageNum: number
  pageSize: number
}

export interface ListParams {
  q?: string
  status?: string
  departmentId?: EntityId
  roleId?: EntityId
  pageNum?: number
  pageSize?: number
}

interface Versioned {
  id: EntityId
  version: EntityVersion
  createTime: string
  updateTime: string
}

export interface DepartmentWrite {
  parentId: EntityId | null
  deptNo: string
  name: string
  leaderId: EntityId | null
  status: EnabledStatus
  description: string
  sortOrder: number
  version?: EntityVersion
  roleIds?: EntityId[]
}
export interface Department extends Versioned, Omit<DepartmentWrite, 'version' | 'description' | 'roleIds'> {
  description: string | null
  roles: RoleOption[]
  memberCount: number
}
export interface DepartmentNode extends Omit<Department, 'createTime' | 'updateTime'> {
  children: DepartmentNode[]
}

export interface UserWrite {
  displayName: string
  departmentId: EntityId
  jobTitle: string
  phone: string
  email: string
  systemAdmin: boolean
  version?: EntityVersion
  roleIds?: EntityId[]
  employmentStatus?: EmploymentStatus
  hireDate?: string | null
  departureDate?: string | null
}
export interface UserCreate extends Omit<UserWrite, 'version'> {
  initialPassword?: string
}
export interface User extends Versioned {
  userNo: string
  displayName: string
  departmentId: EntityId
  departmentName: string
  jobTitle: string | null
  phone: string | null
  email: string | null
  status: AccountStatus
  systemAdmin: boolean
  employmentStatus: EmploymentStatus
  hireDate: string | null
  departureDate: string | null
  passwordSet: boolean
  directRoles: RoleOption[]
  inheritedRoles: RoleOption[]
  roles: RoleOption[]
}
export interface UserAuthorization {
  version: EntityVersion
  directRoles: RoleOption[]
  inheritedRoles: RoleOption[]
  effectivePermissions: PermissionRow[]
}
export interface UserOption {
  userId: EntityId
  displayName: string
  userNo: string
  departmentName: string
}
export type AccountOption = UserOption & { status: AccountStatus }

export interface OwnerRef {
  userId: EntityId
  displayName: string
}

export interface WorkStats {
  inProgress: number
  overdue: number
  superOverdue: number
  monthCompleted: number
  yearCompleted: number
}

export interface PersonProfile {
  id: EntityId
  userNo: string
  displayName: string
  departmentName: string
  jobTitle: string | null
  phone: string | null
  email: string | null
  status: AccountStatus
  employmentStatus: EmploymentStatus
  businessDate: string
  monthStart: string
  yearStart: string
  superOverdueDays: number
  issues: WorkStats
  presales: WorkStats
  rdTasks: WorkStats
}

export interface DictionaryWrite {
  dictCode: string
  name: string
  status: EnabledStatus
  description: string
  version?: EntityVersion
}
export interface Dictionary extends Versioned, Omit<DictionaryWrite, 'version' | 'description'> {
  description: string | null
}

export interface ItemWrite {
  itemCode: string
  label: string
  status: EnabledStatus
  sortOrder: number
  version?: EntityVersion
}
export interface DictionaryItem extends Versioned, Omit<ItemWrite, 'version'> {
  dictionaryId: EntityId
}

function resource<T, W, C = W>(url: string) {
  return {
    list: (params: ListParams) => request<Page<T>>({ method: 'get', url, params }),
    get: (id: EntityId) => request<T>({ method: 'get', url: `${url}/${id}` }),
    create: (data: C) => request<T>({ method: 'post', url, data }),
    update: (id: EntityId, data: W) => request<T>({ method: 'post', url: `${url}/${id}`, data }),
  }
}

export const departmentApi = {
  ...resource<Department, DepartmentWrite>('/departments'),
  tree: () => request<DepartmentNode[]>({ method: 'get', url: '/departments/tree' }),
  move: (id: EntityId, parentId: EntityId | null, version: EntityVersion) =>
    request<Department>({ method: 'post', url: `/departments/${id}/parent`, data: { parentId, version } }),
  updateRoles: (id: EntityId, version: EntityVersion, roleIds: EntityId[]) =>
    request<Department>({ method: 'post', url: `/departments/${id}/roles`, data: { version, roleIds } }),
  users: (id: EntityId, params: ListParams) => request<Page<User>>({ url: `/departments/${id}/users`, params }),
}

export const userApi = {
  ...resource<User, UserWrite, UserCreate>('/users'),
  options: (q: string, includeInactive = false) => request<Page<AccountOption>>({
    method: 'get', url: '/users/options', params: { q, pageSize: 20, includeInactive: includeInactive || undefined },
  }),
  optionById: (userId: EntityId) =>
    request<Page<AccountOption>>({ url: '/users/options', params: { userId } }),
  profile: (id: EntityId) => request<PersonProfile>({ url: `/users/${id}/profile` }),
  authorization: (id: EntityId) => request<UserAuthorization>({ url: `/users/${id}/authorization` }),
  updateRoles: (id: EntityId, version: EntityVersion, roleIds: EntityId[]) =>
    request<User>({ method: 'post', url: `/users/${id}/roles`, data: { version, roleIds } }),
  disable: (id: EntityId, version: EntityVersion) =>
    request<User>({ method: 'post', url: `/users/${id}/disable`, data: { version } }),
  enable: (id: EntityId, version: EntityVersion) =>
    request<User>({ method: 'post', url: `/users/${id}/enable`, data: { version } }),
  reset: (id: EntityId, version: EntityVersion, newPassword: string) =>
    request<User>({ method: 'post', url: `/users/${id}/password-reset`, data: { version, newPassword } }),
}

export const dictionaryApi = {
  ...resource<Dictionary, DictionaryWrite>('/dictionaries'),
  items: (id: EntityId) => resource<DictionaryItem, ItemWrite>(`/dictionaries/${id}/items`),
  options: (dictCode: string) =>
    request<DictionaryItem[]>({ method: 'get', url: '/dictionaries/options', params: { dictCode } }),
}
