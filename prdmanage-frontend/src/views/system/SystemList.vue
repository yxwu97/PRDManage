<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { allPages } from '../../api/rd'
import { roleApi, type RoleOption } from '../../api/role'
import {
  departmentApi, dictionaryApi, userApi, type Department, type DepartmentNode,
  type Dictionary, type DictionaryItem, type User,
} from '../../api/system'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import FormField from '../../components/common/FormField.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import StatusLabel from '../../components/common/StatusLabel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import RecordDetails from './RecordDetails.vue'
import RoleNames from './role/RoleNames.vue'
import { flattenDepartments } from './departmentOptions'
import { listPath, listRecords, passwordErrors, profiles, rawValue, recordValue, systemResource, type Choice, type Kind, type SystemRecord } from './systemResource'

type UserAction = 'disable' | 'enable' | 'reset'

const route = useRoute()
const router = useRouter()
const kind = route.meta.resource as Kind
const parentId = kind === 'items' ? String(route.params.id) : ''
const base = listPath(kind, parentId)
const profile = profiles[kind]
const usesRoles = kind === 'users' || kind === 'departments'
const roleOptions = ref<RoleOption[]>([])
const nameColumns = new Set([profile.titleKey, 'departmentName', 'parentId', 'leaderId'])
function columnClass(key: string) {
  if (kind === 'users' && key === 'displayName') return 'table-name user-name'
  if (kind === 'users' && key === 'departmentName') return 'table-name user-department'
  if (nameColumns.has(key)) return 'table-name'
  return ['description', 'jobTitle', 'directRoles', 'roles'].includes(key) ? 'table-summary' : undefined
}
const { state, query, reset, changeSize } = useListState(base, { q: '', status: '', departmentId: '', roleId: '' })
const tree = ref<DepartmentNode[]>([])
const departmentChoices = computed(() => flattenDepartments(tree.value).map(item => ({ value: item.id, label: item.label })))
const leaders = ref<Choice[]>([])
const collapsed = ref(new Set<string>())
const treeMode = computed(() => kind === 'departments' && !state.filters.q.trim() && !state.filters.status && !state.filters.roleId)
const rows = ref<SystemRecord[]>([])
const total = ref(0)
const loading = ref(true)
const failure = ref('')
const dictionary = ref<Dictionary>()
const drawerOpen = ref(false)
const drawerLoading = ref(false)
const drawerFailure = ref('')
const detail = ref<SystemRecord>()
const detailId = ref('')
const drawerTitle = computed(() => detail.value ? recordValue(detail.value, profile.titleKey) : `${profile.name}详情`)
const actionOpen = ref(false)
const action = ref<{ user: User; type: UserAction }>()
const actionTitle = computed(() => {
  if (action.value?.type === 'disable') return '停用账号'
  if (action.value?.type === 'enable') return '启用账号'
  return passwordActionTitle(action.value?.user)
})
const actionFormId = useId()
const newPassword = ref('')
const confirmation = ref('')
const { pending, failure: actionFailure, fields: actionFields, submit } = useFormFeedback()
const { notify } = useNotice()
let loadSeq = 0
let drawerSeq = 0

function visibleNodes(nodes: DepartmentNode[]): Department[] {
  return nodes.flatMap(node => [
    { ...node, createTime: '', updateTime: '' },
    ...(collapsed.value.has(node.id) ? [] : visibleNodes(node.children)),
  ])
}
const hierarchy = computed(() => new Map(flattenDepartments(tree.value).map(item => [item.id, item])))

async function loadLeaders(request: number) {
  const ids = [...new Set(rows.value.flatMap(row => 'leaderId' in row && row.leaderId ? [row.leaderId] : []))]
  const choices = await Promise.all(ids.map(async id => {
    const leader = await userApi.get(id)
    return { value: id, label: leader.displayName }
  }))
  if (request === loadSeq) leaders.value = choices
}

async function load() {
  const request = ++loadSeq
  loading.value = true
  failure.value = ''
  try {
    if (usesRoles) {
      const roles = kind === 'departments' ? allPages(roleApi.list) : roleApi.options()
      const [nextTree, nextRoles] = await Promise.all([departmentApi.tree(), roles])
      if (request !== loadSeq) return
      tree.value = nextTree
      roleOptions.value = nextRoles
    }
    if (kind === 'items') {
      const parent = await dictionaryApi.get(parentId)
      if (request !== loadSeq) return
      dictionary.value = parent
    }
    if (treeMode.value) {
      const visible = visibleNodes(tree.value)
      total.value = visible.length
      const offset = (state.pageNum - 1) * state.pageSize
      rows.value = visible.slice(offset, offset + state.pageSize)
    } else {
      const result = await listRecords(kind, parentId, {
        q: state.filters.q.trim() || undefined,
        status: state.filters.status || undefined,
        departmentId: state.filters.departmentId || undefined,
        roleId: state.filters.roleId || undefined,
        pageNum: state.pageNum, pageSize: state.pageSize,
      })
      if (request !== loadSeq) return
      rows.value = result.items
      total.value = result.total
    }
    const last = Math.max(1, Math.ceil(total.value / state.pageSize))
    if (state.pageNum > last) state.pageNum = last
    if (kind === 'departments') await loadLeaders(request)
  } catch (error) {
    if (request === loadSeq) failure.value = describeError(error)
  } finally {
    if (request === loadSeq) loading.value = false
  }
}
watch([() => state.filters, () => state.pageNum, () => state.pageSize, collapsed], load, { immediate: true })

function display(row: SystemRecord, key: string) {
  const value = recordValue(row, key)
  if (key === 'leaderId') return leaders.value.find(option => option.value === value)?.label ?? value
  if (key === 'parentId') return hierarchy.value.get(value)?.node.name ?? value
  return value
}
function toggleDepartment(id: string) {
  const next = new Set(collapsed.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  collapsed.value = next
}

async function openDetail(id: string) {
  const request = ++drawerSeq
  detailId.value = id
  detail.value = undefined
  drawerFailure.value = ''
  drawerLoading.value = true
  drawerOpen.value = true
  try {
    const value = await systemResource(kind, parentId).get(id)
    if (request === drawerSeq) detail.value = value
  } catch (error) {
    if (request === drawerSeq) drawerFailure.value = describeError(error)
  } finally {
    if (request === drawerSeq) drawerLoading.value = false
  }
}
watch(drawerOpen, open => {
  if (!open) detail.value = undefined
})
function passwordActionTitle(user?: User) {
  return user?.passwordSet ? '重置密码' : '设置密码'
}
function showUserAction(row: SystemRecord, type: UserAction) {
  if (!('passwordSet' in row)) return
  action.value = { user: row, type }
  actionFailure.value = ''
  actionFields.value = {}
  actionOpen.value = true
}
function applyUserAction() {
  return submit(async () => {
    if (!action.value) return
    const { user, type } = action.value
    if (type === 'reset') {
      actionFields.value = passwordErrors(newPassword.value, confirmation.value, 'newPassword')
      if (Object.keys(actionFields.value).length) return
      await userApi.reset(user.id, user.version, newPassword.value)
    } else {
      await userApi[type](user.id, user.version)
    }
    notify(`${actionTitle.value}成功`)
    actionOpen.value = false
    await load()
  })
}
watch(actionOpen, open => {
  if (!open) {
    newPassword.value = ''
    confirmation.value = ''
    action.value = undefined
  }
})

async function toggleItem(row: SystemRecord) {
  if (!('itemCode' in row)) return
  const { id, version, itemCode, label, status, sortOrder } = row as DictionaryItem
  try {
    await dictionaryApi.items(parentId).update(id, { version, itemCode, label, sortOrder, status: status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE' })
    notify(status === 'ACTIVE' ? '字典项已停用' : '字典项已启用')
    await load()
  } catch (error) {
    notify(describeError(error))
  }
}
async function fullDetails() {
  drawerOpen.value = false
  await router.push(`${base}/${detailId.value}`)
}
</script>

<template>
  <RouterLink v-if="kind === 'items'" class="back-link" to="/system/dictionaries">‹ 返回字典分类</RouterLink>
  <div class="actions page-actions">
    <RouterLink class="button primary" :to="base + '/new'">新建{{ profile.name }}</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">{{ profile.search }}
      <input v-model="state.draft.q" type="search" maxlength="120" :placeholder="'输入' + profile.search" />
    </label>
    <label v-if="kind === 'users'" class="filter-field">所属部门
      <select v-model="state.draft.departmentId">
        <option value="">全部部门</option>
        <option v-for="dept in departmentChoices" :key="dept.value" :value="dept.value">{{ dept.label }}</option>
      </select>
    </label>
    <label v-if="usesRoles" class="filter-field">角色
      <select v-model="state.draft.roleId">
        <option value="">全部角色</option>
        <option v-for="role in roleOptions" :key="role.id" :value="role.id">
          {{ role.name }}{{ role.status === 'DISABLED' ? '（已停用）' : '' }}
        </option>
      </select>
    </label>
    <label class="filter-field">{{ kind === 'users' ? '账号状态' : '状态' }}
      <select v-model="state.draft.status">
        <option value="">全部状态</option>
        <option value="ACTIVE">启用</option>
        <option value="DISABLED">停用</option>
      </select>
    </label>
  </ListFilters>
  <section class="surface table-surface">
    <header class="table-heading">
      <div>
        <h2>{{ dictionary ? dictionary.name + ' · 字典项' : kind === 'dictionaries' ? '字典分类' : profile.name + '清单' }}</h2>
        <p v-if="kind === 'items'">
          <template v-if="dictionary?.dictCode">{{ dictionary.dictCode }} · </template>{{ profile.description }}
        </p>
      </div>
      <span>共 {{ total }} 条</span>
    </header>
    <LoadFeedback :loading="loading" :failure="failure" :empty="rows.length === 0" @retry="load">
      <div class="table-scroll">
        <table :class="{ 'users-table': kind === 'users' }">
          <thead><tr>
            <th v-for="column in profile.columns" :key="column.key" scope="col" :class="columnClass(column.key)">{{ column.label }}</th>
            <th scope="col" :class="{ 'user-actions': kind === 'users' }">操作</th>
          </tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td v-for="column in profile.columns" :key="column.key" :class="columnClass(column.key)">
                <span v-if="column.key === profile.titleKey" class="record-name"
                  :style="{ paddingInlineStart: treeMode ? (hierarchy.get(row.id)?.depth ?? 0) * 15 + 'px' : undefined }">
                  <button v-if="treeMode && hierarchy.get(row.id)?.node.children.length" class="tree-toggle text-button"
                    :aria-expanded="!collapsed.has(row.id)" :aria-label="(collapsed.has(row.id) ? '展开' : '折叠') + recordValue(row, column.key)"
                    @click="toggleDepartment(row.id)">{{ collapsed.has(row.id) ? '▸' : '▾' }}</button>
                  <span v-else-if="treeMode && hierarchy.get(row.id)?.depth" class="muted" aria-hidden="true">↳</span>
                  <button class="text-button" @click="openDetail(row.id)">{{ recordValue(row, column.key) }}</button>
                </span>
                <template v-else-if="column.key === 'status' && 'passwordSet' in row && row.status === 'ACTIVE'">
                  <span class="status-label" data-status="ACTIVE">已启用</span>
                  <span v-if="!row.passwordSet" class="muted"> / 未设密</span>
                </template>
                <StatusLabel v-else-if="column.key === 'status'" :status="String(rawValue(row, column.key))" />
                <RoleNames v-else-if="column.key === 'directRoles' && 'directRoles' in row" :direct="row.directRoles" :inherited="row.inheritedRoles" />
                <RoleNames v-else-if="column.key === 'roles' && 'roles' in row" :direct="row.roles" />
                <span v-else :class="{ mono: ['deptNo', 'userNo', 'dictCode', 'itemCode'].includes(column.key) }">
                  {{ display(row, column.key) }}
                </span>
              </td>
              <td :class="{ 'user-actions': kind === 'users' }">
                <div class="actions record-actions">
                  <RouterLink class="text-button" :to="base + '/' + row.id">详情</RouterLink>
                  <RouterLink class="text-button" :to="base + '/' + row.id + '/edit'">编辑</RouterLink>
                  <RouterLink v-if="kind === 'departments'" class="text-button"
                    :to="{ path: base + '/new', query: { parentId: row.id } }">新建子部门</RouterLink>
                  <RouterLink v-if="kind === 'dictionaries'" class="text-button" :to="base + '/' + row.id + '/items'">字典项</RouterLink>
                  <template v-if="'passwordSet' in row">
                    <button v-if="row.status === 'DISABLED'" type="button" class="text-button" @click="showUserAction(row, 'enable')">启用</button>
                    <template v-else>
                      <button type="button" class="text-button" @click="showUserAction(row, 'reset')">{{ passwordActionTitle(row) }}</button>
                      <button type="button" class="text-button danger" @click="showUserAction(row, 'disable')">停用</button>
                    </template>
                  </template>
                  <button v-if="kind === 'items'" class="text-button" type="button" @click="toggleItem(row)">
                    {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </LoadFeedback>
    <ListPager :total="total" :page-num="state.pageNum" :page-size="state.pageSize" @page="state.pageNum = $event" @size="changeSize" />
  </section>
  <DetailsDrawer v-model="drawerOpen" :title="drawerTitle">
    <LoadFeedback :loading="drawerLoading" :failure="drawerFailure" @retry="openDetail(detailId)">
      <RecordDetails v-if="detail" :kind="kind" :record="detail" :departments="departmentChoices" :leaders="leaders" />
    </LoadFeedback>
    <template #footer><button v-if="detail" class="button" @click="fullDetails">完整详情</button></template>
  </DetailsDrawer>
  <ModalPanel v-model="actionOpen" :title="actionTitle" :dismissible="!pending">
    <form :id="actionFormId" class="user-action-form" @submit.prevent="applyUserAction">
      <p>{{ action?.user.displayName }} · <span class="mono">{{ action?.user.userNo }}</span></p>
      <template v-if="action?.type === 'reset'">
        <p v-if="action.user.passwordSet" class="muted">重置后旧会话失效，用户需使用新密码重新登录。</p>
        <FormField v-slot="{ id: controlId, descriptionId }" label="新密码" :error="actionFields.newPassword" required>
          <input :id="controlId" v-model="newPassword" type="password" autocomplete="new-password" maxlength="72"
            required :aria-describedby="descriptionId" />
        </FormField>
        <FormField v-slot="{ id: controlId, descriptionId }" label="确认新密码" :error="actionFields.confirmation" required>
          <input :id="controlId" v-model="confirmation" type="password" autocomplete="new-password" maxlength="72"
            required :aria-describedby="descriptionId" />
        </FormField>
      </template>
      <p v-if="action?.type === 'disable'" class="muted">停用后该账号无法登录，已建立的会话随即失效。</p>
      <p v-if="actionFailure" class="inline-error" role="alert">{{ actionFailure }}</p>
    </form>
    <template #footer>
      <button type="button" class="button" :disabled="pending" @click="actionOpen = false">取消</button>
      <button type="submit" :form="actionFormId" class="button primary" :disabled="pending">确认{{ actionTitle }}</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.record-name { display: inline-flex; align-items: center; gap: 5px; max-width: 100%; }
.record-name .text-button { min-width: 0; }
.users-table .user-name { width: 130px; min-width: 85px; max-width: 130px; }
.users-table .user-department { width: 170px; min-width: 105px; max-width: 170px; }
.users-table .user-actions { width: 230px; min-width: 195px; white-space: nowrap; }
.users-table .user-actions .actions { flex-wrap: nowrap; }
.record-actions { flex-wrap: nowrap; }
.tree-toggle { flex: none; padding-inline: 3px; }
.user-action-form { display: grid; gap: 12px; }
.user-action-form p { margin: 0; }
</style>
