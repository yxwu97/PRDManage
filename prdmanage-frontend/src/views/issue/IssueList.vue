<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { issueApiFor, type Issue, type IssueBatchStatusResult, type IssueBatchTarget, type IssueQuery } from '../../api/issue'
import { allPages, projectApi, type Project } from '../../api/rd'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import { useNotice } from '../../composables/useNotice'
import ListFilters from '../../components/common/ListFilters.vue'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useRecordDrawerReturn } from '../../composables/usePageReturn'
import ExportDialog from '../../components/common/ExportDialog.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import { useListDrillBack, useListReturn } from '../../composables/useListReturn'
import IssueAssociationSelect from './IssueAssociationSelect.vue'
import IssueBulkStatusDialog from './IssueBulkStatusDialog.vue'
import HistoricalStatusDialog from './HistoricalStatusDialog.vue'
import IssueInfo from './IssueInfo.vue'
import IntegrationProjectDrawer from '../integration/IntegrationProjectDrawer.vue'
import { idFrom, objectBackLabel } from '../rd/presentation'
import { dateFrom, issueAssociations, issueSorts, issueStatuses, issueTypes } from './presentation'

import { reasonLabels } from '../../api/oaSync'
import { useSessionStore } from '../../stores/session'
import OaSyncDialog from './OaSyncDialog.vue'

import SupportTabs from '../presales/SupportTabs.vue'
const { operations = false } = defineProps<{ operations?: boolean }>()
const scope = operations ? 'BSCM04' : undefined
const issueApi = issueApiFor(operations)

const session = useSessionStore()
const oaFilters = { ALL: '全部待维护', ...reasonLabels }
const route = useRoute()
const returningToList = useListReturn()
const defaultStatus = 'UNASSIGNED,IN_PROGRESS'
const statusFilters = {
  [defaultStatus]: '未完成（未分派+处理中）',
  'RESOLVED,CLOSED': '已完成（已解决+已关闭）',
  ...issueStatuses,
}
const params = ['rdProjectId', 'moduleItemId', 'ownerId', 'unassignedOwner', 'overdue', 'proposedBy', 'userId',
  'priorityItemId', 'type', 'status', 'unlinked', 'oaPending', 'q', 'ownerName',
  'superOverdue', 'completedFrom', 'completedTo', 'from',
  ...issueAssociations.map(association => association.id), 'proposedFrom', 'proposedTo']
const queryText = (name: string) => typeof route.query[name] === 'string' ? route.query[name] as string : ''
const drillBack = useListDrillBack()
const external = params.map(queryText)
const statuses = (Array.isArray(route.query.status) ? route.query.status : [route.query.status])
  .flatMap(value => typeof value === 'string' ? value.split(',') : []).filter(value => Object.hasOwn(issueStatuses, value)).join(',')
const hasExternalFilters = params.some(name => Object.hasOwn(route.query, name))
const cacheKey = operations ? 'support:' + session.user?.id + ':BSCM04' : hasExternalFilters ? 'issues-' + JSON.stringify([...external, statuses]) : 'issues'
const resetOnEntry = !operations && hasExternalFilters && !returningToList
const unassignedOwner = route.query.unassignedOwner === 'true' ? 'true' : ''
const ownerId = unassignedOwner ? '' : idFrom(route.query.ownerId) ?? ''
const ownerName = queryText('ownerName')
const ownerSeed = ownerId && ownerName ? { userId: ownerId, displayName: ownerName, userNo: '', departmentName: '' } : undefined
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, {
  oaPending: queryText('oaPending') in oaFilters ? queryText('oaPending') : '',
  q: queryText('q'), type: queryText('type') in issueTypes ? queryText('type') : '', status: operations || hasExternalFilters ? statuses : defaultStatus,
  priorityItemId: idFrom(route.query.priorityItemId) ?? '', rdProjectId: idFrom(route.query.rdProjectId) ?? '',
  integrationProjectId: idFrom(route.query.integrationProjectId) ?? '', productId: idFrom(route.query.productId) ?? '',
  deviceModelId: idFrom(route.query.deviceModelId) ?? '', softwareProductId: idFrom(route.query.softwareProductId) ?? '',
  moduleItemId: queryText('moduleItemId') === 'UNCLASSIFIED' ? 'UNCLASSIFIED' : idFrom(route.query.moduleItemId) ?? '',
  ownerId, unassignedOwner, overdue: route.query.overdue === 'true' ? 'true' : '', proposedBy: idFrom(route.query.proposedBy) ?? '',
  proposedFrom: dateFrom(queryText('proposedFrom')), proposedTo: dateFrom(queryText('proposedTo')),
  superOverdue: queryText('superOverdue') === 'true' ? 'true' : '',
  completedFrom: dateFrom(queryText('completedFrom')), completedTo: dateFrom(queryText('completedTo')),
  userId: idFrom(route.query.userId) ?? '', unlinked: route.query.unlinked === 'true' ? 'true' : '',
}, { reset: resetOnEntry })
const statusChoices = computed(() => {
  const selected = state.draft.status
  if (!selected.includes(',') || Object.hasOwn(statusFilters, selected)) return statusFilters
  const label = selected.split(',').map(status => issueStatuses[status as keyof typeof issueStatuses]).join('、')
  return { ...statusFilters, [selected]: label }
})
const filters = computed<IssueQuery>(() => ({
  oaPending: (state.filters.oaPending || undefined) as IssueQuery['oaPending'],
  q: state.filters.q.trim() || undefined, type: (state.filters.type || undefined) as IssueQuery['type'],
  status: state.filters.status || undefined, priorityItemId: state.filters.priorityItemId || undefined,
  rdProjectId: state.filters.rdProjectId || undefined, moduleItemId: state.filters.moduleItemId || undefined,
  integrationProjectId: state.filters.integrationProjectId || undefined, productId: state.filters.productId || undefined,
  deviceModelId: state.filters.deviceModelId || undefined, softwareProductId: state.filters.softwareProductId || undefined,
  ownerId: state.filters.ownerId || undefined, proposedBy: state.filters.proposedBy || undefined,
  unassignedOwner: state.filters.unassignedOwner === 'true', overdue: state.filters.overdue === 'true',
  superOverdue: state.filters.superOverdue === 'true',
  completedFrom: state.filters.completedFrom || undefined, completedTo: state.filters.completedTo || undefined,
  proposedFrom: state.filters.proposedFrom || undefined, proposedTo: state.filters.proposedTo || undefined,
  userId: state.filters.userId || undefined, unlinked: state.filters.unlinked === 'true',
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, issueApi.list)
const { notify } = useNotice()
type BatchRow = Pick<Issue, 'id' | 'version' | 'status' | 'issueNo' | 'requiredCompletionDate'>
const checked = ref(new Set<string>())
const batch = ref<{ target: IssueBatchTarget; rows: BatchRow[] }>()
const editableRows = computed(() => operations ? [] : rows.value.filter(row => row.hasOaSource === false))
const canBatch = computed(() => session.can('ISSUE', 'EDIT') && editableRows.value.length > 0)
const allChecked = computed(() => canBatch.value && editableRows.value.every(row => checked.value.has(row.id)))
const partlyChecked = computed(() => checked.value.size > 0 && !allChecked.value)
const priorities = ref<DictionaryItem[]>([])
const modules = ref<DictionaryItem[]>([])
const projects = ref<Project[]>([])
const selected = ref<Issue>()
const drawerOpen = ref(false)
const drawerResult = useRecordDrawerReturn('issue-overview', 'issue', drawerOpen, selected,
  issueApi.get)
const integrationProjectId = ref<string | null>(null)
const integrationDrawerOpen = ref(false)
const exportOpen = ref(false)
const personDrawerOpen = ref(false)
const selectedPersonId = ref<string | null>(null)
function showPerson(id: string) {
  selectedPersonId.value = id
  personDrawerOpen.value = true
}
function resetFilters() {
  reset()
  if (operations || state.draft.status === defaultStatus) return
  state.draft.status = defaultStatus
  query()
}
watch([filters, () => state.pageNum, () => state.pageSize, () => state.sort, () => route.fullPath], clearSelection, { flush: 'sync' })
onMounted(async () => {
  const [priority, module] = await Promise.allSettled([
    dictionaryApi.options('ISSUE_PRIORITY'), dictionaryApi.options('ISSUE_PRODUCT_MODULE'),
  ])
  if (priority.status === 'fulfilled') priorities.value = priority.value
  if (module.status === 'fulfilled') modules.value = module.value
})
onMounted(loadProjects)
function selectOwner(value: string | null) {
  state.draft.ownerId = value ?? ''
  if (value) state.draft.unassignedOwner = ''
}
function selectUnassigned(checked: boolean) {
  state.draft.unassignedOwner = checked ? 'true' : ''
  if (checked) state.draft.ownerId = ''
}
async function loadProjects() {
  const selectedId = state.draft.rdProjectId
  projects.value = await allPages(page => projectApi.list(page)).catch(() => [])
  if (!selectedId || projects.value.some(project => project.id === selectedId)) return
  const selectedProject = await projectApi.get(selectedId).catch(() => undefined)
  if (selectedProject) projects.value.unshift(selectedProject)
}
function clearSelection() {
  checked.value.clear()
  batch.value = undefined
}
function refresh() {
  clearSelection()
  return load()
}
function checkRow(id: string, selected: boolean) {
  if (selected) checked.value.add(id)
  else checked.value.delete(id)
}
function checkPage(selected: boolean) {
  checked.value = new Set(selected ? editableRows.value.map(row => row.id) : [])
}
function confirmBatch(target: IssueBatchTarget) {
  if (loading.value || failure.value) return
  const selectedRows = editableRows.value.filter(row => checked.value.has(row.id))
  if (!selectedRows.length) {
    notify(target === 'CLOSED' ? '请先选择要标志关闭的记录' : '请先选择要标志解决的记录')
    return
  }
  batch.value = {
    target,
    rows: selectedRows.map(({ id, version, status, issueNo, requiredCompletionDate }) =>
      ({ id, version, status, issueNo, requiredCompletionDate })),
  }
}
function batchCompleted(result: IssueBatchStatusResult) {
  notify(`已变更 ${result.changedCount} 条，跳过 ${result.skippedCount} 条`)
  void refresh()
}
function summary(row: Issue) {
  selected.value = row
  drawerOpen.value = true
}
function showIntegrationProject(id: string) {
  integrationProjectId.value = id
  integrationDrawerOpen.value = true
}
function issueLink(row: Issue, edit = false) {
  return { path: '/issues/' + row.id + (edit ? '/edit' : ''), query: { workflowType: scope, from: route.fullPath } }
}
</script>
<template>
  <div v-if="drillBack" class="form-context">
    <RouterLink class="text-button" data-page-return :to="drillBack">← {{ objectBackLabel(drillBack, '返回') }}</RouterLink>
  </div>
  <div v-if="!operations || session.user?.systemAdmin" class="actions page-actions">
    <HistoricalStatusDialog v-if="!operations && session.user?.systemAdmin" mode="issue" @completed="refresh" />
    <OaSyncDialog v-if="session.user?.systemAdmin && session.can('ISSUE', 'VIEW')" mode="issue" @finished="refresh" />
    <RouterLink v-if="!operations && session.can('ISSUE', 'CREATE')" class="button primary" :to="{ path: '/issues/new', query: { from: route.fullPath,
      rdProjectId: filters.rdProjectId, integrationProjectId: filters.integrationProjectId, productId: filters.productId,
      deviceModelId: filters.deviceModelId, softwareProductId: filters.softwareProductId } }">新建需求 / Bug</RouterLink>
  </div>
  <ListFilters @query="query" @reset="resetFilters">
    <label class="filter-field">标题或编号<input v-model="state.draft.q" maxlength="200" placeholder="输入标题或编号" /></label>
    <label class="filter-field">类型<BusinessSelect v-model="state.draft.type" :choices="issueTypes" placeholder="全部类型" /></label>
    <label class="filter-field">状态<BusinessSelect v-model="state.draft.status" :choices="statusChoices" placeholder="全部状态" /></label>
    <label class="filter-field">OA 待维护<BusinessSelect v-model="state.draft.oaPending" :choices="oaFilters" placeholder="全部工单" /></label>
    <label class="filter-field">优先级<select v-model="state.draft.priorityItemId">
      <option value="">全部优先级</option><option v-for="item in priorities" :key="item.id" :value="item.id">{{ item.label }}</option>
    </select></label>
    <label class="filter-field">产品模块<select v-model="state.draft.moduleItemId">
      <option value="">全部模块</option><option value="UNCLASSIFIED">未归类</option>
      <option v-for="item in modules" :key="item.id" :value="item.id">{{ item.label }}</option>
    </select></label>
    <label class="filter-field">关联研发项目<select v-model="state.draft.rdProjectId" @change="state.draft.unlinked = ''">
      <option value="">全部项目</option><option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }}</option>
    </select></label>
    <div v-for="association in issueAssociations" :key="association.id" class="filter-field">
      <label :for="'issue-filter-' + association.id">{{ '关联' + association.label }}</label>
      <IssueAssociationSelect :id="'issue-filter-' + association.id" :association="association" v-model="state.draft[association.id]" />
    </div>
    <div class="filter-field"><label for="issue-owner">责任人</label><PersonSelect id="issue-owner" include-inactive :model-value="state.draft.ownerId || null"
      :seed="ownerSeed" @update:model-value="selectOwner" /></div>
    <label class="filter-field">申请起始日<input v-model="state.draft.proposedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">申请截止日<input v-model="state.draft.proposedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">完成起始日<input v-model="state.draft.completedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">完成截止日<input v-model="state.draft.completedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="form-check"><input v-model="state.draft.unlinked" type="checkbox" true-value="true" false-value="" />仅未关联研发项目</label>
    <label class="form-check"><input :checked="state.draft.unassignedOwner === 'true'" type="checkbox"
      @change="selectUnassigned(($event.target as HTMLInputElement).checked)" />仅无责任人</label>
    <label class="form-check"><input v-model="state.draft.overdue" type="checkbox" true-value="true" false-value="" />仅逾期未关闭</label>
    <label class="form-check"><input v-model="state.draft.superOverdue" type="checkbox" true-value="true" false-value="" />仅超级逾期</label>
  </ListFilters>
  <SupportTabs v-if="operations" />
  <BusinessResults :title="operations ? '运维支持清单' : '需求与 Bug 清单'" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="refresh" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="issueSorts" @update:model-value="changeSort" /></label>
      <button v-if="canBatch" class="button" type="button" :disabled="loading || !!failure" @click="confirmBatch('CLOSED')">标志关闭</button>
      <button v-if="canBatch" class="button" type="button" :disabled="loading || !!failure" @click="confirmBatch('RESOLVED')">标志解决</button>
      <button v-if="session.can('ISSUE', 'EXPORT')" class="button" type="button" :disabled="loading || !!failure" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr>
        <th v-if="canBatch" class="issue-check"><input type="checkbox" aria-label="选择本页工单"
          :checked="allChecked" :indeterminate.prop="partlyChecked" @change="checkPage(($event.target as HTMLInputElement).checked)" /></th>
        <th>工单编号</th><th class="table-name integration-project-name">关联集成项目</th><th class="table-title">标题</th>
        <th>类型</th><th>优先级</th><th>状态</th><th class="table-summary">责任人</th><th>申请日期</th><th>预计完成日期</th><th>要求完成日期</th><th v-if="operations">实际完成日期</th><th>操作</th>
      </tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td v-if="canBatch" class="issue-check"><input v-if="row.hasOaSource === false" type="checkbox" :aria-label="'选择工单 ' + row.issueNo"
          :checked="checked.has(row.id)" @change="checkRow(row.id, ($event.target as HTMLInputElement).checked)" /></td>
        <td class="mono">{{ row.issueNo }}</td>
        <td class="table-name integration-project-name">
          <button v-if="row.integrationProjectId && row.integrationProjectName" class="text-button" type="button"
            @click="showIntegrationProject(row.integrationProjectId)">{{ row.integrationProjectName }}</button>
          <template v-else>—</template>
        </td>
        <td class="table-title"><button class="text-button" type="button" @click="summary(row)">{{ row.title }}</button></td>
        <td>{{ issueTypes[row.type] }}</td><td>{{ row.priorityLabel || '—' }}</td>
        <td><BusinessStatus :status="row.status" :labels="issueStatuses" /></td>
        <td class="table-summary"><OwnerLinks :owners="row.owners" @select="showPerson" /></td>
        <td class="table-date">{{ row.proposedOn || '—' }}</td><td class="table-date">{{ row.expectedCompletionDate || '—' }}</td>
        <td class="table-date">{{ row.requiredCompletionDate || '—' }}</td>
        <td v-if="operations" class="table-date">{{ row.actualCompletionDate || '—' }}</td>
        <td><div class="actions"><RouterLink class="text-button" :to="issueLink(row)">详情</RouterLink>
          <RouterLink v-if="!operations && row.hasOaSource === false && session.can('ISSUE', 'EDIT')" class="text-button" :to="issueLink(row, true)">编辑</RouterLink></div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <IssueBulkStatusDialog v-if="batch" :submit-batch="issueApi.batchStatus" :target="batch.target" :rows="batch.rows"
    @close="batch = undefined" @completed="batchCompleted" @reload="refresh" />
  <DetailsDrawer v-model="drawerOpen" :title="operations ? '运维支持概览' : '需求 / Bug 概览'">
    <LoadFeedback :loading="drawerResult.loading.value" :failure="drawerResult.failure.value" @retry="drawerResult.reload">
      <IssueInfo v-if="selected" :issue="selected" />
    </LoadFeedback>
    <template v-if="selected" #footer><RouterLink class="button primary" :to="issueLink(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <IntegrationProjectDrawer v-model="integrationDrawerOpen" :project-id="integrationProjectId" :from="route.fullPath" />
  <PersonDetailDrawer v-model="personDrawerOpen" :user-id="selectedPersonId" :from="route.fullPath" />
  <ExportDialog v-model="exportOpen" :resource="operations ? 'technical-support/operations' : 'issues'" :filters="{ ...filters }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.issue-check { width: 1%; text-align: center; }
.integration-project-name { width: 190px; min-width: 110px; max-width: 190px; }
</style>
