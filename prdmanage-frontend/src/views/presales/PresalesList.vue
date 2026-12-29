<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { IssueBatchStatusResult, IssueBatchTarget } from '../../api/issue'
import { presalesReasonLabels } from '../../api/oaSync'
import SupportTabs from './SupportTabs.vue'
import { supportLabels, type SupportWorkflow } from '../../api/supportTypes'
import { supportApi, type PresalesQuery, type PresalesSupport } from '../../api/presales'
import { allPages, projectApi, type Project } from '../../api/rd'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useRecordDrawerReturn } from '../../composables/usePageReturn'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import { useListDrillBack, useListReturn } from '../../composables/useListReturn'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import IntegrationProjectDrawer from '../integration/IntegrationProjectDrawer.vue'
import IssueAssociationSelect from '../issue/IssueAssociationSelect.vue'
import IssueBulkStatusDialog from '../issue/IssueBulkStatusDialog.vue'
import HistoricalStatusDialog from '../issue/HistoricalStatusDialog.vue'
import OaSyncDialog from '../issue/OaSyncDialog.vue'
import { dateFrom, issueAssociations } from '../issue/presentation'
import { idFrom, objectBackLabel } from '../rd/presentation'
import PresalesInfo from './PresalesInfo.vue'
import { presalesDictionaries, presalesSorts, presalesStatuses } from './presentation'

const props = defineProps<{ workflowType: SupportWorkflow }>()
const workflowType = props.workflowType
const label = supportLabels[workflowType]
const serviceDates = workflowType === 'SER01' || workflowType === 'SER02'
const presalesApi = supportApi(workflowType)
const route = useRoute()
const returningToList = useListReturn()
const session = useSessionStore()
const { notify } = useNotice()
const oaFilters = { ALL: '全部待维护', ...presalesReasonLabels }
const statusFilters = { ...presalesStatuses, 'UNASSIGNED,IN_PROGRESS,RESOLVED': '未关闭' }
const drillBack = useListDrillBack()
const queryText = (name: string) => typeof route.query[name] === 'string' ? route.query[name] as string : ''
const unassignedOwner = route.query.unassignedOwner === 'true' ? 'true' : ''
const ownerId = unassignedOwner ? '' : idFrom(route.query.ownerId) ?? ''
const ownerName = queryText('ownerName')
const ownerSeed = ownerId && ownerName ? { userId: ownerId, displayName: ownerName, userNo: '', departmentName: '' } : undefined
const statuses = (Array.isArray(route.query.status) ? route.query.status : [route.query.status])
  .flatMap(value => typeof value === 'string' ? value.split(',') : [])
const status = Object.keys(presalesStatuses).filter(value => statuses.includes(value)).join(',')
const defaults = {
  q: queryText('q'), status, oaPending: '', importanceItemId: '', urgencyItemId: '',
  rdProjectId: idFrom(route.query.rdProjectId) ?? '', integrationProjectId: idFrom(route.query.integrationProjectId) ?? '',
  productId: idFrom(route.query.productId) ?? '', deviceModelId: idFrom(route.query.deviceModelId) ?? '',
  softwareProductId: idFrom(route.query.softwareProductId) ?? '',
  proposedBy: idFrom(route.query.proposedBy) ?? '', proposedFrom: dateFrom(queryText('proposedFrom')), proposedTo: dateFrom(queryText('proposedTo')),
  ownerId, unassignedOwner, overdue: queryText('overdue') === 'true' ? 'true' : '', unlinked: '',
  superOverdue: queryText('superOverdue') === 'true' ? 'true' : '',
  expectedFrom: dateFrom(queryText('expectedFrom')), expectedTo: dateFrom(queryText('expectedTo')),
  completedFrom: dateFrom(queryText('completedFrom')), completedTo: dateFrom(queryText('completedTo')),
}
const hasExternalFilters = Boolean(drillBack.value) || Object.values(defaults).some(Boolean)
const cacheKey = 'support:' + session.user?.id + ':' + workflowType
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, defaults,
  { reset: hasExternalFilters && !returningToList && !route.query.tab })
const statusChoices = computed(() => {
  const selected = state.draft.status
  if (!selected.includes(',') || Object.hasOwn(statusFilters, selected)) return statusFilters
  const label = selected.split(',').map(value => presalesStatuses[value as keyof typeof presalesStatuses]).join('、')
  return { ...statusFilters, [selected]: label }
})
const filters = computed<PresalesQuery>(() => {
  const applied = state.filters
  return {
    q: applied.q.trim() || undefined, status: applied.status || undefined,
    oaPending: (applied.oaPending || undefined) as PresalesQuery['oaPending'],
    importanceItemId: applied.importanceItemId || undefined, urgencyItemId: applied.urgencyItemId || undefined,
    rdProjectId: applied.rdProjectId || undefined, integrationProjectId: applied.integrationProjectId || undefined,
    productId: applied.productId || undefined, deviceModelId: applied.deviceModelId || undefined,
    softwareProductId: applied.softwareProductId || undefined,
    proposedBy: applied.proposedBy || undefined, proposedFrom: applied.proposedFrom || undefined,
    proposedTo: applied.proposedTo || undefined, ownerId: applied.ownerId || undefined,
    unassignedOwner: applied.unassignedOwner === 'true', overdue: applied.overdue === 'true',
    superOverdue: applied.superOverdue === 'true',
    expectedFrom: serviceDates && applied.expectedFrom || undefined,
    expectedTo: serviceDates && applied.expectedTo || undefined,
    completedFrom: applied.completedFrom || undefined, completedTo: applied.completedTo || undefined,
    unlinked: applied.unlinked === 'true',
  }
})
const { rows, total, loading, failure, load } = useBusinessList(state, filters, presalesApi.list)
const projects = ref<Project[]>([])
const dictionaries = ref<DictionaryItem[][]>([])
const checked = ref(new Set<string>())
const batch = ref<{ target: IssueBatchTarget; rows: PresalesSupport[] }>()
const editableRows = computed(() => session.can('PRESALES_SUPPORT', 'EDIT')
  ? rows.value.filter(row => row.hasOaSource === false) : [])
const canBatch = computed(() => editableRows.value.length > 0)
const allChecked = computed(() => canBatch.value && editableRows.value.every(row => checked.value.has(row.id)))
const partlyChecked = computed(() => checked.value.size > 0 && !allChecked.value)
const selected = ref<PresalesSupport>()
const drawerOpen = ref(false)
const drawerResult = useRecordDrawerReturn('presales-overview', 'presales', drawerOpen, selected,
  presalesApi.get)
const integrationProjectId = ref<string | null>(null)
const integrationDrawerOpen = ref(false)
const exportOpen = ref(false)
const personDrawerOpen = ref(false)
const selectedPersonId = ref<string | null>(null)
function showPerson(id: string) {
  selectedPersonId.value = id
  personDrawerOpen.value = true
}

async function loadOptions() {
  const [projectRows, items] = await Promise.all([
    allPages(page => projectApi.list(page)).catch(() => []),
    Promise.all(presalesDictionaries.map(({ code }) => dictionaryApi.options(code).catch(() => []))),
  ])
  projects.value = projectRows
  dictionaries.value = items
  const selectedId = state.draft.rdProjectId
  if (!selectedId || projectRows.some(project => project.id === selectedId)) return
  const selectedProject = await projectApi.get(selectedId).catch(() => undefined)
  if (selectedProject) projects.value.unshift(selectedProject)
}

function selectOwner(value: string | null) {
  state.draft.ownerId = value ?? ''
  if (value) state.draft.unassignedOwner = ''
}

function selectUnassigned(event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  state.draft.unassignedOwner = checked ? 'true' : ''
  if (checked) state.draft.ownerId = ''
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
  if (selected && editableRows.value.some(row => row.id === id)) checked.value.add(id)
  else checked.value.delete(id)
}

function checkPage(event: Event) {
  checked.value = new Set((event.target as HTMLInputElement).checked ? editableRows.value.map(row => row.id) : [])
}

function confirmBatch(target: IssueBatchTarget) {
  if (loading.value || failure.value) return
  const selectedRows = editableRows.value.filter(row => checked.value.has(row.id))
  if (!selectedRows.length) {
    notify(target === 'CLOSED' ? '请先选择要标志关闭的记录' : '请先选择要标志解决的记录')
    return
  }
  batch.value = { target, rows: selectedRows }
}

function batchCompleted(result: IssueBatchStatusResult) {
  notify(`已变更 ${result.changedCount} 条，跳过 ${result.skippedCount} 条`)
  void refresh()
}

function summary(row: PresalesSupport) {
  selected.value = row
  drawerOpen.value = true
}

function showIntegrationProject(id: string) {
  integrationProjectId.value = id
  integrationDrawerOpen.value = true
}

function supportLink(row: PresalesSupport, edit = false) {
  return { path: '/presales-supports/' + row.id + (edit ? '/edit' : ''), query: { workflowType, from: route.fullPath } }
}

watch([filters, () => state.pageNum, () => state.pageSize, () => state.sort, () => rows.value, canBatch], clearSelection, { flush: 'sync' })
onMounted(loadOptions)
</script>

<template>
  <div v-if="drillBack" class="form-context">
    <RouterLink class="text-button" data-page-return :to="drillBack">← {{ objectBackLabel(drillBack, '返回') }}</RouterLink>
  </div>
  <div class="actions page-actions">
    <HistoricalStatusDialog v-if="workflowType === 'SER01' && session.user?.systemAdmin && rows.some(row => row.hasOaSource === false)" mode="presales" @completed="refresh" />
    <OaSyncDialog v-if="session.user?.systemAdmin" mode="presales" :workflow-type="workflowType" @finished="refresh" />
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">名称或编号<input v-model="state.draft.q" maxlength="200" placeholder="输入名称或编号" /></label>
    <label class="filter-field">处理状态<BusinessSelect v-model="state.draft.status" :choices="statusChoices" placeholder="全部状态" /></label>
    <label class="filter-field">OA 待维护<BusinessSelect v-model="state.draft.oaPending" :choices="oaFilters" placeholder="全部记录" /></label>
    <label v-for="(dictionary, index) in presalesDictionaries" :key="dictionary.name" class="filter-field">
      {{ dictionary.label }}<select v-model="state.draft[dictionary.name]">
        <option value="">全部{{ dictionary.label }}</option>
        <option v-for="item in dictionaries[index]" :key="item.id" :value="item.id">{{ item.label }}</option>
      </select>
    </label>
    <label class="filter-field">关联研发项目<select v-model="state.draft.rdProjectId" @change="state.draft.unlinked = ''">
      <option value="">全部项目</option>
      <option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }}</option>
    </select></label>
    <div v-for="association in issueAssociations" :key="association.id" class="filter-field">
      <label :for="'presales-filter-' + association.id">{{ '关联' + association.label }}</label>
      <IssueAssociationSelect :id="'presales-filter-' + association.id" v-model="state.draft[association.id]" :association="association" />
    </div>
    <div class="filter-field"><label for="presales-proposer">提出人</label>
      <PersonSelect id="presales-proposer" include-inactive :model-value="state.draft.proposedBy || null"
        @update:model-value="state.draft.proposedBy = $event || ''" />
    </div>
    <div class="filter-field"><label for="presales-owner">责任人</label>
      <PersonSelect id="presales-owner" include-inactive :model-value="state.draft.ownerId || null" :seed="ownerSeed" @update:model-value="selectOwner" />
    </div>
    <label class="filter-field">提出起始日<input v-model="state.draft.proposedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">提出截止日<input v-model="state.draft.proposedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <template v-if="serviceDates">
      <label class="filter-field">预计完成起始日<input v-model="state.draft.expectedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
      <label class="filter-field">预计完成截止日<input v-model="state.draft.expectedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    </template>
    <label class="filter-field">完成起始日<input v-model="state.draft.completedFrom" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="filter-field">完成截止日<input v-model="state.draft.completedTo" type="date" min="1000-01-01" max="9999-12-31" /></label>
    <label class="form-check"><input v-model="state.draft.unlinked" type="checkbox" true-value="true" false-value=""
      @change="state.draft.rdProjectId = ''" />仅未关联研发项目</label>
    <label class="form-check"><input :checked="state.draft.unassignedOwner === 'true'" type="checkbox" @change="selectUnassigned" />仅无责任人</label>
    <label class="form-check"><input v-model="state.draft.overdue" type="checkbox" true-value="true" false-value="" />仅逾期未关闭</label>
    <label class="form-check"><input v-model="state.draft.superOverdue" type="checkbox" true-value="true" false-value="" />仅超级逾期</label>
  </ListFilters>
  <SupportTabs />
  <BusinessResults :title="label + '清单'" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="refresh" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="presalesSorts" @update:model-value="changeSort" /></label>
      <button v-if="canBatch" class="button" type="button" :disabled="loading || !!failure" @click="confirmBatch('CLOSED')">标志关闭</button>
      <button v-if="canBatch" class="button" type="button" :disabled="loading || !!failure" @click="confirmBatch('RESOLVED')">标志解决</button>
      <button v-if="session.can('PRESALES_SUPPORT', 'EXPORT')" class="button" type="button" :disabled="loading || !!failure" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr>
        <th v-if="canBatch" class="presales-check"><input type="checkbox" :aria-label="'选择本页' + label"
          :checked="allChecked" :indeterminate.prop="partlyChecked" @change="checkPage" /></th>
        <th>{{ label }}编号</th><th class="table-name integration-project-name">关联集成项目</th><th class="table-title">{{ label }}名称</th>
        <th>重要程度</th><th>紧急程度</th><th>处理状态</th>
        <th class="table-summary">责任人</th><th>提出日期</th><th>预计完成日期</th><th>要求完成日期</th><th>实际完成日期</th><th>操作</th>
      </tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td v-if="canBatch" class="presales-check"><input v-if="row.hasOaSource === false" type="checkbox" :aria-label="'选择' + label + ' ' + row.supportNo"
          :checked="checked.has(row.id)" @change="checkRow(row.id, ($event.target as HTMLInputElement).checked)" /></td>
        <td class="mono">{{ row.supportNo }}</td>
        <td class="table-name integration-project-name">
          <button v-if="row.integrationProjectId && row.integrationProjectName" class="text-button" type="button"
            @click="showIntegrationProject(row.integrationProjectId)">{{ row.integrationProjectName }}</button>
          <template v-else>—</template>
        </td>
        <td class="table-title"><button class="text-button" type="button" @click="summary(row)">{{ row.title }}</button></td>
        <td>{{ row.importanceLabel || '—' }}</td><td>{{ row.urgencyLabel || '—' }}</td>
        <td><BusinessStatus :status="row.status" :labels="presalesStatuses" /></td>
        <td class="table-summary"><OwnerLinks :owners="row.owners" @select="showPerson" /></td>
        <td class="table-date">{{ row.proposedOn || '—' }}</td>
        <td class="table-date">{{ row.expectedCompletionDate || '—' }}</td>
        <td class="table-date">{{ row.requiredCompletionDate || '—' }}</td>
        <td class="table-date">{{ row.actualCompletionDate || '—' }}</td>
        <td><div class="actions"><RouterLink class="text-button" :to="supportLink(row)">详情</RouterLink>
          <RouterLink v-if="row.hasOaSource === false && session.can('PRESALES_SUPPORT', 'EDIT')" class="text-button" :to="supportLink(row, true)">编辑</RouterLink></div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <IssueBulkStatusDialog v-if="batch && canBatch" :target="batch.target" :rows="batch.rows" :submit-batch="presalesApi.batchStatus"
    @close="batch = undefined" @completed="batchCompleted" @reload="refresh" />
  <DetailsDrawer v-model="drawerOpen" :title="label + '概览'">
    <LoadFeedback :loading="drawerResult.loading.value" :failure="drawerResult.failure.value" @retry="drawerResult.reload">
      <PresalesInfo v-if="selected" :support="selected" />
    </LoadFeedback>
    <template v-if="selected" #footer><RouterLink class="button primary" :to="supportLink(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <IntegrationProjectDrawer v-model="integrationDrawerOpen" :project-id="integrationProjectId" :from="route.fullPath" />
  <PersonDetailDrawer v-model="personDrawerOpen" :user-id="selectedPersonId" :from="route.fullPath" />
  <ExportDialog v-model="exportOpen" resource="presales-supports" :filters="{ ...filters, workflowType }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>

<style scoped>
.presales-check { width: 1%; text-align: center; }
.integration-project-name { width: 190px; min-width: 110px; max-width: 190px; }
</style>
