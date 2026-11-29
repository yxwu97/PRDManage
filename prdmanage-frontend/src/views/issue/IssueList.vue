<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { issueApi, type Issue, type IssueBatchStatusResult, type IssueBatchTarget, type IssueQuery } from '../../api/issue'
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
import ExportDialog from '../../components/common/ExportDialog.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import IssueAssociationSelect from './IssueAssociationSelect.vue'
import IssueBulkStatusDialog from './IssueBulkStatusDialog.vue'
import IssueInfo from './IssueInfo.vue'
import { idFrom } from '../rd/presentation'
import { issueAssociations, issueSorts, issueStatuses, issueTypes } from './presentation'

import { reasonLabels } from '../../api/oaSync'
import { useSessionStore } from '../../stores/session'
import OaSyncDialog from './OaSyncDialog.vue'

const session = useSessionStore()
const oaFilters = { ALL: '全部待维护', ...reasonLabels }
const route = useRoute()
const params = ['rdProjectId', 'moduleItemId', 'ownerId', 'proposedBy', 'userId', 'priorityItemId', 'type', 'status', 'unlinked', 'oaPending', 'q',
  ...issueAssociations.map(association => association.id)]
const queryText = (name: string) => typeof route.query[name] === 'string' ? route.query[name] as string : ''
const external = params.map(queryText)
const statuses = (Array.isArray(route.query.status) ? route.query.status : [route.query.status])
  .flatMap(value => typeof value === 'string' ? value.split(',') : []).filter(value => value in issueStatuses).join(',')
const cacheKey = external.some(Boolean) || statuses ? 'issues-' + external.join('|') + statuses : 'issues'
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, {
  oaPending: queryText('oaPending') in oaFilters ? queryText('oaPending') : '',
  q: queryText('q'), type: queryText('type') in issueTypes ? queryText('type') : '', status: statuses,
  priorityItemId: idFrom(route.query.priorityItemId) ?? '', rdProjectId: idFrom(route.query.rdProjectId) ?? '',
  integrationProjectId: idFrom(route.query.integrationProjectId) ?? '', productId: idFrom(route.query.productId) ?? '',
  deviceModelId: idFrom(route.query.deviceModelId) ?? '', softwareProductId: idFrom(route.query.softwareProductId) ?? '',
  moduleItemId: queryText('moduleItemId') === 'UNCLASSIFIED' ? 'UNCLASSIFIED' : idFrom(route.query.moduleItemId) ?? '',
  ownerId: idFrom(route.query.ownerId) ?? '', proposedBy: idFrom(route.query.proposedBy) ?? '',
  userId: idFrom(route.query.userId) ?? '', unlinked: route.query.unlinked === 'true' ? 'true' : '',
})
const filters = computed<IssueQuery>(() => ({
  oaPending: (state.filters.oaPending || undefined) as IssueQuery['oaPending'],
  q: state.filters.q.trim() || undefined, type: (state.filters.type || undefined) as IssueQuery['type'],
  status: state.filters.status || undefined, priorityItemId: state.filters.priorityItemId || undefined,
  rdProjectId: state.filters.rdProjectId || undefined, moduleItemId: state.filters.moduleItemId || undefined,
  integrationProjectId: state.filters.integrationProjectId || undefined, productId: state.filters.productId || undefined,
  deviceModelId: state.filters.deviceModelId || undefined, softwareProductId: state.filters.softwareProductId || undefined,
  ownerId: state.filters.ownerId || undefined, proposedBy: state.filters.proposedBy || undefined,
  userId: state.filters.userId || undefined, unlinked: state.filters.unlinked === 'true',
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, issueApi.list)
const { notify } = useNotice()
type BatchRow = Pick<Issue, 'id' | 'version' | 'status' | 'issueNo' | 'requiredCompletionDate'>
const checked = ref(new Set<string>())
const batch = ref<{ target: IssueBatchTarget; rows: BatchRow[] }>()
const allChecked = computed(() => rows.value.length > 0 && checked.value.size === rows.value.length)
const partlyChecked = computed(() => checked.value.size > 0 && !allChecked.value)
const priorities = ref<DictionaryItem[]>([])
const modules = ref<DictionaryItem[]>([])
const projects = ref<Project[]>([])
const selected = ref<Issue>()
const drawerOpen = ref(false)
const exportOpen = ref(false)
watch([filters, () => state.pageNum, () => state.pageSize, () => state.sort, () => route.fullPath], clearSelection, { flush: 'sync' })
onMounted(async () => {
  const [priority, module, project] = await Promise.allSettled([
    dictionaryApi.options('ISSUE_PRIORITY'), dictionaryApi.options('ISSUE_PRODUCT_MODULE'),
    allPages(page => projectApi.list(page)),
  ])
  if (priority.status === 'fulfilled') priorities.value = priority.value
  if (module.status === 'fulfilled') modules.value = module.value
  if (project.status === 'fulfilled') projects.value = project.value
})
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
  checked.value = new Set(selected ? rows.value.map(row => row.id) : [])
}
function confirmBatch(target: IssueBatchTarget) {
  const selectedRows = rows.value.filter(row => checked.value.has(row.id))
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
function issueLink(row: Issue, edit = false) {
  return { path: '/issues/' + row.id + (edit ? '/edit' : ''), query: { from: route.fullPath } }
}
</script>
<template>
  <div class="actions page-actions">
    <OaSyncDialog v-if="session.user?.systemAdmin" @finished="refresh" />
    <RouterLink class="button primary" :to="{ path: '/issues/new', query: { from: route.fullPath,
      rdProjectId: filters.rdProjectId, integrationProjectId: filters.integrationProjectId, productId: filters.productId,
      deviceModelId: filters.deviceModelId, softwareProductId: filters.softwareProductId } }">新建需求 / Bug</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">标题或编号<input v-model="state.draft.q" maxlength="200" placeholder="输入标题或编号" /></label>
    <label class="filter-field">类型<BusinessSelect v-model="state.draft.type" :choices="issueTypes" placeholder="全部类型" /></label>
    <label class="filter-field">状态<BusinessSelect v-model="state.draft.status"
      :choices="state.draft.status.includes(',') ? { ...issueStatuses, [state.draft.status]: '多种状态' } : issueStatuses" placeholder="全部状态" /></label>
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
      @update:model-value="state.draft.ownerId = $event || ''" /></div>
    <label class="form-check"><input v-model="state.draft.unlinked" type="checkbox" true-value="true" false-value="" />仅未关联研发项目</label>
  </ListFilters>
  <BusinessResults title="需求与 Bug 清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="refresh" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="issueSorts" @update:model-value="changeSort" /></label>
      <button class="button" type="button" @click="confirmBatch('CLOSED')">标志关闭</button>
      <button class="button" type="button" @click="confirmBatch('RESOLVED')">标志解决</button>
      <button class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr>
        <th class="issue-check"><input type="checkbox" aria-label="选择本页工单"
          :checked="allChecked" :indeterminate.prop="partlyChecked" @change="checkPage(($event.target as HTMLInputElement).checked)" /></th>
        <th>工单编号</th><th class="table-title">标题</th><th>类型</th><th>优先级</th><th>状态</th><th>责任人</th><th>申请日期</th><th>要求完成日期</th><th>操作</th>
      </tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td class="issue-check"><input type="checkbox" :aria-label="'选择工单 ' + row.issueNo"
          :checked="checked.has(row.id)" @change="checkRow(row.id, ($event.target as HTMLInputElement).checked)" /></td>
        <td class="mono">{{ row.issueNo }}</td>
        <td class="table-title"><button class="text-button" type="button" @click="summary(row)">{{ row.title }}</button></td>
        <td>{{ issueTypes[row.type] }}</td><td>{{ row.priorityLabel || '—' }}</td>
        <td><BusinessStatus :status="row.status" :labels="issueStatuses" /></td>
        <td class="table-summary">{{ row.ownerNames || '—' }}</td>
        <td class="table-date">{{ row.proposedOn || '—' }}</td><td class="table-date">{{ row.requiredCompletionDate || '—' }}</td>
        <td><div class="actions"><RouterLink class="text-button" :to="issueLink(row)">详情</RouterLink>
          <RouterLink class="text-button" :to="issueLink(row, true)">编辑</RouterLink></div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <IssueBulkStatusDialog v-if="batch" :target="batch.target" :rows="batch.rows"
    @close="batch = undefined" @completed="batchCompleted" @reload="refresh" />
  <DetailsDrawer v-model="drawerOpen" title="需求 / Bug 概览">
    <IssueInfo v-if="selected" :issue="selected" />
    <template v-if="selected" #footer><RouterLink class="button primary" :to="issueLink(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="issues" :filters="{ ...filters }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.issue-check { width: 1%; text-align: center; }
</style>
