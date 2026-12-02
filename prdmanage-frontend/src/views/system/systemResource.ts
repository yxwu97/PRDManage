import {
  departmentApi, dictionaryApi, userApi,
  type Dictionary, type DictionaryItem, type Department, type EnabledStatus,
  type ListParams, type User,
} from '../../api/system'
import { formatTime, statusLabels } from '../../utils/format'
import type { EntityId } from '../../utils/decimalString'
import type { RoleOption } from '../../api/role'

export type Kind = 'departments' | 'users' | 'dictionaries' | 'items'
export type SystemRecord = Department | User | Dictionary | DictionaryItem
export interface Field {
  key: string
  label: string
  type?: 'status' | 'number' | 'textarea' | 'department' | 'parent' | 'person' | 'boolean' | 'email'
  required?: boolean
  length?: number
}
export type FormValues = Record<string, string>
export interface Choice { value: string; label: string }
interface Column { key: string; label: string }
interface Profile {
  name: string
  title: string
  description: string
  search: string
  titleKey: string
  columns: Column[]
  detail: Column[]
  fields: Field[]
}

export const profiles: Record<Kind, Profile> = {
  departments: {
    name: '部门', title: '部门管理', description: '维护多级组织架构、负责人和部门状态。',
    search: '部门名称或编号', titleKey: 'name',
    columns: [
      { key: 'name', label: '部门名称' }, { key: 'deptNo', label: '部门编号' },
      { key: 'parentId', label: '上级部门' }, { key: 'leaderId', label: '负责人' },
      { key: 'memberCount', label: '成员数' }, { key: 'roles', label: '已分配角色' },
      { key: 'status', label: '状态' }, { key: 'sortOrder', label: '排序' },
    ],
    detail: [{ key: 'description', label: '部门描述' }, { key: 'updateTime', label: '更新时间' }],
    fields: [
      { key: 'name', label: '部门名称', required: true, length: 120 },
      { key: 'deptNo', label: '部门编号', required: true, length: 64 },
      { key: 'parentId', label: '上级部门', type: 'parent' },
      { key: 'leaderId', label: '部门负责人', type: 'person' },
      { key: 'status', label: '状态', type: 'status' },
      { key: 'sortOrder', label: '显示序号', type: 'number' },
      { key: 'description', label: '部门描述', type: 'textarea', length: 10000 },
    ],
  },
  users: {
    name: '用户', title: '用户管理', description: '维护登录账号、所属部门和账号状态。',
    search: '姓名或账号', titleKey: 'displayName',
    columns: [
      { key: 'displayName', label: '姓名' }, { key: 'userNo', label: '登录账号' },
      { key: 'departmentName', label: '所属部门' }, { key: 'jobTitle', label: '职务' },
      { key: 'directRoles', label: '角色' }, { key: 'status', label: '账号状态' },
    ],
    detail: [
      { key: 'phone', label: '联系电话' }, { key: 'email', label: '电子邮箱' },
      { key: 'systemAdmin', label: '系统管理员' }, { key: 'updateTime', label: '更新时间' },
    ],
    fields: [
      { key: 'displayName', label: '姓名', required: true, length: 120 },
      { key: 'userNo', label: '登录账号' },
      { key: 'departmentId', label: '所属部门', type: 'department', required: true },
      { key: 'jobTitle', label: '职务', length: 100 },
      { key: 'phone', label: '联系电话', length: 32 },
      { key: 'email', label: '电子邮箱', type: 'email', length: 254 },
    ],
  },
  dictionaries: {
    name: '字典', title: '数据字典', description: '管理业务表单使用的字典分类和选项。',
    search: '分类名称或编码', titleKey: 'name',
    columns: [
      { key: 'name', label: '分类名称' }, { key: 'dictCode', label: '字典编码' },
      { key: 'status', label: '状态' }, { key: 'description', label: '用途' },
      { key: 'updateTime', label: '更新时间' },
    ],
    detail: [],
    fields: [
      { key: 'name', label: '分类名称', required: true, length: 120 },
      { key: 'dictCode', label: '字典编码', required: true, length: 64 },
      { key: 'status', label: '状态', type: 'status' },
      { key: 'description', label: '用途', type: 'textarea', length: 10000 },
    ],
  },
  items: {
    name: '字典项', title: '字典项管理', description: '停用项退出新建表单选项，已有记录保留原显示值。',
    search: '显示名称或存储值', titleKey: 'label',
    columns: [
      { key: 'label', label: '显示名称' }, { key: 'itemCode', label: '存储值' },
      { key: 'sortOrder', label: '显示序号' }, { key: 'status', label: '状态' },
    ],
    detail: [{ key: 'updateTime', label: '更新时间' }],
    fields: [
      { key: 'label', label: '显示名称', required: true, length: 120 },
      { key: 'itemCode', label: '存储值', required: true, length: 64 },
      { key: 'sortOrder', label: '显示序号', type: 'number' },
      { key: 'status', label: '状态', type: 'status' },
    ],
  },
}

export function listPath(kind: Kind, parentId: string) {
  return kind === 'items' ? `/system/dictionaries/${parentId}/items` : `/system/${kind}`
}

export function systemResource(kind: Kind, parentId: string) {
  switch (kind) {
    case 'departments': return departmentApi
    case 'users': return userApi
    case 'dictionaries': return dictionaryApi
    case 'items': return dictionaryApi.items(parentId)
  }
}

export function listRecords(kind: Kind, parentId: string, params: ListParams) {
  return systemResource(kind, parentId).list(params)
}

export function rawValue(record: SystemRecord, key: string): unknown {
  return Object.getOwnPropertyDescriptor(record, key)?.value
}
export function recordValue(record: SystemRecord, key: string) {
  const raw = rawValue(record, key)
  if (key === 'status' && typeof raw === 'string') return statusLabels[raw] ?? raw
  if (key === 'updateTime' && typeof raw === 'string') return formatTime(raw)
  if (typeof raw === 'boolean') return raw ? '是' : '否'
  if (raw === '' || raw === null || raw === undefined) return '—'
  return String(raw)
}

export function fieldValues(kind: Kind, current?: SystemRecord): FormValues {
  return Object.fromEntries(profiles[kind].fields.map(field => {
    const value = current ? rawValue(current, field.key) : undefined
    const initial = field.type === 'status' ? 'ACTIVE' : field.type === 'number' ? '0' : ''
    return [field.key, value == null ? initial : String(value)]
  }))
}

export function assignedRoles(record?: SystemRecord): RoleOption[] {
  if (record && 'directRoles' in record) return record.directRoles
  if (record && 'roles' in record) return record.roles
  return []
}

export function roleChoices(available: RoleOption[], assigned: RoleOption[]) {
  const ids = new Set(available.map(role => role.id))
  return [...available, ...assigned.filter(role => !ids.has(role.id))]
}

export function passwordErrors(password: string, confirmation: string, field: 'initialPassword' | 'newPassword') {
  const errors: Record<string, string> = {}
  if (!password.trim() || password.length < 8 || new TextEncoder().encode(password).length > 72) {
    errors[field] = '密码至少 8 个字符，UTF-8 编码最长 72 字节'
  }
  if (password !== confirmation) errors.confirmation = '两次输入的密码不一致'
  return errors
}

export async function saveRecord(
  kind: Kind, parentId: string, current: SystemRecord | undefined, fields: FormValues, initialPassword = '',
  roleIds?: EntityId[], systemAdmin = false,
): Promise<User | undefined> {
  const status: EnabledStatus = fields.status === 'DISABLED' ? 'DISABLED' : 'ACTIVE'
  const version = current?.version
  switch (kind) {
    case 'departments': {
      const data = {
        parentId: fields.parentId || null, name: fields.name.trim(), deptNo: fields.deptNo.trim(),
        leaderId: fields.leaderId || null, status, sortOrder: Number(fields.sortOrder || '0'),
        description: fields.description, version, roleIds,
      }
      if (current) await departmentApi.update(current.id, data)
      else await departmentApi.create(data)
      break
    }
    case 'users': {
      const data = {
        displayName: fields.displayName.trim(), departmentId: fields.departmentId,
        jobTitle: fields.jobTitle, phone: fields.phone, email: fields.email.trim(),
        systemAdmin, roleIds,
      }
      return current ? userApi.update(current.id, { ...data, version }) : userApi.create({ ...data, initialPassword })
    }
    case 'dictionaries': {
      const data = { name: fields.name.trim(), dictCode: fields.dictCode.trim(), status, description: fields.description, version }
      if (current) await dictionaryApi.update(current.id, data)
      else await dictionaryApi.create(data)
      break
    }
    case 'items': {
      const data = {
        label: fields.label.trim(), itemCode: fields.itemCode.trim(), status,
        sortOrder: Number(fields.sortOrder || '0'), version,
      }
      const api = dictionaryApi.items(parentId)
      if (current) await api.update(current.id, data)
      else await api.create(data)
      break
    }
  }
}
