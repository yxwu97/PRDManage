<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { permissionApi, type PermissionModule } from '../../../api/permission'
import { allPages } from '../../../api/rd'
import { roleApi, type RoleOption } from '../../../api/role'
import BusinessResults from '../../../components/common/BusinessResults.vue'
import ExportDialog from '../../../components/common/ExportDialog.vue'
import ListFilters from '../../../components/common/ListFilters.vue'
import { useBusinessList } from '../../../composables/useBusinessList'
import { describeError } from '../../../composables/useFormFeedback'
import { useListState } from '../../../composables/useListState'
import { isDecimalString } from '../../../utils/decimalString'
import { authorizationBackLabel, authorizationReturn, permissionsPath, rolesPath } from '../accessNavigation'
import PermissionTable from './PermissionTable.vue'

const route = useRoute()
const roleId = isDecimalString(route.query.roleId) && route.query.roleId !== '0' ? route.query.roleId : ''
const back = route.query.from && authorizationReturn(route.query.from, rolesPath)
const { state, query, reset, changeSize } = useListState(permissionsPath + ':' + roleId, { roleId, moduleCode: '' })
const filters = computed(() => ({ roleId: state.filters.roleId || undefined, moduleCode: state.filters.moduleCode || undefined }))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, permissionApi.matrix)
const roles = ref<RoleOption[]>([])
const modules = ref<PermissionModule[]>([])
const optionsError = ref('')
const exportOpen = ref(false)

async function loadOptions() {
  optionsError.value = ''
  try {
    const [roleOptions, catalog] = await Promise.all([allPages(roleApi.list), permissionApi.catalog()])
    roles.value = roleOptions
    modules.value = catalog
  } catch (error) {
    optionsError.value = describeError(error)
  }
}
onMounted(loadOptions)
</script>
<template>
  <RouterLink v-if="back" class="back-link" :to="back">‹ {{ authorizationBackLabel(back) }}</RouterLink>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">当前角色
      <select v-model="state.draft.roleId">
        <option value="">全部角色</option>
        <option v-for="role in roles" :key="role.id" :value="role.id">{{ role.name }} · {{ role.roleCode }}</option>
      </select>
    </label>
    <label class="filter-field">业务模块
      <select v-model="state.draft.moduleCode">
        <option value="">全部模块</option>
        <option v-for="module in modules" :key="module.code" :value="module.code">{{ module.label }}</option>
      </select>
    </label>
    <button v-if="optionsError" class="text-button" type="button" @click="loadOptions">筛选选项加载失败，重试</button>
  </ListFilters>
  <BusinessResults title="角色权限矩阵" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @page="state.pageNum = $event" @size="changeSize" @retry="load">
    <template #actions>
      <span class="muted">✓ 已授权　— 未授权</span>
      <button class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <PermissionTable :rows="rows" :from="route.fullPath" />
  </BusinessResults>
  <section class="surface permission-rules">
    <h2>授权规则</h2>
    <p>用户有效角色由直接角色与所属部门角色合并。多个角色的操作权限取并集，数据范围取对应查看权限中的最宽范围。</p>
  </section>
  <ExportDialog v-model="exportOpen" resource="role-permissions" :filters="filters" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.permission-rules { margin-top: 16px; padding: 16px; }
.permission-rules p { margin: 6px 0 0; color: var(--muted); }
</style>
