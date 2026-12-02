<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { taskApi, type ActiveTaskSummary, type Project, type Task, type TaskQuery } from '../../api/rd'
import type { EntityId } from '../../utils/decimalString'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import ListFilters from '../../components/common/ListFilters.vue'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import { dateFrom } from '../issue/presentation'
import RdProjectSelect from './RdProjectSelect.vue'
import TaskPredecessors from './TaskPredecessors.vue'
import TaskStatsBanner from './TaskStatsBanner.vue'
import { COMPLETED_TASK_STATUSES, UNCOMPLETED_TASK_STATUSES, idFrom, parseTaskStatuses, taskListSorts,
  taskStatuses, taskStatusFilterChoices } from './presentation'
import { useSessionStore } from '../../stores/session'

const props = defineProps<{ projects: Project[]; returning: boolean; refreshKey: number }>()
const emit = defineEmits<{ select: [Task]; selectProject: [EntityId] }>()
const session = useSessionStore()
const route = useRoute()
const { notify } = useNotice()
const params = ['mine', 'ownerId', 'ownerName', 'projectId', 'status', 'plannedEndBefore', 'packageId',
  'overdue', 'superOverdue', 'completedFrom', 'completedTo', 'unassignedOwner', 'visibleProjectOnly', 'activeProjectOnly', 'from']
const queryText = (name: string) => typeof route.query[name] === 'string' ? route.query[name] as string : ''
const external = params.map(name => name === 'status' ? parseTaskStatuses(route.query.status) : queryText(name))
const hasExternalFilters = external.some(Boolean)
const cacheKey = hasExternalFilters ? 'rd-tasks-' + JSON.stringify(external) : 'rd-tasks'
const ownerId = idFrom(route.query.ownerId) ?? ''
const ownerName = queryText('ownerName')
const ownerSeed = ownerId && ownerName ? { userId: ownerId, displayName: ownerName, userNo: '', departmentName: '' } : undefined
const defaultFilters = {
  q: '', mine: 'false', projectId: '', packageId: '', ownerId: '', status: '',
  plannedEndBefore: '', overdue: '', superOverdue: '', completedFrom: '', completedTo: '',
  unassignedOwner: '', visibleProjectOnly: '', activeProjectOnly: '',
}
const { state, query, changeSize, changeSort } = useListState(cacheKey, {
  ...defaultFilters,
  mine: route.query.mine === 'true' ? 'true' : 'false',
  projectId: idFrom(route.query.projectId) ?? '', packageId: idFrom(route.query.packageId) ?? '',
  ownerId,
  status: parseTaskStatuses(route.query.status),
  plannedEndBefore: dateFrom(queryText('plannedEndBefore')),
  overdue: queryText('overdue') === 'true' ? 'true' : '',
  superOverdue: queryText('superOverdue') === 'true' ? 'true' : '',
  completedFrom: dateFrom(queryText('completedFrom')), completedTo: dateFrom(queryText('completedTo')),
  unassignedOwner: queryText('unassignedOwner') === 'true' ? 'true' : '',
  visibleProjectOnly: queryText('visibleProjectOnly') === 'true' ? 'true' : '',
  activeProjectOnly: queryText('activeProjectOnly') === 'true' ? 'true' : '',
}, { reset: hasExternalFilters && !props.returning })
const filters = computed<TaskQuery>(() => ({
  q: state.filters.q.trim() || undefined, mine: state.filters.mine === 'true',
  projectId: state.filters.projectId || undefined, packageId: state.filters.packageId || undefined,
  ownerId: state.filters.ownerId || undefined, status: state.filters.status || undefined,
  plannedEndBefore: state.filters.plannedEndBefore || undefined,
  overdue: state.filters.overdue === 'true', superOverdue: state.filters.superOverdue === 'true',
  completedFrom: state.filters.completedFrom || undefined, completedTo: state.filters.completedTo || undefined,
  unassignedOwner: state.filters.unassignedOwner === 'true',
  visibleProjectOnly: state.filters.visibleProjectOnly === 'true', activeProjectOnly: state.filters.activeProjectOnly === 'true',
}))
const statusChoices = computed<Record<string, string>>(() => {
  const status = state.draft.status
  if (!status || Object.hasOwn(taskStatusFilterChoices, status)) return taskStatusFilterChoices
  const label = status.split(',').map(value => taskStatuses[value as keyof typeof taskStatuses]).join('、')
  return { ...taskStatusFilterChoices, [status]: label }
})
const { rows, total, loading, failure, load } = useBusinessList(state, filters, taskApi.list)
const statsKey = ref(0)
type TaskStat = keyof ActiveTaskSummary
const bannerChoice = ref<TaskStat>()
const presets = {
  activeProjectCount: {},
  activeTaskCount: {},
  completedTaskCount: { status: COMPLETED_TASK_STATUSES },
  uncompletedTaskCount: { status: UNCOMPLETED_TASK_STATUSES },
  overdueTaskCount: { status: UNCOMPLETED_TASK_STATUSES, overdue: 'true' },
} satisfies Record<TaskStat, Partial<typeof defaultFilters>>
const activeStat = computed(() => {
  const ordered = [bannerChoice.value, ...Object.keys(presets) as TaskStat[]]
  return ordered.find(key => key && Object.entries(bannerFilters(key))
    .every(([name, value]) => state.filters[name as keyof typeof defaultFilters] === value))
})
const exportOpen = ref(false)
const personDrawerOpen = ref(false)
const selectedPersonId = ref<EntityId | null>(null)
const checked = ref(new Set<EntityId>())
const canDelete = computed(() => session.can('RD_TASK', 'DELETE'))
const selectable = computed(() => canDelete.value ? rows.value.filter(row => !row.archived) : [])
const selected = computed(() => selectable.value.filter(row => checked.value.has(row.id)))
const allChecked = computed(() => selectable.value.length > 0 && selected.value.length === selectable.value.length)
const partlyChecked = computed(() => selected.value.length > 0 && !allChecked.value)
const deletion = ref<{ kind: 'single' | 'batch'; items: Task[] }>()
const deleteOpen = ref(false)
const removeFeedback = useFormFeedback()
const busy = removeFeedback.pending

watch([rows, filters, () => state.pageNum, () => state.pageSize, () => state.sort], () => checked.value.clear(), { flush: 'sync' })
watch(() => props.refreshKey, refresh)

function bannerFilters(stat: TaskStat) {
  return { ...defaultFilters, ...presets[stat], activeProjectOnly: 'true' }
}

function applyBannerFilter(stat: TaskStat) {
  bannerChoice.value = stat
  state.draft = bannerFilters(stat)
  query()
}

function reset() {
  state.draft = { ...defaultFilters }
  query()
}

function setOwner(owner: EntityId | null) {
  state.draft.ownerId = owner ?? ''
  if (owner) state.draft.unassignedOwner = ''
}

function showPerson(id: EntityId) {
  selectedPersonId.value = id
  personDrawerOpen.value = true
}

function taskLink(row: Task, edit = false) {
  return { path: `/tasks/${row.id}${edit ? '/edit' : ''}`, query: { from: route.fullPath } }
}

function canEdit(row: Task) {
  return session.can('RD_TASK', 'EDIT') && !row.archived
    && props.projects.find(project => project.id === row.projectId)?.status !== 'CLOSED'
}

function checkRow(id: EntityId, event: Event) {
  if ((event.target as HTMLInputElement).checked) checked.value.add(id)
  else checked.value.delete(id)
}

function checkPage(event: Event) {
  checked.value = new Set((event.target as HTMLInputElement).checked ? selectable.value.map(row => row.id) : [])
}

function confirmDelete(kind: 'single' | 'batch', items: Task[]) {
  if (busy.value || !canDelete.value || !items.length) return
  deletion.value = { kind, items }
  removeFeedback.failure.value = ''
  deleteOpen.value = true
}

function removeTasks() {
  const current = deletion.value
  if (!current) return
  return removeFeedback.submit(async () => {
    if (current.kind === 'batch') {
      const { deletedCount } = await taskApi.batchRemove(current.items.map(({ id, version }) => ({ id, version })))
      notify(`已删除 ${deletedCount} 个研发任务`)
    } else {
      const row = current.items[0]!
      await taskApi.remove(row.id, row.version)
      notify('研发任务已删除')
    }
    deleteOpen.value = false
    await refresh()
  })
}

function refresh() {
  checked.value.clear()
  statsKey.value++
  return load()
}
</script>
<template>
  <div class="actions page-actions">
    <RouterLink v-if="session.can('RD_TASK', 'CREATE')" class="button primary" :to="{ path: '/tasks/new', query: { projectId: filters.projectId, from: route.fullPath } }">新建任务</RouterLink>
  </div>
  <TaskStatsBanner :refresh-key="statsKey" :active="activeStat" @apply="applyBannerFilter" />
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">任务名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
    <label class="filter-field">范围<BusinessSelect v-model="state.draft.mine" :choices="{ false: '全部研发任务', true: '仅我参与的任务' }" /></label>
    <div class="filter-field"><label for="task-project">研发项目</label>
      <RdProjectSelect id="task-project" v-model="state.draft.projectId" :projects="projects" @update:model-value="state.draft.packageId = ''" />
    </div>
    <div class="filter-field"><label for="task-owner">责任人</label>
      <PersonSelect id="task-owner" include-inactive :seed="ownerSeed" :model-value="state.draft.ownerId || null" @update:model-value="setOwner" />
    </div>
    <label class="filter-field">任务状态<BusinessSelect v-model="state.draft.status" :choices="statusChoices" placeholder="全部状态" /></label>
    <label class="filter-field">预计完成早于<input type="date" v-model="state.draft.plannedEndBefore" /></label>
    <label class="filter-field">完成起始日<input v-model="state.draft.completedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">完成截止日<input v-model="state.draft.completedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="form-check"><input v-model="state.draft.overdue" type="checkbox" true-value="true" false-value="" />仅逾期</label>
    <label class="form-check"><input v-model="state.draft.superOverdue" type="checkbox" true-value="true" false-value="" />仅超级逾期</label>
    <label class="form-check"><input v-model="state.draft.unassignedOwner" type="checkbox" true-value="true" false-value=""
      @change="state.draft.unassignedOwner && (state.draft.ownerId = '')" />仅无责任人</label>
    <label class="form-check"><input v-model="state.draft.visibleProjectOnly" type="checkbox" true-value="true" false-value="" />仅可见项目任务</label>
    <label class="form-check"><input v-model="state.draft.activeProjectOnly" type="checkbox" true-value="true" false-value="" />仅在研项目任务</label>
  </ListFilters>
  <BusinessResults title="研发任务清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="refresh" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="taskListSorts" @update:model-value="changeSort" /></label>
      <button v-if="canDelete" class="button" type="button" :disabled="!selected.length || busy || loading"
        @click="confirmDelete('batch', selected)">删除{{ selected.length ? `（${selected.length}）` : '' }}</button>
      <button v-if="session.can('RD_TASK', 'EXPORT')" class="button" type="button" @click="exportOpen = true">导出任务</button>
    </template>
    <table>
      <thead><tr>
        <th v-if="canDelete" class="task-check"><input type="checkbox" aria-label="选择本页未归档研发任务"
          :checked="allChecked" :indeterminate.prop="partlyChecked" :disabled="!selectable.length || busy" @change="checkPage" /></th>
        <th>任务编号</th><th class="table-name">任务名称</th><th class="table-name">前置任务</th>
        <th class="table-name">研发项目</th><th class="table-name">任务包</th><th class="table-summary">责任人</th>
        <th class="table-summary">协助人</th><th class="table-summary">检查人</th><th>状态</th><th>预计完成</th><th>操作</th>
      </tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td v-if="canDelete" class="task-check"><input type="checkbox" :aria-label="`选择任务 ${row.name}`" :checked="checked.has(row.id)"
          :disabled="row.archived || busy" @change="checkRow(row.id, $event)" /></td>
        <td class="mono">{{ row.taskNo }}</td><td class="table-name"><button class="text-button" type="button" @click="emit('select', row)">{{ row.name }}</button></td>
        <td class="table-name"><TaskPredecessors :items="row.predecessors" /></td>
        <td class="table-name">
          <button v-if="row.projectName" class="text-button" type="button" @click="emit('selectProject', row.projectId)">{{ row.projectName }}</button>
          <span v-else>—</span>
        </td>
        <td class="table-name">{{ row.packageName || '—' }}</td><td class="table-summary"><OwnerLinks :owners="row.owners" @select="showPerson" /></td>
        <td class="table-summary"><OwnerLinks :owners="row.assistants" @select="showPerson" /></td>
        <td class="table-summary"><OwnerLinks :owners="row.reviewers" @select="showPerson" /></td>
        <td><BusinessStatus :status="row.status" :labels="taskStatuses" :archived="row.archived" /></td>
        <td class="table-date" :class="{ required: row.overdue }">{{ row.plannedEndDate || '—' }}</td>
        <td><div class="actions task-row-actions">
          <RouterLink class="text-button" :to="taskLink(row)">详情</RouterLink>
          <RouterLink v-if="canEdit(row)" class="text-button" :to="taskLink(row, true)">编辑</RouterLink>
          <button v-if="canDelete && !row.archived" class="text-button danger" type="button" :disabled="busy"
            @click="confirmDelete('single', [row])">删除</button>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <ModalPanel v-model="deleteOpen" :title="deletion?.kind === 'batch' ? '批量删除研发任务' : '删除研发任务'"
    :dismissible="!removeFeedback.pending.value">
    <p v-if="deletion?.kind === 'batch'">确认删除所选的 {{ deletion.items.length }} 个研发任务？</p>
    <p v-else-if="deletion" class="deletion-text">确认删除研发任务「{{ deletion.items[0]?.name }}」？</p>
    <p class="muted">任务的附件、文档和评论将一并删除。</p>
    <p v-if="removeFeedback.failure.value" class="inline-error" role="alert">{{ removeFeedback.failure.value }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="removeFeedback.pending.value" @click="deleteOpen = false">取消</button>
      <button class="button" type="button" :disabled="removeFeedback.pending.value" @click="removeTasks">删除</button>
    </template>
  </ModalPanel>
  <PersonDetailDrawer v-model="personDrawerOpen" :user-id="selectedPersonId" :from="route.fullPath" />
  <ExportDialog v-model="exportOpen" resource="tasks" :filters="{ ...filters }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.task-check { width: 36px; text-align: center; }
.task-row-actions { flex-wrap: nowrap; }
.deletion-text { overflow-wrap: anywhere; }
</style>
