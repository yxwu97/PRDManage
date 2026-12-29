<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { roleApi, SYSTEM_ADMIN_ROLE, type Role, type RoleQuery } from '../../../api/role'
import BusinessResults from '../../../components/common/BusinessResults.vue'
import DetailsDrawer from '../../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import { useRecordDrawerReturn } from '../../../composables/usePageReturn'
import ExportDialog from '../../../components/common/ExportDialog.vue'
import ListFilters from '../../../components/common/ListFilters.vue'
import ModalPanel from '../../../components/common/ModalPanel.vue'
import StatusLabel from '../../../components/common/StatusLabel.vue'
import { useBusinessList } from '../../../composables/useBusinessList'
import { useFormFeedback } from '../../../composables/useFormFeedback'
import { useListState } from '../../../composables/useListState'
import { useNotice } from '../../../composables/useNotice'
import { permissionsPath, rolesPath } from '../accessNavigation'
import ReviewRoles from './ReviewRoles.vue'
import { useSessionStore } from '../../../stores/session'
import RoleRecord from './RoleRecord.vue'

const session = useSessionStore()
const review = ref(false)
const route = useRoute()
const { state, query, reset, changeSize } = useListState(rolesPath, { q: '', roleSource: '', status: '' })
const filters = computed(() => ({
  q: state.filters.q.trim() || undefined,
  roleSource: (state.filters.roleSource || undefined) as RoleQuery['roleSource'],
  status: (state.filters.status || undefined) as RoleQuery['status'],
}))
const { rows, loading, failure, total, load } = useBusinessList(state, filters, roleApi.list)
const { notify } = useNotice()
const exportOpen = ref(false)
const open = ref(false)
const selected = ref<Role>()
const drawerResult = useRecordDrawerReturn('role-overview', 'role', open, selected,
  roleApi.get)
const actionOpen = ref(false)
const action = ref<{ role: Role; type: 'delete' | 'disable' | 'enable' }>()
const actionTitle = computed(() => ({ delete: '删除角色', disable: '停用角色', enable: '启用角色' })[action.value?.type ?? 'delete'])
const { pending, failure: actionFailure, submit } = useFormFeedback()

function details(role: Role) {
  selected.value = role
  open.value = true
}

function confirm(role: Role, type: 'delete' | 'disable' | 'enable') {
  actionFailure.value = ''
  action.value = { role, type }
  actionOpen.value = true
}

function apply() {
  return submit(async () => {
    if (!action.value) return
    const { role, type } = action.value
    if (type === 'delete') await roleApi.remove(role.id, role.version)
    else await roleApi.setEnabled(role.id, role.version, type === 'enable')
    notify(`${actionTitle.value}成功`)
    actionOpen.value = false
    await load()
  })
}
</script>
<template>
  <nav v-if="session.user?.monthlyReviewEnabled" class="actions" aria-label="角色分类">
    <button type="button" class="button" :class="{primary: !review}" :aria-pressed="!review" @click="review=false">权限角色</button>
    <button type="button" class="button" :class="{primary: review}" :aria-pressed="review" @click="review=true">绩效角色</button>
  </nav>
  <ReviewRoles v-if="review && session.user?.monthlyReviewEnabled" />
  <template v-else>
  <div class="actions page-actions">
    <RouterLink class="button primary" :to="rolesPath + '/new'">新建角色</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">角色名称或编号
      <input v-model="state.draft.q" type="search" maxlength="120" placeholder="输入角色名称或编号" />
    </label>
    <label class="filter-field">角色来源
      <select v-model="state.draft.roleSource">
        <option value="">全部来源</option><option value="BUILTIN">系统预置</option><option value="CUSTOM">自定义</option>
      </select>
    </label>
    <label class="filter-field">状态
      <select v-model="state.draft.status">
        <option value="">全部状态</option><option value="ACTIVE">启用</option><option value="DISABLED">停用</option>
      </select>
    </label>
  </ListFilters>
  <BusinessResults title="角色清单" v-bind="{ total, pageNum: state.pageNum, pageSize: state.pageSize, loading, failure }"
    @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions><button class="button" type="button" @click="exportOpen = true">导出</button></template>
    <table class="role-list">
      <thead><tr>
        <th scope="col" class="table-name">角色名称</th><th scope="col">角色编号</th><th scope="col">来源</th>
        <th scope="col">状态</th><th scope="col">直接用户</th><th scope="col">分配部门</th>
        <th scope="col" class="table-summary">说明</th><th scope="col">操作</th>
      </tr></thead>
      <tbody>
        <tr v-for="role in rows" :key="role.id">
          <td class="table-name"><button class="text-button" type="button" @click="details(role)">{{ role.name }}</button></td>
          <td class="mono">{{ role.roleCode }}</td>
          <td>{{ role.roleSource === 'BUILTIN' ? '系统预置' : '自定义' }}</td>
          <td><StatusLabel :status="role.status" /></td>
          <td>{{ role.directUserCount }}</td><td>{{ role.departmentCount }}</td>
          <td class="table-summary">{{ role.description || '—' }}</td>
          <td><div class="actions role-actions">
            <RouterLink class="text-button" :to="rolesPath + '/' + role.id">详情</RouterLink>
            <template v-if="role.roleCode !== SYSTEM_ADMIN_ROLE">
              <RouterLink class="text-button" :to="rolesPath + '/' + role.id + '/edit'">编辑</RouterLink>
              <RouterLink class="text-button" :to="rolesPath + '/' + role.id + '/members'">分配成员</RouterLink>
            </template>
            <RouterLink class="text-button" :to="{ path: permissionsPath, query: { roleId: role.id, from: route.fullPath } }">
              {{ role.roleCode === SYSTEM_ADMIN_ROLE ? '查看权限' : '配置权限' }}
            </RouterLink>
            <template v-if="role.roleSource === 'CUSTOM'">
              <button v-if="role.status === 'ACTIVE'" class="text-button" type="button" @click="confirm(role, 'disable')">停用</button>
              <button v-else class="text-button" type="button" @click="confirm(role, 'enable')">启用</button>
              <button class="text-button danger" type="button" @click="confirm(role, 'delete')">删除</button>
            </template>
          </div></td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="open" :title="selected?.name ?? '角色详情'">
    <LoadFeedback :loading="drawerResult.loading.value" :failure="drawerResult.failure.value" @retry="drawerResult.reload">
      <RoleRecord v-if="selected" :role="selected" />
    </LoadFeedback>
    <template #footer><RouterLink v-if="selected" class="button" :to="rolesPath + '/' + selected.id">完整详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="roles" :filters="filters" :page-num="state.pageNum" :page-size="state.pageSize" />
  <ModalPanel v-model="actionOpen" :title="actionTitle" :dismissible="!pending">
    <p v-if="action">确认{{ actionTitle }}「{{ action.role.name }}」？</p>
    <p v-if="actionFailure" class="inline-error" role="alert">{{ actionFailure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="actionOpen = false">取消</button>
      <button class="button primary" type="button" :disabled="pending" @click="apply">确认</button>
    </template>
  </ModalPanel>
  </template>
</template>
<style scoped>
.role-list .table-name { width: 170px; min-width: 125px; max-width: 170px; }
.role-actions { flex-wrap: nowrap; }
</style>
