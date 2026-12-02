<script setup lang="ts">
import { actionLabels, scopeLabels, type Action, type PermissionRow } from '../../../api/permission'
import { SYSTEM_ADMIN_ROLE } from '../../../api/role'
import { permissionModuleLink } from '../accessNavigation'

defineProps<{ rows: PermissionRow[]; from: string; effective?: boolean }>()
const actionKeys = Object.keys(actionLabels) as Action[]
</script>
<template>
  <table class="permission-table">
    <thead><tr>
      <th v-if="!effective" scope="col" class="table-name role-column">角色</th>
      <th scope="col" class="table-name module-column">业务模块</th>
      <th scope="col" class="permission-cell">菜单可见</th>
      <th v-for="key in actionKeys" :key="key" scope="col" class="permission-cell">{{ actionLabels[key] }}</th>
      <th scope="col">数据范围</th>
      <th scope="col" :class="{ 'table-summary': effective }">{{ effective ? '来源角色' : '操作' }}</th>
    </tr></thead>
    <tbody>
      <tr v-for="row in rows" :key="(row.roleId ?? '') + ':' + row.moduleCode">
        <td v-if="!effective" class="table-name role-column">{{ row.roleName }}</td>
        <td class="table-name module-column">{{ row.moduleLabel }}</td>
        <td class="permission-cell">
          <span :class="{ granted: row.menuVisible }" :aria-label="row.menuVisible ? '已授权' : '未授权'">{{ row.menuVisible ? '✓' : '—' }}</span>
        </td>
        <td v-for="key in actionKeys" :key="key" class="permission-cell">
          <span :class="{ granted: row.actions.includes(key) }" :aria-label="row.actions.includes(key) ? '已授权' : '未授权'">{{ row.actions.includes(key) ? '✓' : '—' }}</span>
        </td>
        <td class="scope-cell">{{ scopeLabels[row.scopeCode] }}</td>
        <td v-if="effective" class="table-summary">
          <span v-if="!row.sourceRoles.length">—</span>
          <div v-else class="source-roles">
            <template v-for="role in row.sourceRoles" :key="role.id">
              <span v-if="role.roleCode === SYSTEM_ADMIN_ROLE">{{ role.name }}</span>
              <RouterLink v-else class="text-button" :to="permissionModuleLink(role.id, row.moduleCode, from)"
                :aria-label="'配置角色权限 · ' + role.name + ' · ' + row.moduleLabel">
                {{ role.name }} <small>配置</small>
              </RouterLink>
            </template>
          </div>
        </td>
        <td v-else class="scope-cell">
          <RouterLink v-if="row.roleId" class="text-button" :to="permissionModuleLink(row.roleId, row.moduleCode, from)">
            {{ row.roleCode === SYSTEM_ADMIN_ROLE ? '查看' : '配置' }}
          </RouterLink>
        </td>
      </tr>
    </tbody>
  </table>
</template>
<style scoped>
.permission-table .module-column, .permission-table .role-column { width: 145px; min-width: 110px; max-width: 145px; }
.permission-cell { text-align: center; }
.scope-cell { white-space: nowrap; }
.granted { color: var(--success); font-weight: 650; }
.source-roles { display: flex; flex-wrap: wrap; gap: 5px 10px; overflow-wrap: anywhere; }
.source-roles a { max-width: 100%; white-space: normal; overflow-wrap: anywhere; text-align: start; }
.source-roles small { white-space: nowrap; }
</style>
