import type { LocationQueryValue } from 'vue-router'
import type { EntityId } from '../../utils/decimalString'

export const rolesPath = '/system/roles'
export const permissionsPath = '/system/permissions'

export function authorizationReturn(
  value: LocationQueryValue | LocationQueryValue[] | undefined, fallback: string,
) {
  return typeof value === 'string'
    && /^\/system\/(?:roles|permissions|users|departments)(?:\/[1-9]\d*)?(?:\?[^#\\]*)?$/.test(value)
    ? value : fallback
}

export function authorizationBackLabel(path: string) {
  if (path.startsWith('/system/users/')) return '返回用户详情'
  if (path.startsWith('/system/departments/')) return '返回部门详情'
  if (path.startsWith(rolesPath + '/')) return '返回角色详情'
  return path.startsWith(permissionsPath) ? '返回权限管理' : '返回角色管理'
}

export function permissionModuleLink(roleId: EntityId, moduleCode: string, from: string) {
  return { path: `${permissionsPath}/${roleId}/${encodeURIComponent(moduleCode)}`, query: { from } }
}
