<script setup lang="ts">
import { computed, onScopeDispose, onUnmounted, ref, shallowRef, watch } from 'vue'
import { monthlyReview, isReviewConflict, roleNames, type AdjustmentHistoryEntry, type AdjustmentHistoryLocator,
  type AdjustmentTarget, type AdjustmentValue, type Indicator } from '../../api/monthlyReview'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError } from '../../composables/useFormFeedback'
import { formatTime } from '../../utils/format'
import { ApiError } from '../../utils/http'
import { eventKinds } from '../performance/review/reviewEvents'
import { checkReviewDenial } from '../performance/review/reviewRefresh'
import { adjustmentTypes, deduction } from './adjustments'
import ReviewAdjustmentImpact from './ReviewAdjustmentImpact.vue'

const props = defineProps<{
  month: string; target: AdjustmentTarget; locator?: AdjustmentHistoryLocator; displayName?: string; focusChange?: string
  refreshLabel?: string; invalidated?: boolean
}>()
const emit = defineEmits<{ close: []; refresh: [] }>()
const trigger = document.activeElement
const batch = computed(() => props.locator && 'batchRevision' in props.locator ? props.locator.batchRevision : undefined)
const operationNames = {
  SET: '核定扣分', RESTORE: '恢复规则值', ADD: '新增事项', EDIT: '编辑事项', REMOVE: '删除事项',
  ZERO: '核实零次', CLEAR_ZERO: '撤销核实零次',
}
const rows = shallowRef<AdjustmentHistoryEntry[]>([])
const employee = computed(() => {
  const person = rows.value[0]
  if (person?.userId === props.target.userId) return person.displayName + ' · ' + person.userNo
  return !props.focusChange && !failure.value && !loading.value ? props.displayName : undefined
})
const page = ref(1)
const size = ref(10)
const total = ref(0)
const loading = ref(false)
const failure = ref('')
const stale = ref(false)
let pending: AbortController | undefined

function evidence(key: Indicator, value: AdjustmentValue | null) {
  if (!value?.present) return '—'
  if (value.kind === 'ZERO') return '已核实零次'
  const fields = value.kind
    ? [eventKinds[key]?.[value.kind] || value.kind, value.quantity + ' 次', value.provider, value.evidenceRef]
    : [value.overdueDays == null ? null : value.overdueDays + ' 天', '原' + deduction(value.originalDeduction),
      value.fixedDeduction == null ? '按规则' : '核定' + deduction(value.fixedDeduction)]
  return [...fields, value.description].filter(Boolean).join(' · ')
}

async function load(focus = false) {
  pending?.abort()
  const { signal } = pending = new AbortController()
  loading.value = true
  failure.value = ''
  stale.value = false
  rows.value = []
  try {
    const data = await monthlyReview.adjustmentHistory(props.month, {
      ...props.target, ...props.locator, pageNum: page.value, pageSize: size.value,
      ...(focus && props.focusChange ? { focus: true } : {}),
    }, signal)
    if (signal.aborted) return
    page.value = data.pageNum
    rows.value = data.items
    total.value = data.total
  } catch (e) {
    if (signal.aborted) return
    checkReviewDenial(e)
    total.value = 0
    stale.value = isReviewConflict(e)
    failure.value = e instanceof ApiError && e.status === 404 ? '记录不存在或不可查看。' : describeError(e)
  } finally { if (!signal.aborted) loading.value = false }
}
function turn(next: number, pageSize = size.value) {
  page.value = next
  size.value = pageSize
  void load()
}
watch([() => props.month, () => props.target, () => props.locator, () => props.focusChange, () => props.invalidated], () => {
  if (props.invalidated) {
    pending?.abort()
    rows.value = []
    total.value = 0
    loading.value = false
    return
  }
  page.value = 1
  void load(true)
}, { immediate: true })
onScopeDispose(() => pending?.abort())
onUnmounted(() => {
  if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
})
</script>

<template>
  <ModalPanel class="adjustment-history" drawer :model-value="true" :title="month + ' · ' + adjustmentTypes[target.indicator] + '调整历史'"
    @update:model-value="emit('close')">
    <h3 v-if="!invalidated && employee">{{ employee }}<template v-if="focusChange"> · 保存回执 · 变更号 {{ focusChange }}</template></h3>
    <p class="muted">
      <template v-if="batch">本次保存 · 月表版本 {{ batch }}</template>
      <template v-else>{{ locator ? '仅显示本条记录的历史' : '包含已删除或不再计分的事项' }}</template>
      · 截至月表版本 {{ target.revision }}
    </p>
    <p v-if="invalidated" role="alert">月表已更新，请刷新后核对本条调整历史。</p>
    <LoadFeedback v-else :loading="loading" :failure="failure" :empty="!rows.length" empty-text="暂无可查看的调整历史" @retry="stale ? emit('refresh') : load(true)">
      <ol>
        <li v-for="row in rows" :key="row.changeId">
          <div>
            <strong>{{ operationNames[row.operation] || row.operation }}</strong>
            <span v-if="row.roleCode"> · 当时角色 {{ roleNames[row.roleCode] }}</span>
            <span v-if="focusChange === row.changeId"> · 本次保存</span>
            · {{ row.origin === 'SHEET' ? '月表整组' : '绩效调整清单' }}
            · {{ row.changedByName || '操作人未记录' }} · {{ formatTime(row.changedAt) }}
          </div>
          <p>{{ row.description || '历史未提供说明' }}</p>
          <template v-if="row.sourceType">
            <p>{{ row.sourceType }} · 业务编号 {{ row.businessNo || '—' }}
              <span v-if="row.sourceKey && row.sourceKey !== row.businessNo"> · 来源标识 {{ row.sourceKey }}</span>
            </p>
            <p>计划日 {{ row.plannedOn || '—' }} · 完成日 {{ row.completedOn || '—' }}
              <span v-if="!row.completedOn"> · 截止日 {{ row.cutoffDate || '—' }}</span>
            </p>
            <p>逾期区间 {{ row.overdueStart && row.overdueEnd ? row.overdueStart + ' 至 ' + row.overdueEnd : '—' }}
              · {{ row.overdueDays == null ? '天数未记录' : row.overdueDays + ' 天' }}
            </p>
          </template>
          <p v-else>事项键 {{ row.eventKey }}</p>
          <p>原依据　{{ evidence(row.indicator, row.beforeValue) }}</p>
          <p>新依据　{{ evidence(row.indicator, row.afterValue) }}</p>
          <ReviewAdjustmentImpact :scoring-mode="row.scoringMode" :score-delta="row.scoreDelta" :total-delta="row.totalDelta"
            :before="row.beforeValue" :after="row.afterValue" />
          <small>月表版本 {{ row.fromRevision }} → {{ row.toRevision }} · 截至 {{ row.cutoffDate }} · 规则 {{ row.ruleVersion }}</small>
          <small>变更号 {{ row.changeId }} · 请求号 {{ row.requestId }}</small>
        </li>
      </ol>
    </LoadFeedback>
    <template #footer>
      <button v-if="invalidated" class="button" type="button" @click="emit('refresh')">刷新并核对</button>
      <button v-else-if="stale" class="button" type="button" @click="emit('refresh')">{{ refreshLabel || '刷新清单' }}</button>
      <ListPager v-else :total="total" :page-num="page" :page-size="size" :disabled="loading"
        @page="turn($event)" @size="turn(1, $event)" />
    </template>
  </ModalPanel>
</template>
<style scoped>
.adjustment-history { width: min(680px, 95vw); }
.adjustment-history :deep(.panel-heading h2) { min-width: 0; max-width: 90%; white-space: normal; overflow-wrap: anywhere; }
ol { list-style: none; padding: 0; }
li { display: grid; grid-template-columns: minmax(0, 1fr); gap: 8px; border-top: 1px solid var(--border); padding: 16px 0; }
li, h3 { white-space: pre-wrap; overflow-wrap: anywhere; }
li p { margin: 0; }
small { color: var(--muted); }
</style>
