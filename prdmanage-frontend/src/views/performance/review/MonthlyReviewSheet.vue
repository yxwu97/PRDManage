<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import type { AdjustmentHistoryLocator, Indicator, ReviewRefreshStatus } from '../../../api/monthlyReview'
import ReviewAdjustmentHistory from '../../performanceAdjustment/ReviewAdjustmentHistory.vue'
import ReviewEvidenceDrawer from './ReviewEvidenceDrawer.vue'
import { type ReviewLine, monthlyReview, roleNames, isReviewConflict, type ReviewRow, type ReviewSheet, type ReviewList } from '../../../api/monthlyReview'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import ReviewFeedbackPanel from './ReviewFeedbackPanel.vue'
import { checkReviewDenial, publicationMessage, samePublication, type Publication } from './reviewRefresh'
import ModalPanel from '../../../components/common/ModalPanel.vue'
import { describeError } from '../../../composables/useFormFeedback'

const trigger = document.activeElement
let request: AbortController | undefined
onUnmounted(() => {
  request?.abort()
  if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
})
const props = defineProps<{ month: string; person: ReviewRow; period: ReviewList; refreshStatus?: ReviewRefreshStatus; observed?: Publication; initialIndicator?: Indicator; invalidated?: boolean }>()
const emit = defineEmits<{ publication: [Publication]; close: []; refresh: []; select: [Indicator | undefined]; editing: [boolean]; saved: [revision: string] }>()
const history = defineModel<{ indicator: Indicator; locator: AdjustmentHistoryLocator }>('history')
const sheet = ref<ReviewSheet>()
const statusText = computed(() => {
  const current = sheet.value
  const shown = current ? { ...props.period, revision: current.revision,
    periodVersion: current.periodVersion ?? props.period.periodVersion,
    serverMonth: current.serverMonth, live: current.live } : props.period
  const summary = publicationMessage(props.month, shown, props.refreshStatus, props.invalidated, props.observed)
  return summary || '截至 ' + props.period.cutoffDate
})
const busy = ref(false)
const selected = ref<ReviewLine>()
const historyTarget = computed(() => {
  if (!sheet.value?.revision || !history.value) return
  return { userId: sheet.value.userId, indicator: history.value.indicator, revision: sheet.value.revision }
})
function showHistory(changeId: string) {
  if (selected.value) history.value = { indicator: selected.value.indicator, locator: { changeId } }
}
const loading = ref(false)
const failure = ref('')
const conflict = ref(false)
const editingEvents = ref(false)
const editingFeedback = ref(false)
const canEditEvents = computed(() => !sheet.value?.roleRefreshPending && !sheet.value?.selfConfirmation && !sheet.value?.approval && props.period.periodState !== 'FROZEN'
  && Object.values(sheet.value?.adjustmentActions ?? {}).some(actions => actions?.some(action => ['ADD', 'EDIT', 'REMOVE'].includes(action))))
watch(selected, line => emit('select', line?.indicator))
watch(() => busy.value || editingEvents.value || editingFeedback.value, value => emit('editing', value), { flush: 'sync' })
async function load() {
  request?.abort()
  const { signal } = request = new AbortController()
  loading.value = true
  failure.value = ''
  try {
    const result = await monthlyReview.sheet(props.month, props.person.userId, props.period.revision, signal)
    if (signal.aborted) return
    if (result.revision !== props.period.revision || result.version !== props.person.version ||
        (result.revision && (!samePublication(result, props.period) || result.ruleVersion !== props.period.ruleVersion))) {
      conflict.value = true
      failure.value = '版本已变更，请刷新列表后重新打开。'
    } else {
      sheet.value = result
      emit('publication', result)
      if (props.initialIndicator) selected.value = result.lines.find(line => line.indicator === props.initialIndicator)
    }
  } catch (e) {
    if (signal.aborted) return
    checkReviewDenial(e)
    conflict.value = isReviewConflict(e)
    failure.value = describeError(e)
  } finally { if (!signal.aborted) loading.value = false }
}
onMounted(load)
</script>
<template>
  <ModalPanel drawer :dismissible="!busy" class="review-drawer" :model-value="true" :title="person.displayName + ' · ' + month" @update:model-value="emit('close')">
    <LoadFeedback :loading="loading" :failure="failure" @retry="conflict ? emit('refresh') : load()">
      <template v-if="sheet">
        <h2>{{ sheet.roleCode ? roleNames[sheet.roleCode] : '未分配绩效角色' }}</h2>
        <p v-if="sheet.revision" class="muted published-revision">月表版本 {{ sheet.revision }} · {{ statusText }}</p>
        <p v-else class="muted">{{ period.periodState === 'PREVIEW' ? '模板预览' : '当月尚未核算' }}</p>
        <p v-if="invalidated" role="alert">月表已更新，请放弃旧版输入并刷新核对。
          <button class="text-button" type="button" :disabled="busy" @click="emit('refresh')">刷新月表</button>
        </p>
        <p v-if="sheet.reason" class="muted">{{ sheet.reason }}</p>
        <p v-if="sheet.visibility === 'LIMITED'">部分依据受限，仅显示授权信息。</p>
        <template v-else-if="sheet.revision && sheet.ruleVersion === '3' && sheet.roleCode?.endsWith('_LEAD')">
          <p>两项任务按本人及同类组员的个人分分别取平均，舍去小数。其他指标按本人计算。</p>
          <p>参与平均 {{ sheet.memberCount ?? '—' }} 人 · 本人已完成 {{ sheet.completedCount ?? '—' }} · 本人未完成 {{ sheet.incompleteCount ?? '—' }}</p>
        </template>
        <p v-else-if="sheet.revision">有效人数 {{ sheet.memberCount ?? '—' }} · 已完成 {{ sheet.completedCount ?? '—' }} · 未完成 {{ sheet.incompleteCount ?? '—' }}</p>
        <p v-if="sheet.lines.find(line => line.indicator === 'SUPPORT' && line.score != null)?.reason" class="muted">
          {{ sheet.lines.find(line => line.indicator === 'SUPPORT')?.reason }}。按有效任务计算奖扣。
        </p>
        <p v-if="sheet.roleCode && sheet.revision && canEditEvents" class="muted">
          点击人工指标的分数，在「计分依据」中选择「编辑事件」调整。
        </p>
        <div v-if="sheet.roleCode" class="table-scroll" tabindex="0" aria-label="月表明细">
          <table class="list-table">
            <thead><tr><th v-for="label in ['类别','编号','指标','目标值','完成值','计算方式','权重分','考核办法','提供部门','分数','最终绩效评定']" :key="label">{{ label }}</th></tr></thead>
            <tbody>
              <tr v-for="(line,index) in sheet.lines" :key="line.indicator">
                <td>{{ line.category }}</td><td>{{ line.number }}</td><td>{{ line.name }}</td><td>{{ line.target }}</td>
                <td>{{ line.actual ?? line.reason ?? '—' }}</td><td>{{ line.formula }}</td><td>{{ line.weight ?? '—' }}</td>
                <td>{{ line.indicator === 'SUPPORT' && period.ruleVersion === '2'
                  ? line.method.replace('有单无逾期再加 5', '有有效单且每单实扣均为零时再加 5 分（含全部免扣），恢复正扣分后撤销该奖励')
                  : line.method }}</td><td>{{ line.provider }}</td><td>
                  <button v-if="sheet.revision" class="text-button" type="button" :disabled="busy" :aria-label="line.name+'计分依据'" @click="selected=line">
                    {{ line.score ?? (sheet.restrictedIndicators?.includes(line.indicator) ? '受限' : '待核') }}
                  </button><template v-else>—</template>
                </td>
                <td v-if="!index" :rowspan="sheet.lines.length">{{ sheet.rating }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="sheet.roleCode">合计　<strong>{{ sheet.total ?? '—' }}</strong></p>
        <ReviewFeedbackPanel v-if="sheet.revision" :invalidated="invalidated || sheet.roleRefreshPending" :sheet="sheet" :month="month" :period="period" :revision="sheet.revision"
          @refresh="emit('refresh')" @busy="busy=$event" @editing="editingFeedback=$event" />
        <ReviewEvidenceDrawer v-if="selected && sheet.revision" :key="selected.indicator" :month="month" :sheet="sheet" :revision="sheet.revision"
          :line="selected" :status-text="statusText" @publication="emit('publication', $event)" :editable="canEditEvents && !!sheet.adjustmentActions?.[selected.indicator]?.length"
          :invalidated="invalidated" @editing="editingEvents=$event" @history="showHistory" @saved="emit('saved', $event)"
          @close="selected=undefined; editingEvents=false" @refresh="emit('refresh')" />
        <ReviewAdjustmentHistory v-if="history && historyTarget" :month="month" :target="historyTarget"
          :display-name="sheet.displayName" :locator="history.locator" refresh-label="刷新月表"
          @close="history = undefined" @refresh="emit('refresh')" />
      </template>
    </LoadFeedback>
  </ModalPanel>
</template>
<style scoped>
.review-drawer { width: min(1460px, 96vw); }
.review-drawer :deep(.panel-heading h2) { min-width: 0; max-width: 90%; overflow-wrap: anywhere; white-space: normal; }
table { min-width: 1150px; }
th, td { max-width: 190px; white-space: normal; overflow-wrap: anywhere; }
td:nth-child(8) { width: 185px; }
</style>
