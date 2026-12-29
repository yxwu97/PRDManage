<script setup lang="ts">
import { computed, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { AdjustmentLocator, AdjustmentOperation, AdjustmentReceipt, AdjustmentTarget, ReviewAdjustmentRow } from '../../api/monthlyReview'
import { formatTime } from '../../utils/format'
import AdjustmentPersonSelect from './AdjustmentPersonSelect.vue'
import ReviewAdjustmentDetail from './ReviewAdjustmentDetail.vue'
import ReviewManualForm from './ReviewManualForm.vue'
import ReviewAdjustmentHistory from './ReviewAdjustmentHistory.vue'
import { eventKinds } from '../performance/review/reviewEvents'
import { onReviewChanged } from '../performance/review/reviewRefresh'
import { adjustmentStates, adjustmentTypes, deduction, isDeduction, locatorOf, points, rowIdentity } from './adjustments'
import { useAdjustmentList } from './useAdjustmentList'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { useSessionStore } from '../../stores/session'
import IssueOverviewDrawer from '../issue/IssueOverviewDrawer.vue'
import PresalesOverviewDrawer from '../presales/PresalesOverviewDrawer.vue'
import RdProjectDrawer from '../rd/RdProjectDrawer.vue'
import {
  adjustmentBusinessLabel, adjustmentModuleLabels, formatAdjustmentScore,
  useAdjustmentDrawers, useAdjustmentRemoval,
} from './presentation'

const route = useRoute()
const session = useSessionStore()
const { ids, open, showPerson, showBusiness } = useAdjustmentDrawers()
const detail = shallowRef<AdjustmentTarget & AdjustmentLocator>()
const history = shallowRef<{ target: AdjustmentTarget; displayName?: string; locator?: AdjustmentLocator; focusChange?: string }>()
const receipt = shallowRef<AdjustmentReceipt>()
const action = shallowRef<Exclude<AdjustmentOperation, 'ADD'>>()
const creating = shallowRef(false)
const saving = shallowRef(false)
const stale = shallowRef(false)
const { state, query, changeSize, enter, loading, failure, total, legacyRows, monthlyRows, context, monthly, active,
  suspended, liveText, canWriteLegacy, period, selectedPerson, message, switchMonth, reload, reloadAndRestore, cancelRestore } = useAdjustmentList(invalidate, clearDialogs)
watch([detail, history, creating], () => {
  if (detail.value || history.value || creating.value) cancelRestore()
}, { flush: 'sync' })
const choices = computed(() => {
  const list = period.value
  if (!monthly.value || !list?.revision || list.roleRefreshPending || !list.periodVersion || list.periodState === 'FROZEN') return []
  const person = selectedPerson.value
  return list.allowedCreates.filter(key => !isDeduction(key) && (!person || person.actions?.[key]?.includes('ADD')))
})
onReviewChanged(month => {
  if (!monthly.value || state.filters.assessmentMonth !== month) return
  invalidate()
})
function invalidate() {
  if (detail.value || creating.value || history.value) stale.value = true
  else void reload()
}
function clearDialogs() {
  for (const key of Object.keys(open) as (keyof typeof open)[]) {
    open[key] = false
    ids[key] = null
  }
  stale.value = creating.value = saving.value = false
  detail.value = history.value = receipt.value = action.value = undefined
}
function close() {
  cancelRestore()
  history.value = undefined
  creating.value = false
  detail.value = undefined
  receipt.value = undefined
  if (stale.value) {
    stale.value = false
    void reload()
  }
}
function showHistory(row?: ReviewAdjustmentRow) {
  const target = row ?? selectedPerson.value
  const indicator = row?.indicator || state.filters.indicator
  const revision = period.value?.revision
  if (!target || !indicator || !revision) return
  history.value = { target: { userId: target.userId, indicator, revision },
    displayName: target.displayName + ' · ' + target.userNo,
    locator: row ? historyLocator(row) : undefined }
}
function historyLocator(row: ReviewAdjustmentRow): AdjustmentLocator {
  if ('deleted' in row && row.deleted && row.changeId) return { changeId: row.changeId }
  // inputId identifies only one publication. History must survive a new revision or reassignment.
  if (row.sourceType && row.sourceKey) return { sourceType: row.sourceType, sourceKey: row.sourceKey }
  return locatorOf(row)
}
function closeHistory() {
  history.value = undefined
  if (!detail.value) close()
}
const periodVersion = computed(() => !period.value?.roleRefreshPending && period.value?.revision === detail.value?.revision && period.value?.periodState !== 'FROZEN'
  ? period.value?.periodVersion : undefined)
function inspect(row: ReviewAdjustmentRow, operation?: Exclude<AdjustmentOperation, 'ADD'>) {
  if (!period.value?.revision) return
  action.value = operation
  receipt.value = undefined
  detail.value = { revision: period.value.revision, userId: row.userId, indicator: row.indicator, ...locatorOf(row) }
}
function saved(result: AdjustmentReceipt) {
  creating.value = stale.value = false
  const { revision, userId, indicator, locator, changeId } = result
  const position = 'inputId' in locator ? { inputId: locator.inputId }
    : locator.deleted ? { changeId } : { eventKey: locator.eventKey }
  receipt.value = result
  action.value = undefined
  detail.value = { userId, indicator, revision, ...position }
  void reload()
}
function refresh() {
  const month = state.filters.assessmentMonth
  const previous = receipt.value?.month === month ? receipt.value : undefined
  const target = previous ?? history.value?.target
  const focusChange = previous?.changeId ?? history.value?.focusChange
  const locator = focusChange ? { changeId: focusChange } : history.value?.locator
  creating.value = stale.value = false
  history.value = undefined
  detail.value = undefined
  receipt.value = undefined
  if (!target) return void reload()
  const { userId, indicator } = target
  reloadAndRestore(revision => {
    if (month !== state.filters.assessmentMonth) return
    history.value = { target: { userId, indicator, revision }, locator, focusChange }
  })
}
const userFilter = computed({
  get: () => state.draft.userId || null,
  set: value => { state.draft.userId = value ?? '' },
})
const { row: deleting, open: deleteOpen, pending: deletingBusy, failure: deleteFailure,
  ask: askToDelete, confirm: confirmDelete } = useAdjustmentRemoval(reload)
</script>

<template>
  <p v-if="context?.cutoverState === 'PREPARING'" class="muted">制度切换准备中，暂停新增、编辑和删除。</p>
  <p v-else-if="context?.canViewLegacy && active && !monthly && state.filters.assessmentMonth" class="muted">历史只读 · 截至 {{ context?.legacyLastMonth }}</p>
  <p v-if="liveText" class="muted" role="status">{{ liveText }}</p>
  <ListFilters v-if="context && !suspended" @query="query" @reset="enter()">
    <label class="filter-field">考核月份
      <input v-model="state.draft.assessmentMonth" type="month" :min="context.canViewLegacy ? '1000-01' : context.activationMonth || undefined" max="9999-12" :required="active"
        @change="active && switchMonth()" />
    </label>
    <template v-if="monthly">
      <label class="filter-field">类型
        <select id="adjustment-indicator" v-model="state.draft.indicator" @change="query">
          <option value="">全部类型</option>
          <option v-for="(label, code) in adjustmentTypes" :key="code" :value="code">{{ label }}</option>
        </select>
      </label>
      <label class="filter-field" for="adjustment-user-filter">员工
        <AdjustmentPersonSelect id="adjustment-user-filter" v-model="selectedPerson"
          :month="state.filters.assessmentMonth" :indicator="state.filters.indicator || undefined" />
      </label>
    </template>
    <template v-else-if="context.canViewLegacy">
      <label class="filter-field">考核模块
        <BusinessSelect v-model="state.draft.moduleType" :choices="adjustmentModuleLabels" placeholder="全部模块" />
      </label>
      <label class="filter-field" for="adjustment-user-filter">责任人
        <AdjustmentPersonSelect v-if="active && state.filters.assessmentMonth" :key="state.filters.assessmentMonth"
          id="adjustment-user-filter" v-model="selectedPerson" :month="state.filters.assessmentMonth" archive />
        <PersonSelect v-else-if="!active" id="adjustment-user-filter" v-model="userFilter" include-inactive />
        <input v-else id="adjustment-user-filter" disabled placeholder="请先选择月份" />
      </label>
    </template>
    <label class="filter-field">关键词
      <input v-model="state.draft.q" :placeholder="monthly ? '编号、名称、说明、依据编号' : '业务名称、编号或调整说明'" maxlength="120" />
    </label>
    <RouterLink v-if="canWriteLegacy && session.can('PERFORMANCE_ADJUSTMENT', 'CREATE')" class="button primary"
      :to="{ name: 'performance-adjustment-new', query: { from: route.fullPath } }">新建绩效调整</RouterLink>
    <button v-if="choices.length" class="button" type="button" @click="creating = true">新增</button>
    <button v-if="period?.revision" class="button" type="button" :disabled="!selectedPerson || !state.filters.indicator"
      title="选择员工和类型后，可查看包含已删除事项的历史" @click="showHistory()">调整历史</button>
  </ListFilters>
  <BusinessResults title="绩效调整清单" heading-id="adjustment-results" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" :empty-text="message" @retry="reload" @page="state.pageNum = $event" @size="changeSize">
    <template v-if="monthly && period?.revision" #actions>
      <span class="muted">核算截至 {{ period.cutoffDate }} · 月表版本 {{ period.revision }}
        {{ period.periodState === 'FROZEN' ? ' · 已冻结' : '' }}</span>
    </template>
    <table v-if="monthly" class="list-table monthly-table">
      <thead><tr>
        <th scope="col">考核月份</th><th scope="col">类型</th><th scope="col" class="table-name person-name">员工</th>
        <th scope="col" class="table-name business-name">业务或事项名称与编号</th>
        <th scope="col" class="score">原始分值</th><th scope="col" class="score">调整后分值</th>
        <th scope="col" class="explanation">说明</th><th scope="col" class="table-name person-name">操作人</th>
        <th scope="col">操作时间</th><th scope="col">状态</th><th scope="col">操作</th>
      </tr></thead>
      <tbody>
        <tr v-for="row in monthlyRows" :key="rowIdentity(row)" :data-adjustment-row="rowIdentity(row)">
          <td class="mono">{{ row.month }}</td><td>{{ adjustmentTypes[row.indicator] }}</td>
          <td class="table-name person-name">{{ row.displayName }}<small>{{ row.userNo }}</small></td>
          <td class="table-name business-name">{{ eventKinds[row.indicator]?.[row.kind ?? ''] || row.title || '—' }}
            <small>{{ row.businessNo || row.evidenceRef || '—' }}</small></td>
          <td class="score">{{ isDeduction(row.indicator) ? deduction(row.originalDeduction) : points(row.previousSignedPoints) }}</td>
          <td class="score">{{ isDeduction(row.indicator) ? deduction(row.effectiveDeduction) : points(row.signedPoints) }}</td>
          <td class="explanation">{{ row.description || '—' }}
            <small v-if="row.retainedDescription">保留的原说明　{{ row.retainedDescription }}</small>
          </td>
          <td class="table-name person-name">{{ row.changedByName || (row.status === 'MANUAL' ? '无历史记录' : '—') }}</td>
          <td class="changed-at">{{ formatTime(row.changedAt) }}</td>
          <td>{{ row.scoringMode === 'RECORD_ONLY' ? '仅登记，不计分' : adjustmentStates[row.status] }}</td>
          <td><div class="actions">
            <button class="text-button" type="button" @click="inspect(row)">详情</button>
            <template v-if="!period?.roleRefreshPending">
              <button v-if="row.actions?.includes('SET')" class="text-button" type="button" @click="inspect(row, 'SET')">修改扣分</button>
              <button v-if="row.actions?.includes('RESTORE')" class="text-button" type="button" @click="inspect(row, 'RESTORE')">恢复规则值</button>
              <button v-if="row.actions?.includes('EDIT')" class="text-button" type="button" @click="inspect(row, 'EDIT')">编辑</button>
              <button v-if="row.actions?.includes('REMOVE')" class="text-button danger" type="button" @click="inspect(row, 'REMOVE')">删除</button>
            </template>
            <button class="text-button" type="button" @click="showHistory(row)">历史</button>
          </div></td>
        </tr>
      </tbody>
    </table>
    <table v-else class="list-table adjustment-table">
      <thead><tr>
        <th scope="col">考核月份</th><th scope="col" class="table-name person-name">责任人</th>
        <th scope="col">考核模块</th><th scope="col" class="table-name business-name">业务名称</th>
        <th scope="col" class="score">绩效扣分</th><th scope="col" class="score">调整分值</th>
        <th scope="col" class="score">调整后得分</th><th scope="col" class="table-name person-name">调整人</th>
        <th scope="col">调整日期</th><th scope="col">操作</th>
      </tr></thead>
      <tbody>
        <tr v-for="row in legacyRows" :key="row.id">
          <td class="mono">{{ row.assessmentMonth }}</td>
          <td class="table-name person-name">
            <button class="text-button" type="button" @click="showPerson(row.userId)">{{ row.userName }}</button>
          </td>
          <td>{{ adjustmentModuleLabels[row.moduleType] }}</td>
          <td class="table-name business-name">
            <button v-if="row.businessReadable && row.businessId && row.moduleType !== 'OTHER'"
              class="text-button" type="button" @click="showBusiness(row)">{{ adjustmentBusinessLabel(row) }}</button>
            <template v-else>{{ adjustmentBusinessLabel(row) }}</template>
          </td>
          <td class="score">{{ row.performanceDeduction.toFixed(1) }}</td>
          <td class="score">{{ formatAdjustmentScore(row.adjustmentScore) }}</td>
          <td class="score">{{ row.scoreAfterAdjustment.toFixed(1) }}</td>
          <td class="table-name person-name">
            <button class="text-button" type="button" @click="showPerson(row.adjustedBy)">{{ row.adjustedByName }}</button>
          </td>
          <td class="table-date mono">{{ row.adjustedOn }}</td>
          <td><div class="actions row-actions">
            <RouterLink class="text-button" :to="{ name: 'performance-adjustment-detail', params: { id: row.id }, query: { from: route.fullPath } }">
              详情
            </RouterLink>
            <RouterLink v-if="canWriteLegacy && session.can('PERFORMANCE_ADJUSTMENT', 'EDIT')" class="text-button"
              :to="{ name: 'performance-adjustment-edit', params: { id: row.id }, query: { from: route.fullPath } }">编辑</RouterLink>
            <button v-if="canWriteLegacy && session.can('PERFORMANCE_ADJUSTMENT', 'DELETE')" class="text-button danger" type="button"
              @click="askToDelete(row)">删除</button>
          </div></td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <ModalPanel v-if="creating && period?.revision && period.periodVersion" :model-value="true" drawer
    :title="period.month + ' · 新增绩效调整'" :dismissible="!saving" @update:model-value="close">
    <p v-if="stale" role="alert">月表已更新，请取消后重新核对。</p>
    <ReviewManualForm :stale="stale" :rule-version="period.ruleVersion" operation="ADD" :month="period.month" :revision="period.revision" :period-version="period.periodVersion"
      :choices="choices" :selected-person="selectedPerson" :indicator="choices.find(code => code === state.filters.indicator)"
      @cancel="close" @refresh="refresh" @busy="saving = $event" @saved="saved" />
  </ModalPanel>
  <ReviewAdjustmentDetail v-if="detail" :month="state.filters.assessmentMonth" :target="detail" :receipt="receipt" :stale="stale"
    :initial-action="action" :rule-version="period?.ruleVersion" :period-version="periodVersion" @close="close" @refresh="refresh" @saved="saved" @history="showHistory" />
  <ReviewAdjustmentHistory v-if="history" v-bind="history" :month="state.filters.assessmentMonth" :invalidated="stale"
    @close="closeHistory" @refresh="refresh" />
  <PersonDetailDrawer v-model="open.person" :user-id="ids.person" :from="route.fullPath" />
  <IssueOverviewDrawer v-model="open.ISSUE" :issue-id="ids.ISSUE" :from="route.fullPath" />
  <PresalesOverviewDrawer v-model="open.PRESALES_SUPPORT" :support-id="ids.PRESALES_SUPPORT" :from="route.fullPath" />
  <RdProjectDrawer v-model="open.RD_PROJECT" :project-id="ids.RD_PROJECT" :from="route.fullPath" readonly />
  <ModalPanel v-if="deleting" v-model="deleteOpen" title="删除绩效调整" :dismissible="!deletingBusy">
    <p>确认删除 {{ deleting.userName }} 的 {{ deleting.assessmentMonth }} 绩效调整（{{ formatAdjustmentScore(deleting.adjustmentScore) }} 分）？</p>
    <p v-if="deleteFailure" class="inline-error" role="alert">{{ deleteFailure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="deletingBusy" @click="deleteOpen = false">取消</button>
      <button class="button primary" type="button" :disabled="deletingBusy" @click="confirmDelete">确认删除</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.adjustment-table { min-width: 980px; }
.monthly-table { min-width: 1280px; }
.monthly-table .explanation { width: 165px; max-width: 185px; white-space: pre-wrap; overflow-wrap: anywhere; }
.monthly-table .changed-at { width: 118px; white-space: normal; }
.monthly-table small { display: block; color: var(--muted); font-size: 12px; overflow-wrap: anywhere; }
.monthly-table .actions { max-width: 140px; flex-wrap: wrap; }
.monthly-table .text-button { max-width: 100%; white-space: normal; overflow-wrap: anywhere; }
.person-name { width: 128px; max-width: 150px; }
.business-name { width: 240px; max-width: 280px; }
.score { text-align: right; white-space: nowrap; font-variant-numeric: tabular-nums; }
.row-actions { flex-wrap: nowrap; white-space: nowrap; }
</style>
