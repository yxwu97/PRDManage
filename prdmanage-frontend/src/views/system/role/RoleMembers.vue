<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { roleApi, SYSTEM_ADMIN_ROLE, type Role, type RoleMembers } from '../../../api/role'
import { departmentApi, userApi, type DepartmentNode } from '../../../api/system'
import BusinessResults from '../../../components/common/BusinessResults.vue'
import ListFilters from '../../../components/common/ListFilters.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import StatusLabel from '../../../components/common/StatusLabel.vue'
import { useBusinessList } from '../../../composables/useBusinessList'
import { describeError, useFormFeedback } from '../../../composables/useFormFeedback'
import { useListState } from '../../../composables/useListState'
import { useNotice } from '../../../composables/useNotice'
import { authorizationBackLabel, authorizationReturn, rolesPath } from '../accessNavigation'
import { flattenDepartments } from '../departmentOptions'

const route = useRoute()
const router = useRouter()
const id = String(route.params.id)
const back = authorizationReturn(route.query.from, rolesPath)
const { state, query, reset, changeSize } = useListState(rolesPath + '/' + id + '/members', { q: '' })
const filters = computed(() => ({ q: state.filters.q.trim() || undefined }))
const { rows, total, loading: loadingUsers, failure: userFailure, load: loadUsers } = useBusinessList(state, filters, userApi.list)
const role = ref<Role>()
const departments = ref<DepartmentNode[]>([])
const choices = computed(() => flattenDepartments(departments.value))
const selected = ref<RoleMembers>()
const loading = ref(false)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const record = await roleApi.get(id)
    role.value = record
    if (record.roleCode !== SYSTEM_ADMIN_ROLE) {
      const [members, tree] = await Promise.all([roleApi.members(id), departmentApi.tree()])
      selected.value = members
      departments.value = tree
    }
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function canChange(entityId: string, status: string, ids: string[]) {
  return !pending.value && (ids.includes(entityId) || (status === 'ACTIVE' && role.value?.status === 'ACTIVE'))
}

function save() {
  return submit(async () => {
    if (!selected.value || role.value?.roleCode === SYSTEM_ADMIN_ROLE) return
    await roleApi.saveMembers(id, selected.value)
    notify('角色成员分配已保存')
    await router.push(back)
  })
}
</script>
<template>
  <RouterLink class="back-link" :to="back">‹ {{ authorizationBackLabel(back) }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <p v-if="role?.roleCode === SYSTEM_ADMIN_ROLE" class="muted">系统管理员仅可在用户管理中直接分配。</p>
    <div v-if="role && selected" class="member-editor">
      <section class="surface edit-surface member-departments">
        <h2>分配角色成员</h2>
        <p class="role-caption">{{ role.name }} · <span class="mono">{{ role.roleCode }}</span></p>
        <fieldset>
          <legend>分配到部门</legend>
          <label v-for="dept in choices" :key="dept.id" class="form-check">
            <input v-model="selected.departmentIds" type="checkbox" :value="dept.id"
              :disabled="!canChange(dept.id, dept.node.status, selected.departmentIds)" />
            <span>{{ dept.label }} <small class="mono muted">{{ dept.node.deptNo }}</small></span>
          </label>
          <p v-if="!choices.length" class="muted">暂无部门</p>
        </fieldset>
        <p v-if="fields.departmentIds" class="field-error">{{ fields.departmentIds }}</p>
      </section>
      <ListFilters @query="query" @reset="reset">
        <label class="filter-field">姓名或账号
          <input v-model="state.draft.q" type="search" maxlength="120" placeholder="输入姓名或登录账号" />
        </label>
      </ListFilters>
      <BusinessResults title="直接分配给用户" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
        :loading="loadingUsers" :failure="userFailure" @page="state.pageNum = $event" @size="changeSize" @retry="loadUsers">
        <template #actions><span class="muted">已选 {{ selected.userIds.length }} 人</span></template>
        <table class="member-users">
          <thead><tr><th scope="col">直接分配</th><th scope="col" class="table-name">姓名</th><th scope="col">登录账号</th>
            <th scope="col" class="table-name">所属部门</th><th scope="col">账户状态</th><th scope="col">部门继承</th></tr></thead>
          <tbody>
            <tr v-for="user in rows" :key="user.id">
              <td><input v-model="selected.userIds" type="checkbox" :value="user.id" :aria-label="'直接分配给' + user.displayName"
                :disabled="!canChange(user.id, user.status, selected.userIds)" /></td>
              <td class="table-name">{{ user.displayName }}</td><td class="mono">{{ user.userNo }}</td>
              <td class="table-name">{{ user.departmentName }}</td><td><StatusLabel :status="user.status" /></td>
              <td class="table-summary">{{ selected.departmentIds.includes(user.departmentId) ? '通过' + user.departmentName + '继承' : '—' }}</td>
            </tr>
          </tbody>
        </table>
      </BusinessResults>
      <p v-if="fields.userIds" class="field-error">{{ fields.userIds }}</p>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <footer class="form-actions">
        <RouterLink :to="back" class="button">取消</RouterLink>
        <button class="button primary" type="button" :disabled="pending" @click="save">保存分配</button>
      </footer>
    </div>
  </LoadFeedback>
</template>
<style scoped>
.member-editor { display: grid; gap: 14px; }
.member-editor .form-actions { margin-top: 0; }
.role-caption { margin-bottom: 14px; overflow-wrap: anywhere; }
.member-departments fieldset { padding: 10px 14px; border: 1px solid var(--border); overflow: auto; max-height: 270px; }
.member-departments span { overflow-wrap: anywhere; }
.member-users .table-name { width: 175px; min-width: 100px; max-width: 175px; }
</style>
