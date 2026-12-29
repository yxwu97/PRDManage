<script setup lang="ts">
import { computed, onScopeDispose, ref, useId, useTemplateRef, watch } from 'vue'
import { issueApi, type HistoricalCandidate, type HistoricalScope, type HistoricalStatusWrite } from '../../api/issue'
import { presalesApi } from '../../api/presales'
import type { Page } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import StatusLabel from '../../components/common/StatusLabel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import type { EntityId } from '../../utils/decimalString'
import HistoricalDatePanel from './HistoricalDatePanel.vue'

const props = defineProps<{ mode: 'issue' | 'presales' }>()
const emit = defineEmits<{ completed: [] }>()
const { notify } = useNotice()
const { submit, pending, failure, fields } = useFormFeedback()
const api = computed(() => props.mode === 'issue' ? issueApi : presalesApi)
const dateHeading = computed(() => props.mode === 'issue' ? '申请日期' : '提出日期')
const open = ref(false)
const tabs = [
  { key: 'status', label: '历史状态更新' },
  { key: 'dates', label: '历史日期更新' },
] as const
type Tab = (typeof tabs)[number]['key']
const tabId = useId()
const activeTab = ref<Tab>('status')
const datePanel = useTemplateRef('datePanel')
const showDates = computed(() => props.mode === 'issue' && activeTab.value === 'dates')
const dialogPending = computed(() => pending.value || Boolean(datePanel.value?.pending))
const cutoffDate = ref('')
const scope = ref<HistoricalScope>('SELECTED')
const pageNum = ref(1)
const pageSize = ref(10)
const candidates = ref<Page<HistoricalCandidate>>()
const selected = ref<EntityId[]>([])
const loading = ref(false)
const loadFailure = ref('')
let sequence = 0

const checkedRows = computed(() =>
  candidates.value?.items.filter(row => selected.value.includes(row.id)) ?? [])
const canSubmit = computed(() =>
  !loading.value && !!cutoffDate.value && (scope.value === 'SELECTED'
    ? checkedRows.value.length > 0 : !!candidates.value?.total))

function clearCandidates() {
  sequence++
  selected.value = []
  candidates.value = undefined
  loading.value = false
  loadFailure.value = ''
  failure.value = ''
  fields.value = {}
}

function show() {
  activeTab.value = 'status'
  cutoffDate.value = ''
  pageNum.value = 1
  scope.value = 'SELECTED'
  open.value = true
  void loadCandidates()
}

function switchTab(tab: Tab) {
  if (activeTab.value === tab || dialogPending.value) return
  activeTab.value = tab
  if (tab === 'status') void loadCandidates()
  else clearCandidates()
}

function moveTab(event: KeyboardEvent, index: number) {
  const next = { ArrowLeft: 1 - index, ArrowRight: 1 - index, Home: 0, End: 1 }[event.key]
  if (next === undefined || dialogPending.value) return
  event.preventDefault()
  switchTab(tabs[next].key)
  const current = event.currentTarget as HTMLButtonElement
  current.parentElement?.querySelectorAll('button')[next]?.focus()
}

async function loadCandidates() {
  clearCandidates()
  const request = sequence
  loading.value = true
  try {
    const result = await api.value.historicalCandidates({
      cutoffDate: cutoffDate.value || undefined, pageNum: pageNum.value, pageSize: pageSize.value,
    })
    if (request !== sequence) return
    cutoffDate.value = result.cutoffDate
    candidates.value = result.page
  } catch (error) {
    if (request === sequence) loadFailure.value = describeError(error)
  } finally {
    if (request === sequence) loading.value = false
  }
}

function changeCutoff(value: string) {
  cutoffDate.value = value
  pageNum.value = 1
  clearCandidates()
}

function query() {
  pageNum.value = 1
  void loadCandidates()
}

function changePage(page: number) {
  pageNum.value = page
  void loadCandidates()
}

function changeSize(size: number) {
  pageSize.value = size
  query()
}

function update() {
  if (!canSubmit.value) return
  const date = cutoffDate.value
  const data: HistoricalStatusWrite = scope.value === 'SELECTED'
    ? { cutoffDate: date, scope: 'SELECTED', items: checkedRows.value.map(({ id, version }) => ({ id, version })) }
    : { cutoffDate: date, scope: 'ALL_MATCHING' }
  return submit(async () => {
    const result = await api.value.historicalStatus(data)
    notify(`已更新 ${result.updatedCount} 条，跳过 ${result.skippedCount} 条`)
    complete()
  })
}

function complete() {
  open.value = false
  emit('completed')
}

function updateActivePanel() {
  return showDates.value ? datePanel.value?.update() : update()
}

watch(open, visible => { if (!visible) clearCandidates() })
onScopeDispose(() => { sequence++ })
</script>

<template>
  <button class="button" type="button" @click="show">{{ mode === 'presales' ? '手工单历史状态更新' : '历史状态更新' }}</button>
  <ModalPanel v-model="open" class="historical-status-dialog" :class="{ 'historical-date-dialog': showDates }"
    :title="showDates ? '历史日期更新' : '历史状态更新'" :dismissible="!dialogPending">
    <div v-if="mode === 'issue'" class="historical-tabs" role="tablist" aria-label="历史更新方式">
      <button v-for="(tab, index) in tabs" :id="`${tabId}-${tab.key}`" :key="tab.key" type="button" role="tab"
        :aria-selected="activeTab === tab.key" :aria-controls="`${tabId}-panel`" :tabindex="activeTab === tab.key ? 0 : -1"
        :disabled="dialogPending" @click="switchTab(tab.key)" @keydown="moveTab($event, index)">
        {{ tab.label }}
      </button>
    </div>
    <div :id="mode === 'issue' ? `${tabId}-panel` : undefined" :role="mode === 'issue' ? 'tabpanel' : undefined"
      :aria-labelledby="mode === 'issue' ? `${tabId}-${activeTab}` : undefined">
      <HistoricalDatePanel v-if="showDates && open" ref="datePanel" @completed="complete" />
      <template v-else>
        <p class="historical-rule">
          将候选记录置为已关闭。归档日期依次取已有归档日期、预计完成日期、要求完成日期、{{ dateHeading }}，
          并在说明中追加源状态、更新日期和更新人。
        </p>
        <form class="historical-filters" @submit.prevent="query">
          <FormField label="截止日期" :error="fields.cutoffDate" required v-slot="{ id, descriptionId }">
            <input :id="id" :value="cutoffDate" type="date" required :disabled="pending" :aria-describedby="descriptionId"
              @input="changeCutoff(($event.target as HTMLInputElement).value)" />
          </FormField>
          <button class="button" type="submit" :disabled="pending || !cutoffDate">查询</button>
        </form>
        <p v-if="!loading && !loadFailure && !candidates" class="historical-query-hint">选择截止日期后查询候选记录。</p>
        <LoadFeedback :loading="loading" :failure="loadFailure" @retry="loadCandidates">
          <template v-if="candidates">
            <div v-if="candidates.items.length" class="table-scroll">
              <table aria-label="历史状态更新候选">
                <thead>
                  <tr>
                    <th scope="col">选择</th><th scope="col">编号</th>
                    <th scope="col" class="table-name">{{ mode === 'issue' ? '标题' : '名称' }}</th>
                    <th scope="col">源状态</th><th scope="col">{{ dateHeading }}</th><th scope="col">归档日期</th>
                    <th scope="col">预计完成日期</th><th scope="col">要求完成日期</th><th scope="col">拟更新归档日期</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="row in candidates.items" :key="row.id">
                    <td><input v-model="selected" :value="row.id" type="checkbox" :disabled="pending || scope !== 'SELECTED'"
                      :aria-label="'选择 ' + (row.issueNo ?? row.supportNo)" /></td>
                    <td class="mono">{{ row.issueNo ?? row.supportNo }}</td>
                    <td class="table-name"><span class="historical-title">{{ row.title }}</span></td>
                    <td><StatusLabel :status="row.status" /></td><td>{{ row.proposedOn }}</td>
                    <td>{{ row.actualCompletionDate || '—' }}</td><td>{{ row.expectedCompletionDate || '—' }}</td>
                    <td>{{ row.requiredCompletionDate || '—' }}</td><td>{{ row.targetActualCompletionDate }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="load-feedback">没有符合条件的记录</div>
            <ListPager :total="candidates.total" :page-num="pageNum" :page-size="pageSize" :disabled="pending"
              @page="changePage" @size="changeSize" />
            <fieldset class="historical-scope" :disabled="pending || !candidates.total">
              <legend>更新范围</legend>
              <label><input v-model="scope" type="radio" value="SELECTED" /> 仅更新本页已勾选记录（{{ checkedRows.length }} 条）</label>
              <label><input v-model="scope" type="radio" value="ALL_MATCHING" /> 更新当前截止日期下全部符合条件记录（共 {{ candidates.total }} 条）</label>
            </fieldset>
          </template>
        </LoadFeedback>
        <p v-if="failure" class="inline-error historical-failure" role="alert">{{ failure }}</p>
      </template>
    </div>
    <template #footer>
      <button class="button" type="button" :disabled="dialogPending" @click="open = false">取消</button>
      <button class="button primary" type="button"
        :disabled="dialogPending || !(showDates ? datePanel?.canSubmit : canSubmit)" @click="updateActivePanel">
        {{ dialogPending ? '正在更新…' : '确认更新' }}
      </button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.historical-status-dialog { width: min(1060px, calc(100% - 32px)); }
.historical-date-dialog { width: min(1300px, calc(100% - 32px)); }
.historical-tabs { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 12px; border-bottom: 1px solid var(--border); }
.historical-tabs button {
  padding: 8px 12px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.historical-tabs button[aria-selected='true'] { color: var(--accent); border-bottom-color: currentColor; font-weight: 600; }
.historical-status-dialog :deep(.historical-rule) {
  margin: 0 0 12px; padding: 9px 12px; background: var(--subtle); border-radius: 4px;
}
.historical-status-dialog :deep(.historical-filters), .historical-status-dialog :deep(.historical-scope) {
  display: flex; flex-wrap: wrap; gap: 8px 16px; align-items: end;
}
.historical-status-dialog :deep(.historical-filters) { margin-bottom: 12px; }
.historical-status-dialog :deep(.historical-query-hint) { margin: 12px 0; color: var(--muted); }
.historical-status-dialog :deep(.historical-scope) {
  margin: 12px 0 0; padding: 8px 12px; border: 1px solid var(--border); border-radius: 4px;
}
.historical-status-dialog :deep(.historical-scope label) { display: inline-flex; align-items: center; gap: 6px; }
.historical-status-dialog table { min-width: 850px; }
.historical-status-dialog :deep(th), .historical-status-dialog :deep(td) { padding: 8px; vertical-align: top; }
.historical-status-dialog :deep(th) { white-space: nowrap; }
.historical-status-dialog :deep(.table-name) { width: 240px; min-width: 120px; max-width: 240px; white-space: normal; }
.historical-status-dialog :deep(.historical-title) { display: block; max-width: 240px; overflow-wrap: anywhere; }
.historical-status-dialog :deep(.mono), .historical-status-dialog :deep(.historical-failure) { overflow-wrap: anywhere; }
</style>
