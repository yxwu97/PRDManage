<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { overviewApi, type AlertPeopleFilter, type IssueMetrics, type IssueOwnerOption, type ProjectFilter } from '../../api/overview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import IssueMonthlyChart from './IssueMonthlyChart.vue'
import IssueOverdueChart from './IssueOverdueChart.vue'

const props = defineProps<{ project?: ProjectFilter; refreshKey: number }>()
const emit = defineEmits<{ alerts: [people?: AlertPeopleFilter]; forbidden: []; invalidProject: [] }>()
const totalKey = 'TOTAL'
const unassignedKey = 'UNASSIGNED'
const ownerLimit = 20
const metrics = ref<IssueMetrics>()
const selection = ref([totalKey])
const includeInactive = ref(false)
const loading = ref(false)
const failure = ref('')
let generation = 0
const ownerIds = computed(() => selection.value.filter(isOwner))
const ownerOptions = computed(() => (metrics.value?.ownerOptions ?? [])
  .filter(owner => includeInactive.value || owner.status === 'ACTIVE'))
const ownerLabels = computed(() => new Map((metrics.value?.ownerOptions ?? [])
  .map(owner => [owner.userId, ownerLabel(owner)])))

function peopleFilter(ownerId: string | null): AlertPeopleFilter {
  return ownerId === null ? { unassigned: true } : { ownerId }
}

function isOwner(key: string) {
  return key !== totalKey && key !== unassignedKey
}

function ownerLabel(owner: IssueOwnerOption) {
  const label = owner.displayName + ' · ' + owner.userNo
  return owner.status === 'DISABLED' ? label + ' · 已离职' : label
}

async function load() {
  const request = ++generation
  const project = props.project
  loading.value = true
  failure.value = ''
  try {
    const result = await overviewApi.issueMetrics(project, {
      includeTotal: selection.value.includes(totalKey),
      unassigned: selection.value.includes(unassignedKey),
      ownerIds: ownerIds.value,
      includeInactive: includeInactive.value,
    })
    if (request === generation) metrics.value = result
  } catch (error) {
    if (request !== generation) return
    if (error instanceof ApiError && error.status === 403) {
      metrics.value = undefined
      emit('forbidden')
    } else if (error instanceof ApiError && error.status === 404 && project) {
      metrics.value = undefined
      emit('invalidProject')
    } else {
      failure.value = describeError(error)
    }
  } finally {
    if (request === generation) loading.value = false
  }
}

function changeSelection(values: string[]) {
  if (values.filter(isOwner).length > ownerLimit) return
  selection.value = values.length ? values : [totalKey]
  void load()
}

function changeInactive(checked: boolean) {
  includeInactive.value = checked
  if (checked) {
    void load()
  } else {
    const retired = new Set(metrics.value?.ownerOptions.filter(owner => owner.status === 'DISABLED').map(owner => owner.userId))
    changeSelection(selection.value.filter(key => !retired.has(key)))
  }
}

watch([() => props.project?.projectType, () => props.project?.projectId, () => props.refreshKey],
  ([type, id], previous) => {
    if (type !== previous?.[0] || id !== previous?.[1]) {
      selection.value = [totalKey]
      metrics.value = undefined
    }
    void load()
  }, { immediate: true })
onBeforeUnmount(() => { generation++ })
</script>

<template>
  <section class="surface overview-panel issue-cockpit" aria-label="需求与 Bug 逾期与趋势" :aria-busy="loading">
    <header class="overview-panel-header">
      <h2>需求与 Bug 逾期与趋势</h2>
      <span v-if="metrics" class="overview-date">{{ metrics.businessDate }}</span>
    </header>
    <template v-if="metrics">
      <div class="issue-summary-grid">
        <dl class="issue-counts">
          <div>
            <dt><button type="button" class="text-button" @click="emit('alerts')">逾期工单数</button></dt>
            <dd>{{ metrics.overdue }}</dd>
          </div>
          <div>
            <dt>超级预警<small>逾期超过 {{ metrics.superOverdueDays }} 天</small></dt>
            <dd class="late">{{ metrics.superOverdue }}</dd>
          </div>
        </dl>
        <div class="overview-table-scroll owner-breakdown" role="region" aria-label="责任人工单统计" tabindex="0">
          <table v-if="metrics.byOwner.length" class="overview-table">
            <colgroup><col class="owner-name"><col class="owner-overdue"><col class="owner-super">
              <col class="owner-completed"><col class="owner-open"></colgroup>
            <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col">逾期工单数</th>
              <th scope="col">超级预警</th><th scope="col">当月完成数量</th><th scope="col">未关闭数量</th></tr></thead>
            <tbody>
              <tr v-for="row in metrics.byOwner" :key="row.ownerId ?? 'unassigned'">
                <td class="table-name"><button type="button" class="text-button" @click="emit('alerts', peopleFilter(row.ownerId))">{{ row.displayName }}</button>
                  <small v-if="row.userNo">{{ row.userNo }}</small></td>
                <td>{{ row.overdue }}</td>
                <td :class="{ late: row.superOverdue > 0 }">{{ row.superOverdue }}</td>
                <td>{{ row.monthCompleted }}</td>
                <td>{{ row.openCount }}</td>
              </tr>
            </tbody>
          </table>
          <p v-else class="overview-empty">暂无相关工单统计</p>
        </div>
      </div>
      <div class="trend-toolbar">
        <p class="overview-date">按当前归属及已知日期回算</p>
        <div class="trend-filters">
          <label for="issue-trend-owners">趋势负责人</label>
          <ElSelect id="issue-trend-owners" class="trend-select" aria-label="工单趋势负责人"
            :model-value="selection" multiple filterable clearable collapse-tags collapse-tags-tooltip fit-input-width
            placeholder="选择负责人" @update:model-value="changeSelection">
            <ElOption label="总数" :value="totalKey" />
            <ElOption label="未分派" :value="unassignedKey" />
            <ElOption v-for="owner in ownerOptions" :key="owner.userId" :label="ownerLabels.get(owner.userId)"
              :value="owner.userId" :title="ownerLabels.get(owner.userId)"
              :disabled="ownerIds.length >= ownerLimit && !selection.includes(owner.userId)" />
          </ElSelect>
          <label class="trend-inactive">
            <input type="checkbox" :checked="includeInactive"
              @change="changeInactive(($event.target as HTMLInputElement).checked)" />
            显示已离职人员
          </label>
          <span v-if="ownerIds.length === ownerLimit" class="overview-date">已选 {{ ownerLimit }} 名负责人</span>
        </div>
      </div>
    </template>

    <LoadFeedback v-if="loading || failure" :loading="loading" :failure="failure" @retry="load" />
    <div v-if="metrics" v-show="!failure" class="issue-trends">
      <IssueOverdueChart :daily-series="metrics.dailySeries" :owner-labels="ownerLabels"
        :missing-end-date-count="metrics.missingEndDateCount" />
      <IssueMonthlyChart :points="metrics.monthly" />
    </div>
  </section>
</template>

<style scoped src="./overview.css"></style>
<style scoped>
.issue-cockpit { margin-top: 16px; }
.issue-summary-grid { display: grid; grid-template-columns: minmax(230px, 1fr) minmax(0, 2.6fr); gap: 16px; padding-inline: 16px; }
.issue-counts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); align-content: start; gap: 12px; margin: 0; }
.issue-counts > div { border: 1px solid var(--border); border-radius: 4px; padding: 12px; }
.issue-counts dd { font-size: 24px; margin: 6px 0 0; font-variant-numeric: tabular-nums; }
.owner-breakdown { border: 1px solid var(--border); border-radius: 4px; max-height: 252px; overflow: auto; }
.owner-breakdown .overview-table { table-layout: fixed; min-width: 482px; }
.owner-breakdown .table-name { min-width: 0; }
.owner-name { width: 27%; }
.owner-overdue { width: 17%; }
.owner-super { width: 15%; }
.owner-completed { width: 23%; }
.owner-open { width: 18%; }
.owner-breakdown :is(th, td) { padding-inline: 9px; }
.owner-breakdown th { position: sticky; top: 0; background: var(--surface); border-top: 0; }
.owner-breakdown :is(th, td):nth-child(n + 2) { text-align: right; font-variant-numeric: tabular-nums; white-space: nowrap; }
.trend-toolbar { display: flex; justify-content: space-between; gap: 8px 16px; flex-wrap: wrap; align-items: center; padding: 12px 16px 0; }
.trend-toolbar p { margin: 0; }
.trend-filters { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 12px; width: min(100%, 520px); min-width: 0; }
.trend-select { flex: none; width: min(100%, 290px); }
.trend-select :deep(.el-select__input) { min-height: 0; }
.trend-inactive { display: inline-flex; align-items: center; gap: 5px; }
.trend-inactive input { min-height: 0; margin: 0; accent-color: var(--accent); }
.issue-trends { display: grid; gap: 14px; padding: 14px 16px 16px; }
@media (max-width: 1050px) { .issue-summary-grid { grid-template-columns: minmax(0, 1fr); } }
</style>
