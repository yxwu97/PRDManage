<script setup lang="ts">
import { computed, onMounted, onScopeDispose, reactive, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { packageApi, taskApi, type PackageWrite, type Project, type Role, type TaskPackage,
  type TaskQuery, type UnpackagedTaskSummary } from '../../api/rd'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import type { EntityId } from '../../utils/decimalString'
import { idFrom, packageDeleteMessage, parseTaskStatuses, roleLabels, taskStatuses, taskStatusFilterChoices } from './presentation'
import TaskPredecessors from './TaskPredecessors.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ project: Project }>()
const emit = defineEmits<{ changed: [] }>()
const route = useRoute()
const router = useRouter()
const writable = computed(() => !props.project.archived && props.project.status !== 'CLOSED')
const canEditPackage = computed(() => writable.value && session.can('RD_PROJECT', 'EDIT'))
const canDeletePackage = computed(() => !props.project.archived && session.can('RD_PROJECT', 'DELETE'))
const packages = useListState('rd-packages-' + props.project.id, {})
const participantRoles = { OWNER: roleLabels.OWNER, ASSISTANT: roleLabels.ASSISTANT, REVIEWER: roleLabels.REVIEWER }
const defaults = { q: '', participantRole: '', participantId: '', status: '', overdue: '', packageId: '', unpackaged: '' }
const unpackagedName = '无任务包关联的任务'
const initialFilters = {
  q: typeof route.query.q === 'string' ? route.query.q : '',
  participantRole: typeof route.query.participantRole === 'string' && Object.hasOwn(participantRoles, route.query.participantRole)
    ? route.query.participantRole : '',
  participantId: idFrom(route.query.participantId) ?? '',
  status: parseTaskStatuses(route.query.status),
  overdue: route.query.overdue === 'true' ? 'true' : '',
  packageId: idFrom(route.query.packageId) ?? '',
  unpackaged: route.query.unpackaged === 'true' && !idFrom(route.query.packageId) ? 'true' : '',
}
const tasks = useListState('rd-project-tasks-' + props.project.id, initialFilters)
if (Object.entries(initialFilters).some(([key, value]) => tasks.state.filters[key as keyof typeof defaults] !== value)) tasks.reset()

const taskFilters = computed<TaskQuery>(() => {
  const filter = tasks.state.filters
  return {
    q: filter.q.trim() || undefined,
    participantId: filter.participantId || undefined,
    participantRole: filter.participantId && filter.participantRole ? filter.participantRole as Role : undefined,
    status: filter.status || undefined,
    overdue: filter.overdue === 'true' || undefined,
    packageId: filter.packageId || undefined,
    unpackaged: filter.unpackaged === 'true' || undefined,
  }
})
const pack = useBusinessList(packages.state, computed(() => ({})), params => packageApi.list(props.project.id, params))
const task = useBusinessList(tasks.state, taskFilters, params => taskApi.list(params, props.project.id))
const unpackagedSummary = ref<UnpackagedTaskSummary>()
const summaryLoading = ref(false)
const summaryFailure = ref('')
let summaryGeneration = 0
const packageTitle = ref('')
const activePackageName = computed(() => tasks.state.filters.unpackaged === 'true' ? unpackagedName
  : pack.rows.value.find(item => item.id === tasks.state.filters.packageId)?.name ?? packageTitle.value)
const taskHeading = computed(() => activePackageName.value ? `项目任务 · ${activePackageName.value}` : '项目任务')
const packageOpen = ref(false)
const editing = ref<TaskPackage>()
const deleting = ref<TaskPackage>()
const deleteOpen = ref(false)
const linkedPackageId = computed(() => idFrom(route.query.editPackageId))
const linkedEditLoading = ref(false)
const linkedEditFailure = ref('')
const personId = ref<EntityId | null>(null)
const personOpen = ref(false)
const draft = reactive<PackageWrite>({ name: '', dueDate: null, sourceDescription: '', description: '' })
const { pending, failure, fields, submit } = useFormFeedback()
const deleteFeedback = useFormFeedback()
const { notify } = useNotice()

async function loadUnpackaged() {
  const request = ++summaryGeneration
  summaryLoading.value = true
  summaryFailure.value = ''
  try {
    const result = await taskApi.unpackagedSummary(props.project.id)
    if (request === summaryGeneration) unpackagedSummary.value = result
  } catch (error) {
    if (request === summaryGeneration) summaryFailure.value = describeError(error)
  } finally {
    if (request === summaryGeneration) summaryLoading.value = false
  }
}
function refreshPackages() {
  return Promise.all([pack.load(), loadUnpackaged()])
}
function applyFilters(values: typeof defaults) {
  const applied = { ...values, q: values.q.trim() }
  const query: LocationQueryRaw = { ...route.query, tab: 'tasks' }
  for (const [key, value] of Object.entries(applied)) {
    if (value) query[key] = value
    else delete query[key]
  }
  const target = { path: route.path, query }
  if (router.resolve(target).fullPath !== route.fullPath) return router.replace(target)
  tasks.state.draft = applied
  tasks.query()
}
function resetFilters() {
  const { packageId, unpackaged } = tasks.state.filters
  void applyFilters({ ...defaults, packageId, unpackaged })
}
function showPackage(item?: TaskPackage) {
  editing.value = item
  Object.assign(draft, { name: item?.name ?? '', dueDate: item?.dueDate ?? null, sourceDescription: item?.sourceDescription ?? '', description: item?.description ?? '', version: item?.version })
  failure.value = ''
  fields.value = {}
  packageOpen.value = true
}
function savePackage() {
  return submit(async () => {
    await packageApi.save(props.project.id, { ...draft, name: draft.name.trim(), dueDate: draft.dueDate || null }, editing.value?.id)
    packageOpen.value = false
    notify('任务包已保存')
    await refreshPackages()
  })
}
function showTasks(packageId: string, unpackaged = false) {
  return applyFilters({ ...tasks.state.filters, packageId, unpackaged: unpackaged ? 'true' : '' })
}
function confirmDelete(item: TaskPackage) {
  deleting.value = item
  deleteFeedback.failure.value = ''
  deleteOpen.value = true
}
function removePackage() {
  const item = deleting.value
  if (!item) return
  return deleteFeedback.submit(async () => {
    await packageApi.remove(props.project.id, item.id, item.version)
    deleteOpen.value = false
    notify('任务包已删除')
    emit('changed')
    if (tasks.state.filters.packageId === item.id) await showTasks('')
    else await Promise.all([refreshPackages(), task.load()])
  })
}
function showPerson(id: EntityId) {
  personId.value = id
  personOpen.value = true
}
watch([linkedPackageId, canEditPackage], async ([id, canEdit], _, onCleanup) => {
  linkedEditFailure.value = ''
  linkedEditLoading.value = false
  if (!id) return
  if (!canEdit) {
    linkedEditFailure.value = '当前任务包不可编辑。'
    return
  }
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  linkedEditLoading.value = true
  try {
    const item = await packageApi.get(props.project.id, id, controller.signal)
    if (!controller.signal.aborted) showPackage(item)
  } catch (error) {
    if (!controller.signal.aborted) linkedEditFailure.value = describeError(error)
  } finally {
    if (!controller.signal.aborted) linkedEditLoading.value = false
  }
}, { immediate: true })
watch(packageOpen, (open) => {
  if (!open && linkedPackageId.value && editing.value?.id === linkedPackageId.value) {
    void router.replace({ path: route.path, query: { ...route.query, editPackageId: undefined } })
  }
})
watch([() => tasks.state.filters.packageId, pack.rows, pack.loading], async ([id, rows, loading], _, onCleanup) => {
  packageTitle.value = ''
  if (!id || loading || rows.some(item => item.id === id)) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const item = await packageApi.get(props.project.id, id, controller.signal)
    if (!controller.signal.aborted) packageTitle.value = item.name
  } catch {
    // The task list reports its own loading errors.
  }
}, { immediate: true })
onMounted(loadUnpackaged)
onScopeDispose(() => { summaryGeneration++ })
</script>
<template>
  <div class="work-panels">
    <p v-if="linkedEditLoading" class="muted" role="status">正在加载任务包…</p>
    <p v-if="linkedEditFailure" class="inline-error" role="alert">{{ linkedEditFailure }}</p>
    <BusinessResults title="研发任务包" always-show-table :total="pack.total.value"
      :page-num="packages.state.pageNum" :page-size="packages.state.pageSize"
      :loading="pack.loading.value || summaryLoading" :failure="pack.failure.value || summaryFailure"
      @retry="refreshPackages" @page="packages.state.pageNum = $event" @size="packages.changeSize">
      <template #actions><button v-if="writable && session.can('RD_PROJECT', 'CREATE')" class="button" type="button" @click="showPackage()">新建任务包</button></template>
      <table>
        <thead><tr><th>任务包编号</th><th class="table-name">名称</th><th>下达人</th><th>截止日期</th>
          <th>任务数</th><th>已完成任务</th><th>未完成任务</th><th>操作</th></tr></thead>
        <tbody>
        <tr v-if="unpackagedSummary">
          <td>—</td><td class="table-name">{{ unpackagedName }}</td><td>—</td><td>—</td>
          <td class="mono">{{ unpackagedSummary.taskCount }}</td>
          <td class="mono">{{ unpackagedSummary.completedCount }}</td>
          <td class="mono">{{ unpackagedSummary.uncompletedCount }}</td>
          <td><button type="button" class="text-button" @click="showTasks('', true)">查看任务</button></td>
        </tr>
        <tr v-for="item in pack.rows.value" :key="item.id">
          <td class="mono">{{ item.packageNo }}</td><td class="table-name" :title="item.description || undefined">{{ item.name }}</td><td class="table-summary">{{ item.issuedByName }}</td>
          <td class="table-date">{{ item.dueDate || '—' }}</td>
          <td class="mono">{{ item.taskCount }}</td><td class="mono">{{ item.completedCount }}</td><td class="mono">{{ item.uncompletedCount }}</td>
          <td><div class="actions package-actions">
            <button type="button" class="text-button" @click="showTasks(item.id)">查看任务</button>
            <RouterLink class="text-button" :to="{ path: '/tasks', query: { view: 'gantt', ganttMode: 'PACKAGE', projectId: project.id, packageId: item.id } }">甘特图</RouterLink>
            <button v-if="canEditPackage" type="button" class="text-button" @click="showPackage(item)">编辑</button>
            <button v-if="canDeletePackage" type="button" class="text-button danger" @click="confirmDelete(item)">删除</button>
          </div></td>
        </tr></tbody>
      </table>
    </BusinessResults>
    <ListFilters @query="applyFilters(tasks.state.draft)" @reset="resetFilters">
      <label class="filter-field">任务名称<input v-model="tasks.state.draft.q" placeholder="输入名称或编号" /></label>
      <label class="filter-field">参与角色
        <BusinessSelect v-model="tasks.state.draft.participantRole" :choices="participantRoles" placeholder="全部参与角色" />
      </label>
      <div class="filter-field">
        <label for="project-task-participant">人员</label>
        <PersonSelect id="project-task-participant" include-inactive :model-value="tasks.state.draft.participantId || null"
          @update:model-value="tasks.state.draft.participantId = $event || ''" />
      </div>
      <label class="filter-field">状态
        <BusinessSelect v-model="tasks.state.draft.status" :choices="taskStatusFilterChoices" placeholder="全部状态" />
      </label>
      <label class="form-check"><input v-model="tasks.state.draft.overdue" type="checkbox" true-value="true" false-value="" />仅逾期</label>
    </ListFilters>
    <BusinessResults :title="taskHeading" :total="task.total.value" :page-num="tasks.state.pageNum" :page-size="tasks.state.pageSize"
      :loading="task.loading.value" :failure="task.failure.value" @retry="task.load" @page="tasks.state.pageNum = $event" @size="tasks.changeSize">
      <template #actions>
        <button v-if="taskFilters.packageId || taskFilters.unpackaged" class="button" type="button" @click="showTasks('')">显示全部任务</button>
        <RouterLink v-if="writable && session.can('RD_TASK', 'CREATE')" class="button primary" :to="{ path: '/tasks/new', query: { projectId: project.id, packageId: tasks.state.filters.packageId || undefined, from: route.fullPath } }">新建任务</RouterLink>
      </template>
      <table>
        <thead><tr><th>顺序号</th><th>任务编号</th><th class="table-name">任务名称</th><th class="table-name">前置任务</th>
          <th class="table-name">任务包</th><th>责任人</th><th>协助人</th><th>检查人</th><th>状态</th><th>预计完成</th><th>实际完成</th></tr></thead>
        <tbody><tr v-for="item in task.rows.value" :key="item.id">
          <td class="mono">{{ item.sortOrder }}</td>
          <td class="mono">{{ item.taskNo }}</td><td class="table-name"><RouterLink class="text-button" :to="{ path: '/tasks/' + item.id, query: { from: route.fullPath } }">{{ item.name }}</RouterLink></td>
          <td class="table-name"><TaskPredecessors :items="item.predecessors" /></td>
          <td class="table-name">{{ item.packageName || '—' }}</td>
          <td class="table-summary"><OwnerLinks :owners="item.owners" @select="showPerson" /></td>
          <td class="table-summary"><OwnerLinks :owners="item.assistants" @select="showPerson" /></td>
          <td class="table-summary"><OwnerLinks :owners="item.reviewers" @select="showPerson" /></td>
          <td><BusinessStatus :status="item.status" :labels="taskStatuses" /></td><td class="table-date">{{ item.plannedEndDate || '—' }}</td>
          <td class="table-date">
            <span v-if="item.overdue" class="task-overdue">已逾期</span>
            <span v-else-if="item.completedLate" class="task-completed-late">{{ item.actualEndDate }} 超期</span>
            <template v-else>{{ item.actualEndDate || '—' }}</template>
          </td>
        </tr></tbody>
      </table>
    </BusinessResults>
  </div>
  <ModalPanel v-model="packageOpen" :title="editing ? '编辑任务包' : '新建任务包'" :dismissible="!pending">
    <form id="package-form" class="form-grid" @submit.prevent="savePackage">
      <FormField label="任务包名称" wide required :error="fields.name" v-slot="{ id }"><input :id="id" v-model="draft.name" required maxlength="120" /></FormField>
      <FormField label="截止日期" wide :error="fields.dueDate" v-slot="{ id }"><input :id="id" v-model="draft.dueDate" type="date" /></FormField>
      <FormField label="来源说明" wide :error="fields.sourceDescription" v-slot="{ id }"><textarea :id="id" v-model="draft.sourceDescription" rows="2" /></FormField>
      <FormField label="说明" wide :error="fields.description" v-slot="{ id }"><textarea :id="id" v-model="draft.description" rows="3" /></FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="packageOpen = false">取消</button>
      <button class="button primary" form="package-form" :disabled="pending">保存</button>
    </template>
  </ModalPanel>
  <ModalPanel v-model="deleteOpen" title="删除任务包" :dismissible="!deleteFeedback.pending.value">
    <p v-if="deleting" class="delete-description">{{ packageDeleteMessage(deleting.name, deleting.taskCount) }}</p>
    <p v-if="deleteFeedback.failure.value" class="inline-error" role="alert">{{ deleteFeedback.failure.value }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="deleteFeedback.pending.value" @click="deleteOpen = false">取消</button>
      <button class="button danger" type="button" :disabled="deleteFeedback.pending.value" @click="removePackage">删除</button>
    </template>
  </ModalPanel>
  <PersonDetailDrawer v-model="personOpen" :user-id="personId" :from="route.fullPath" />
</template>
<style scoped>
.work-panels { display: grid; gap: 18px; }
.package-actions { flex-wrap: nowrap; white-space: nowrap; }
.task-overdue { color: var(--danger); font-weight: 600; }
.task-completed-late { color: var(--warning); font-weight: 600; }
:deep(.table-heading h2) { min-width: 0; overflow-wrap: anywhere; }
.delete-description { overflow-wrap: anywhere; }
</style>
