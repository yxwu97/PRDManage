<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { issueApi } from '../../api/issue'
import { overviewApi, type PeriodIssueOwner, type RecentIssue, type WorkbenchIssues, type WorkbenchIssueSort } from '../../api/overview'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import FormField from '../../components/common/FormField.vue'
import ListPager from '../../components/common/ListPager.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { usePageReady, useScrollRetention } from '../../composables/usePageReturn'
import type { EntityId } from '../../utils/decimalString'
import { issueStatuses, issueTypes } from '../issue/presentation'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import { workbenchPeriodIssueLink } from './navigation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ refreshKey: number }>()
const emit = defineEmits<{ person: [id: EntityId] }>()
const { state, changeSize, changeSort } = useListState('workbench-issues', { period: 'month' })
const result = ref<WorkbenchIssues>()
const loading = ref(false)
const loadFailure = ref('')
const priorities = ref<DictionaryItem[]>()
const loadingPriorities = ref(false)
const priorityFailure = ref('')
const editing = ref<RecentIssue>()
const dialogOpen = ref(false)
const selection = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
let generation = 0
let disposed = false

const sort = computed<WorkbenchIssueSort>(() => state.sort === 'PRIORITY' ? 'PRIORITY' : 'PROPOSED_DESC')
const periodMode = computed(() => state.filters.period === 'year' ? 'year' : 'month')
const period = computed(() => result.value?.periods[periodMode.value])
const people = computed(() => (period.value?.byOwner ?? []).slice().sort(compareOwner))
const max = computed(() => ownerTotal(people.value[0]))
const retainedPriority = computed(() => {
  const id = editing.value?.priorityItemId
  return id && !priorities.value?.some(item => item.id === id) ? id : null
})

function ownerTotal(owner?: PeriodIssueOwner) {
  return owner ? owner.completedCount + owner.incompleteCount : 0
}

function compareOwner(left: PeriodIssueOwner, right: PeriodIssueOwner) {
  const countOrder = ownerTotal(right) - ownerTotal(left)
  if (countOrder) return countOrder
  if (left.userId === null) return 1
  if (right.userId === null) return -1
  return left.userId.length - right.userId.length || left.userId.localeCompare(right.userId)
}

function width(count: number) {
  return count / Math.max(1, max.value) * 100 + '%'
}

function ownerIssueLink(row: WorkbenchIssues['currentByOwner'][number], from: string, overdue = false) {
  return { path: '/issues', query: {
    status: 'UNASSIGNED,IN_PROGRESS,RESOLVED', from,
    ...(row.userId ? { ownerId: row.userId, ownerName: row.displayName } : { unassignedOwner: 'true' }),
    ...(overdue ? { overdue: 'true' } : {}),
  } }
}

async function load() {
  if (disposed) return
  const request = ++generation
  loading.value = true
  loadFailure.value = ''
  try {
    const response = await overviewApi.workbenchIssues({ pageNum: state.pageNum, pageSize: state.pageSize, sort: sort.value })
    if (request !== generation) return
    const last = Math.max(1, Math.ceil(response.recent.total / response.recent.pageSize))
    if (state.pageNum > last) state.pageNum = last
    else result.value = response
  } catch (error) {
    if (request === generation) loadFailure.value = describeError(error)
  } finally {
    if (request === generation) loading.value = false
  }
}

async function loadPriorities() {
  if (loadingPriorities.value) return
  loadingPriorities.value = true
  priorityFailure.value = ''
  try {
    priorities.value = await dictionaryApi.options('ISSUE_PRIORITY')
  } catch (error) {
    priorityFailure.value = describeError(error)
  } finally {
    loadingPriorities.value = false
  }
}

function editPriority(issue: RecentIssue) {
  if (issue.hasOaSource !== false) return
  editing.value = issue
  selection.value = issue.priorityItemId ?? ''
  failure.value = ''
  fields.value = {}
  dialogOpen.value = true
  void loadPriorities()
}

function savePriority() {
  const issue = editing.value
  if (issue?.hasOaSource !== false) return
  if (!issue || !priorities.value || loadingPriorities.value || priorityFailure.value) return
  return submit(async () => {
    await issueApi.updatePriority(issue.id, issue.version, selection.value || null)
    if (disposed) return
    dialogOpen.value = false
    notify('优先级已保存')
    await load()
  })
}

watch([() => props.refreshKey, () => state.pageNum, () => state.pageSize, sort], load, { immediate: true })
usePageReady(loading)
useScrollRetention(loading)
onBeforeUnmount(() => { disposed = true; generation++ })
</script>

<template>
  <section class="surface overview-panel workbench-issues" aria-labelledby="workbench-issue-heading">
    <header class="overview-panel-header">
      <h2 id="workbench-issue-heading" class="overview-section-heading" tabindex="-1">需求与 Bug 工单统计</h2>
      <span v-if="result" class="overview-date">{{ result.businessDate }}</span>
    </header>
    <div v-if="loading || loadFailure" class="load-feedback">
      <p v-if="loading" role="status">正在加载工单…</p>
      <template v-else>
        <p role="alert">{{ loadFailure }}</p>
        <button class="button" type="button" @click="load">重试</button>
      </template>
    </div>
    <div v-if="result" class="workbench-issue-content">
      <div class="workbench-stats">
        <section class="trend-chart">
          <header class="workbench-chart-heading">
            <h3>当前未关闭工单</h3>
            <strong>{{ result.openCount }} 条</strong>
          </header>
          <div v-if="result.currentByOwner.length" class="overview-table-scroll workbench-owners"
            role="region" aria-label="当前未关闭工单责任人" tabindex="0">
            <table class="overview-table counts-table">
              <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">未关闭</th><th scope="col">逾期未关闭</th></tr></thead>
              <tbody>
                <tr v-for="row in result.currentByOwner" :key="row.userId ?? 'unassigned'">
                  <td class="table-name"><button v-if="row.userId" type="button" class="text-button overview-owner-name"
                    @click="emit('person', row.userId)">{{ row.displayName }}</button>
                    <span v-else class="overview-owner-name">{{ row.displayName }}</span>
                    <small v-if="row.userNo">{{ row.userNo }}</small></td>
                  <td><RouterLink class="text-button" :to="ownerIssueLink(row, $route.fullPath)">{{ row.openCount }}</RouterLink></td>
                  <td :class="{ late: row.overdueCount > 0 }"><RouterLink class="text-button"
                    :to="ownerIssueLink(row, $route.fullPath, true)">{{ row.overdueCount }}</RouterLink></td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="overview-empty">暂无未关闭工单</p>
        </section>
        <section v-if="period" class="trend-chart">
          <header class="workbench-chart-heading">
            <h3>期间工单 <strong>{{ period.total }} 条</strong></h3>
            <div class="actions" role="group" aria-label="工单统计期间">
              <button class="button" type="button" :aria-pressed="state.filters.period === 'month'"
                @click="state.filters.period = 'month'">当月</button>
              <button class="button" type="button" :aria-pressed="state.filters.period === 'year'"
                @click="state.filters.period = 'year'">当年</button>
            </div>
          </header>
          <template v-if="people.length">
            <p class="chart-legend">
              <span><i class="legend-dot" aria-hidden="true" />已完成</span>
              <span><i class="legend-dot stacked-open" aria-hidden="true" />未完成</span>
            </p>
            <div class="overview-table-scroll workbench-owners" role="region" aria-label="期间工单责任人" tabindex="0">
              <table class="overview-table counts-table">
                <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">任务量</th><th scope="col">已完成</th><th scope="col">未完成</th></tr></thead>
                <tbody>
                  <tr v-for="row in people" :key="row.userId ?? 'unassigned'">
                    <td class="table-name"><button v-if="row.userId" type="button" class="text-button overview-owner-name"
                      @click="emit('person', row.userId)">{{ row.displayName }}</button>
                      <span v-else class="overview-owner-name">{{ row.displayName }}</span>
                      <small v-if="row.userNo">{{ row.userNo }}</small></td>
                    <td class="stacked-cell">
                      <div class="stacked-count">
                        <div class="stacked-bar" aria-hidden="true">
                          <i class="stacked-done" :style="{ width: width(row.completedCount) }" />
                          <i class="stacked-open" :style="{ width: width(row.incompleteCount) }" />
                        </div>
                        <RouterLink class="text-button" :to="workbenchPeriodIssueLink(row, periodMode, 'total', result.businessDate, $route.fullPath)">
                          {{ ownerTotal(row) }}</RouterLink>
                      </div>
                    </td>
                    <td><RouterLink class="text-button" :to="workbenchPeriodIssueLink(row, periodMode, 'completed', result.businessDate, $route.fullPath)">
                      {{ row.completedCount }}</RouterLink></td>
                    <td><RouterLink class="text-button" :to="workbenchPeriodIssueLink(row, periodMode, 'incomplete', result.businessDate, $route.fullPath)">
                      {{ row.incompleteCount }}</RouterLink></td>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>
          <p v-else class="overview-empty">所选期间暂无工单</p>
        </section>
      </div>
      <IssueMonthlyChart :points="result.monthly" show-empty />
      <section class="trend-chart">
        <header class="workbench-chart-heading">
          <div>
            <h3>最近收到的任务</h3>
            <small>我负责的未关闭工单</small>
          </div>
          <label class="actions">排序
            <select :value="sort" aria-label="近期任务排序" @change="changeSort(($event.target as HTMLSelectElement).value)">
              <option value="PROPOSED_DESC">按申请日期倒序</option>
              <option value="PRIORITY">按优先级排序</option>
            </select>
          </label>
        </header>
        <div v-if="result.recent.items.length" class="overview-table-scroll">
          <table class="overview-table workbench-recent">
            <thead><tr><th scope="col" class="table-title">工单</th><th scope="col">类型</th><th scope="col">状态</th><th scope="col">申请日期</th>
              <th scope="col">优先级</th><th v-if="session.can('ISSUE', 'EDIT')" scope="col">操作</th></tr></thead>
            <tbody>
              <tr v-for="row in result.recent.items" :key="row.id">
                <td class="table-title">
                  <RouterLink :to="{ path: '/issues/' + row.id, query: { from: $route.fullPath } }">{{ row.title }}</RouterLink>
                  <small>{{ row.issueNo }}</small>
                </td>
                <td>{{ issueTypes[row.type] }}</td>
                <td><BusinessStatus :status="row.status" :labels="issueStatuses" /></td>
                <td class="table-date">{{ row.proposedOn }}</td>
                <td>{{ row.priorityLabel ?? '未设置' }}</td>
                <td v-if="session.can('ISSUE', 'EDIT')"><button v-if="row.hasOaSource === false" class="text-button" type="button" :disabled="loading" @click="editPriority(row)">调整优先级</button></td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="overview-empty">暂无我负责的未关闭工单</p>
        <ListPager :total="result.recent.total" :page-num="result.recent.pageNum" :page-size="result.recent.pageSize"
          @page="state.pageNum = $event" @size="changeSize" />
      </section>
    </div>
  </section>
  <ModalPanel v-model="dialogOpen" title="调整优先级" :dismissible="!pending">
    <p v-if="editing" class="form-context">{{ editing.issueNo }} · {{ editing.title }}</p>
    <form id="workbench-priority-form" @submit.prevent="savePriority">
      <p v-if="loadingPriorities" role="status">正在加载优先级…</p>
      <div v-else-if="priorityFailure">
        <p class="inline-error" role="alert">{{ priorityFailure }}</p>
        <button class="button" type="button" @click="loadPriorities">重试</button>
      </div>
      <FormField v-else label="优先级" :error="fields.priorityItemId" v-slot="{ id, descriptionId }">
        <select :id="id" v-model="selection" :aria-describedby="descriptionId">
          <option value="">未设置</option>
          <option v-if="retainedPriority" :value="retainedPriority">{{ editing?.priorityLabel ?? '原优先级' }}</option>
          <option v-for="item in priorities" :key="item.id" :value="item.id">{{ item.label }}</option>
        </select>
      </FormField>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    </form>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="dialogOpen = false">取消</button>
      <button class="button primary" type="submit" form="workbench-priority-form"
        :disabled="pending || loadingPriorities || !!priorityFailure">保存</button>
    </template>
  </ModalPanel>
</template>

<style scoped src="./overview.css"></style>
<style scoped>
.workbench-issues { margin-top: 16px; }
.workbench-issue-content { display: grid; gap: 14px; padding: 0 16px 16px; }
.workbench-stats { display: grid; grid-template-columns: minmax(0, 2fr) minmax(0, 3fr); gap: 14px; }
.workbench-chart-heading { display: flex; flex-wrap: wrap; gap: 8px; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.workbench-chart-heading strong { font-variant-numeric: tabular-nums; }
.workbench-chart-heading button[aria-pressed=true] { border-color: var(--accent); color: var(--accent); }
.workbench-owners { max-height: 282px; overflow: auto; }
.workbench-owners thead { position: sticky; top: 0; background: var(--surface); }
.counts-table :is(th, td):nth-child(n + 2) { text-align: right; font-variant-numeric: tabular-nums; white-space: nowrap; }
.counts-table .late .text-button { color: inherit; }
.stacked-cell { width: 34%; min-width: 80px; }
.stacked-count { display: flex; align-items: center; gap: 8px; }
.stacked-bar { flex: 1; display: flex; height: 10px; overflow: hidden; border-radius: 2px; }
.stacked-done { background: var(--accent); }
.stacked-open { background: var(--warning); }
.workbench-recent td:not(:first-child) { white-space: nowrap; }
@media (max-width: 1050px) { .workbench-stats { grid-template-columns: minmax(0, 1fr); } }
</style>
