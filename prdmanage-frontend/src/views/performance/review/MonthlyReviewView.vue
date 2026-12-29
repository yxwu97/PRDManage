<script setup lang="ts">
import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { requestIdForPayload } from '../../collaboration/presentation'
import { useSessionStore } from '../../../stores/session'
import { useNotice } from '../../../composables/useNotice'
import ModalPanel from '../../../components/common/ModalPanel.vue'
import { isReviewConflict, indicators, monthlyReview, roleNames, type AdjustmentHistoryLocator,
  type ReviewList, type ReviewRow, type RoleCode, type Indicator } from '../../../api/monthlyReview'
import { onReviewChanged, notifyReviewChanged, publicationMessage, samePublication, useReviewRefresh } from './reviewRefresh'
import ListFilters from '../../../components/common/ListFilters.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import ListPager from '../../../components/common/ListPager.vue'
import { describeError } from '../../../composables/useFormFeedback'
import MonthlyReviewSheet from './MonthlyReviewSheet.vue'

const session = useSessionStore()
const currentMonth = ref('')
const month = ref('')
const role = ref<RoleCode | 'UNASSIGNED' | ''>('')
const query = ref('')
const keyword = ref('')
const page = ref(1)
const size = ref(20)
const list = ref<ReviewList>()
const visibleIndicators = computed(() => {
  const rows = list.value?.page.items
  if (list.value?.ruleVersion !== '3' || !rows?.length || rows.some(row => row.roleCode?.endsWith('_LEAD'))) return indicators
  const columns: Partial<typeof indicators> = { ...indicators }
  delete columns.MANAGEMENT
  return columns
})
const selected = ref<ReviewRow>()
const selectedIndicator = ref<Indicator>()
type ReviewHistory = { indicator: Indicator; locator: AdjustmentHistoryLocator }
type SheetLocation = { userId: string; indicator?: Indicator; history?: ReviewHistory }
const history = shallowRef<ReviewHistory>()
const editing = ref(false)
const invalidated = ref(false)
const loading = ref(false)
const failure = ref('')
const labels: Record<string,string> = { PREVIEW: '预览', READY: '已核算', FROZEN: '已冻结', PENDING: '待核' }
const confirm = ref(false)
const freezing = ref(false)
const saving = ref(false)
const writeError = ref('')
const stale = ref(false)
const { notify } = useNotice()
const nextId = requestIdForPayload()
function ask(freeze: boolean) {
  stale.value = false
  writeError.value = ''
  freezing.value = freeze
  confirm.value = true
}
async function apply() {
  if (!list.value || saving.value || invalidated.value) return
  if (stale.value) {
    confirm.value = false
    return load()
  }
  const { revision, periodVersion } = list.value
  const check = sequence
  const requestId = nextId({ month: month.value, revision, periodVersion, freeze: freezing.value })
  saving.value = true
  writeError.value = ''
  try {
    if (freezing.value && revision && periodVersion) {
      await monthlyReview.freeze(month.value, { requestId, revision, version: periodVersion })
      if (check !== sequence) return
      notify('月度成绩已冻结')
    } else if (!freezing.value) {
      const result = await monthlyReview.calculate(month.value, { requestId, revision })
      if (check !== sequence) return
      notify('已核算，待核 ' + result.pendingCount + ' 人')
    }
    confirm.value = false
    notifyReviewChanged(month.value)
    await load()
  } catch (e) {
    if (check !== sequence) return
    stale.value = isReviewConflict(e)
    writeError.value = describeError(e)
  } finally { saving.value = false }
}
let sequence = 0
let request: AbortController | undefined
onScopeDispose(() => { sequence++; request?.abort() })
let pendingSheet: SheetLocation | undefined
function invalidate() {
  if (editing.value || confirm.value) invalidated.value = true
  else void refreshSheet()
}
const { status, observed, verify, trackPublication, observePublication, failure: accessFailure } = useReviewRefresh(() => month.value, {
  changed(next) {
    currentMonth.value = next.serverMonth
    if (!list.value || !samePublication(list.value, next)) invalidate()
  },
  clear() {
    sequence++
    request?.abort()
    list.value = selected.value = selectedIndicator.value = pendingSheet = history.value = undefined
    query.value = keyword.value = failure.value = writeError.value = ''
    confirm.value = editing.value = invalidated.value = loading.value = false
  },
  async reauthorize() {
    const check = sequence
    await session.verify(true, true)
    if (check === sequence && session.user?.monthlyReviewEnabled && session.can('PERFORMANCE', 'VIEW')) await load()
  },
})
const liveText = computed(() => publicationMessage(month.value, list.value, status.value, false, observed.value))
async function load(location?: SheetLocation) {
  const check = ++sequence
  request?.abort()
  const { signal } = request = new AbortController()
  pendingSheet = location
  history.value = undefined
  selected.value = undefined
  selectedIndicator.value = undefined
  editing.value = invalidated.value = false
  failure.value = ''
  list.value = undefined
  loading.value = false
  if (!month.value && currentMonth.value) return
  loading.value = true
  try {
    if (!month.value) {
      // Resolve the business month only on entry or reset. The month watcher then
      // loads the list with the same authorized snapshot, even on a skewed client.
      const initial = await monthlyReview.status('current', signal)
      if (check !== sequence || month.value) return
      currentMonth.value = month.value = initial.serverMonth
      if (initial.month === month.value) status.value = initial
      return
    }
    if (!status.value && !await verify()) return
    if (check !== sequence || !status.value) return
    currentMonth.value = status.value.serverMonth
    if (month.value > currentMonth.value) return
    const result = await monthlyReview.list({ month: month.value, roleCode: role.value || undefined,
      q: keyword.value || undefined, pageNum: page.value, pageSize: size.value }, signal)
    if (check !== sequence) return
    if (!trackPublication(result)) return
    currentMonth.value = result.serverMonth
    list.value = result
    pendingSheet = undefined
    if (!location) return
    selected.value = result.page.items.find(row => row.userId === location.userId)
    if (!selected.value) {
      if (location.history) notify('当前列表中找不到该员工，请刷新并核对查看权限。')
      return
    }
    selectedIndicator.value = location.indicator
    history.value = location.history
  } catch (e) { if (check === sequence) failure.value = describeError(e) }
  finally { if (check === sequence) loading.value = false }
}
watch([month, role, keyword, page, size], () => load(), { immediate: true })
function refreshSheet(batchRevision?: string) {
  // A retry or a second notification during reload must keep the original receipt locator.
  if (!selected.value) return load(pendingSheet)
  const userId = selected.value.userId
  const indicator = selectedIndicator.value
  if (batchRevision && indicator) {
    return load({ userId, history: { indicator, locator: { batchRevision } } })
  }
  return load({ userId, indicator, history: history.value })
}
onReviewChanged(changedMonth => {
  if (month.value !== changedMonth) return
  invalidate()
})
function search() {
  if (keyword.value === query.value.trim() && page.value === 1) void load()
  keyword.value = query.value.trim()
  page.value = 1
}
function reset() {
  currentMonth.value = ''
  if (month.value) month.value = ''
  else void load()
  role.value = ''
  query.value = ''
  keyword.value = ''
  page.value = 1
}
function closeSheet() {
  if (invalidated.value) return load()
  history.value = undefined
  selected.value = undefined
  selectedIndicator.value = undefined
  editing.value = false
}
</script>
<template>
  <ListFilters @query="search" @reset="reset">
    <label class="filter-field">考核月份<input v-model="month" type="month" min="1000-01" max="9999-12" required @change="page=1" /></label>
    <label class="filter-field">绩效角色
      <select v-model="role" @change="page=1">
        <option value="">全部角色</option>
        <option v-for="(name, code) in roleNames" :key="code" :value="code">{{ name }}</option>
        <option value="UNASSIGNED">未分配</option>
      </select>
    </label>
    <label class="filter-field">姓名或编号<input v-model="query" type="search" maxlength="120" placeholder="输入姓名或编号" /></label>
  </ListFilters>
  <section class="surface table-surface">
    <header class="table-heading">
      <h2>{{ month }} 月度考核</h2>
      <span v-if="list?.periodState === 'PREVIEW'" class="muted">模板预览，尚未生成当月成绩</span>
      <span v-else-if="list?.revision" class="published-revision">截至 {{ list.cutoffDate }} · {{ labels[list.periodState] ?? list.periodState }} · 月表版本 {{ list.revision }}</span>
      <span v-else-if="list && !list.live" class="muted">当月尚未核算</span>
      <div v-if="list && list.periodState !== 'FROZEN'" class="actions">
        <button v-if="list.permissions.includes('CALCULATE')" type="button" class="button primary" @click="ask(false)">按月核算</button>
        <button v-if="!list.roleRefreshPending && list.permissions.includes('FREEZE') && list.revision && month < currentMonth && list.periodState === 'READY'"
          type="button" class="button" @click="ask(true)">冻结成绩</button>
      </div>
    </header>
    <p v-if="liveText" role="status" :class="/更新失败|受保护|保留原版/.test(liveText) ? 'inline-error' : 'muted'">
      {{ liveText }}
    </p>
    <div v-if="(list?.ruleVersion === '2' || list?.ruleVersion === '2E' || list?.ruleVersion === '3') && (list.coverageReason || list.oaWarnings?.length)" class="source-notice" role="status">
      <strong>技术支持按有效任务计算奖扣</strong>
      <span v-if="list.coverageReason">{{ list.coverageReason }}</span>
      <span v-if="list.oaWarnings?.length">本月异常单据 {{ list.oaWarnings.join('，') }}</span>
      <span>以上情况不影响签字、批准和冻结。可点击姓名，再点击技术支持分数查看依据。</span>
    </div>
    <p v-else-if="list?.coverageReason" class="muted">{{ list.coverageReason }}。请核对已办及在途单后重新核算。</p>
    <LoadFeedback :loading="loading" :failure="accessFailure || failure" :empty="!list?.page.total"
      :empty-text="!month ? '请选择考核月份' : month > currentMonth ? '该月份尚未开始' : list?.emptyRoster ? '本月无应考人员' : (list?.live || list?.roleRefreshPending) && !list.revision ? '等待首版成绩' : '暂无匹配人员'" @retry="refreshSheet()">
      <div v-if="list" class="table-scroll">
        <table class="list-table">
          <thead><tr><th class="table-name">人员</th><th>绩效角色</th><th>统计范围</th><th>状态</th>
            <th v-for="(name, code) in visibleIndicators" :key="code">{{ name }}</th><th>合计</th></tr></thead>
          <tbody>
            <tr v-for="row in list.page.items" :key="row.userId">
              <td class="table-name"><button type="button" class="text-button" @click="selected=row">{{ row.displayName }}</button></td>
              <td>{{ row.roleCode ? roleNames[row.roleCode] : '未分配' }}</td>
              <td>{{ !row.roleCode ? '—' : row.roleCode.endsWith('_LEAD') ? (list.ruleVersion === '3' ? '任务取组员及本人均分' : '组员及本人') : '本人' }}</td>
              <td class="review-state">
                <span>{{ row.visibility === 'LIMITED' ? '受限' : labels[row.state] ?? row.state }}</span>
                <small v-if="row.visibility !== 'LIMITED' && row.state === 'PENDING' && row.reason">{{ row.reason }}</small>
              </td>
              <td v-for="(_, code) in visibleIndicators" :key="code">{{ row.scores[code] ?? (row.restrictedIndicators?.includes(code) ? '受限' : !list.revision || !row.roleCode || (code === 'MANAGEMENT' && !row.roleCode.endsWith('_LEAD')) ? '—' : '待核') }}</td>
              <td>{{ row.total ?? (row.visibility === 'LIMITED' ? '受限' : list.revision ? '待核' : '—') }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </LoadFeedback>
    <ListPager v-if="list" :total="list.page.total" :page-num="page" :page-size="size" @page="page=$event" @size="size=$event; page=1" />
  </section>
  <ModalPanel v-model="confirm" :title="freezing ? '冻结月度成绩' : '按月核算'" :dismissible="!saving">
    <p>{{ month }} · 此操作针对完整核算范围，不受列表筛选影响。</p>
    <p v-if="freezing">冻结后将不再允许重算、修改事件或反馈。冻结不代表批准。</p>
    <p v-if="writeError" class="inline-error" role="alert">{{ writeError }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="saving" @click="confirm=false">取消</button>
      <button class="button primary" type="button" :disabled="saving || invalidated" @click="apply">{{ stale ? '刷新列表' : freezing ? '确认冻结' : '确认核算' }}</button>
    </template>
  </ModalPanel>
  <p v-if="invalidated && !selected" role="status">月表已更新，请重新查询。<button class="text-button" @click="confirm=false; load()">刷新</button></p>
  <MonthlyReviewSheet v-if="selected && list" :key="selected.userId" v-model:history="history" :month="month" :person="selected" :period="list" :refresh-status="status" :observed="observed" @publication="observePublication"
    :initial-indicator="selectedIndicator" :invalidated="invalidated" @select="selectedIndicator = $event"
    @editing="editing = $event" @close="closeSheet"
    @saved="refreshSheet" @refresh="history ? refreshSheet() : load()" />
</template>
<style scoped>
table { min-width: 1060px; }
.review-state small { display: block; max-width: 150px; color: var(--muted); white-space: normal; overflow-wrap: anywhere; }
.source-notice { display: grid; gap: 4px; padding: 10px 14px; background: #fff8e6; color: #714a0b; border-left: 3px solid #c88719; line-height: 1.5; overflow-wrap: anywhere; }
.table-name, .table-name button { width: 130px; max-width: 130px; white-space: normal; overflow-wrap: anywhere; text-align: left; }
</style>
