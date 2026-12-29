<script setup lang="ts">
import { computed, onScopeDispose, onUnmounted, ref, shallowRef, watch } from 'vue'
import { monthlyReview, isReviewConflict, roleNames, type AdjustmentLocator, type AdjustmentTarget, type AdjustmentReceipt,
  type ReviewAdjustmentDetail } from '../../api/monthlyReview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError } from '../../composables/useFormFeedback'
import { formatTime } from '../../utils/format'
import { adjustmentStates, adjustmentTypes, deduction, isDeduction, points } from './adjustments'
import ReviewAdjustmentImpact from './ReviewAdjustmentImpact.vue'
import ReviewDeductionForm from './ReviewDeductionForm.vue'
import ReviewManualForm from './ReviewManualForm.vue'
import { eventKinds } from '../performance/review/reviewEvents'
import { checkReviewDenial } from '../performance/review/reviewRefresh'
import type { AdjustmentOperation } from '../../api/monthlyReview'

const props = defineProps<{
  month: string; target: AdjustmentTarget & AdjustmentLocator; periodVersion?: string | null; ruleVersion?: string | null
  initialAction?: Exclude<AdjustmentOperation, 'ADD'>; receipt?: AdjustmentReceipt; stale?: boolean
}>()
const emit = defineEmits<{ close: []; refresh: []; saved: [AdjustmentReceipt]; history: [ReviewAdjustmentDetail] }>()
const editing = ref<Exclude<AdjustmentOperation, 'ADD'>>()
const busy = ref(false)
const trigger = document.activeElement
const originalKey = trigger?.closest('tr')?.dataset.adjustmentRow
const detail = shallowRef<ReviewAdjustmentDetail>()
const item = computed(() => detail.value?.deleted ? detail.value.beforeValue : detail.value)
const loading = ref(false)
const error = ref('')
const conflict = ref(false)
let pending: AbortController | undefined
const sources: Record<string, string> = {
  COM04: '工作任务', SER01: '售前支持', BSAL05: '施工申请', BSCM04: '运维支持', SER02: '售后支持', RD_TASK: '研发任务',
}

async function load() {
  pending?.abort()
  const { signal } = pending = new AbortController()
  loading.value = true
  editing.value = undefined
  detail.value = undefined
  error.value = ''
  conflict.value = false
  try {
    const result = await monthlyReview.adjustmentDetail(props.month, props.target, signal)
    if (signal.aborted) return
    detail.value = result
    if (!props.stale && props.initialAction && result.actions?.includes(props.initialAction)) editing.value = props.initialAction
  } catch (e) {
    if (signal.aborted) return
    checkReviewDenial(e)
    conflict.value = isReviewConflict(e)
    error.value = describeError(e) + (conflict.value ? '，请刷新清单后重新核对。' : '')
  } finally { if (!signal.aborted) loading.value = false }
}
watch(() => props.target, load, { immediate: true })
onScopeDispose(() => pending?.abort())
onUnmounted(() => {
  if (trigger instanceof HTMLElement && trigger !== document.body && trigger.isConnected) {
    trigger.focus({ preventScroll: true })
    return
  }
  // Saving replaces the DOM and inputId. Never focus an unrelated row at the same position.
  const rows = document.querySelectorAll<HTMLTableRowElement>('tr[data-adjustment-row]')
  const sameRow = Array.from(rows).find(row => row.dataset.adjustmentRow === originalKey)
  const fallback = sameRow?.querySelector('button') ?? document.getElementById('adjustment-results')
  fallback?.focus({ preventScroll: true })
})
</script>

<template>
  <ModalPanel drawer :model-value="true" :dismissible="!busy" :title="month + ' · ' + adjustmentTypes[target.indicator] + '详情'"
    @update:model-value="emit('close')">
    <p v-if="receipt" role="status">已保存到月表版本 {{ receipt.revision }}，变更号 {{ receipt.changeId }}</p>
    <p v-if="stale" role="alert">月表已更新。
      <button v-if="receipt && !editing" type="button" class="text-button" @click="emit('refresh')">刷新并定位本次保存</button>
      <template v-else>请关闭后重新核对。</template>
    </p>
    <LoadFeedback :loading="loading" :failure="error" @retry="conflict ? emit('refresh') : load()">
      <template v-if="detail">
        <h3>{{ detail.displayName }} · {{ detail.userNo }}</h3>
        <p class="muted">{{ detail.roleCode ? roleNames[detail.roleCode] : '未分配角色' }} · 月表版本 {{ target.revision }}</p>
        <ReviewDeductionForm v-if="(editing === 'SET' || editing === 'RESTORE') && periodVersion && detail.actions?.includes(editing)"
          :stale="stale" :row="detail" :operation="editing" :revision="target.revision" :period-version="periodVersion"
          @saved="emit('saved', $event)" @busy="busy = $event" @cancel="editing = undefined" @refresh="emit('refresh')" />
        <ReviewManualForm v-if="(editing === 'EDIT' || editing === 'REMOVE') && periodVersion && detail.actions?.includes(editing)"
          :stale="stale" :row="detail" :rule-version="ruleVersion" :month="month" :operation="editing" :revision="target.revision" :period-version="periodVersion"
          @saved="emit('saved', $event)" @busy="busy = $event" @cancel="editing = undefined" @refresh="emit('refresh')" />
        <dl>
          <dt>名称</dt><dd>{{ eventKinds[target.indicator]?.[item?.kind ?? ''] || detail.title || '—' }}</dd>
          <template v-if="isDeduction(target.indicator)">
            <dt>业务编号</dt><dd>{{ detail.businessNo || '—' }}</dd>
            <dt>来源流程</dt><dd>{{ sources[detail.sourceType ?? ''] }} {{ detail.sourceType }}</dd>
            <template v-if="detail.nodeName"><dt>当前节点</dt><dd>{{ detail.nodeName }}</dd></template>
            <dt>计划完成日</dt><dd>{{ detail.plannedOn || '—' }}</dd>
            <dt>实际完成日</dt><dd>{{ detail.completedOn || '未完成' }}</dd>
            <template v-if="detail.completionField"><dt>完成时间依据</dt><dd>{{ detail.completionField }}</dd></template>
            <dt>核算截止日</dt><dd>{{ detail.cutoffDate }}</dd>
            <dt>逾期区间</dt><dd>{{ detail.overdueStart }} 至 {{ detail.overdueEnd }}</dd>
            <dt>逾期天数</dt><dd>{{ detail.overdueDays }} 天</dd>
            <dt>规则原扣</dt><dd>{{ deduction(detail.originalDeduction) }}</dd>
            <dt>人工核定</dt><dd>{{ deduction(detail.fixedDeduction) }}</dd>
            <dt>实际扣分</dt><dd>{{ deduction(detail.effectiveDeduction) }}</dd>
            <template v-if="detail.limitReason"><dt>限制原因</dt><dd>{{ detail.limitReason }}</dd></template>
          </template>
          <template v-else>
            <dt>事项次数</dt><dd>{{ item?.quantity ?? '—' }}</dd>
            <template v-if="item?.recognizedPoints != null"><dt>认定分值</dt><dd>{{ item.recognizedPoints }}</dd></template>
            <dt>提供部门</dt><dd>{{ item?.provider || '—' }}</dd>
            <dt>依据编号</dt><dd>{{ item?.evidenceRef || '—' }}</dd>
            <dt>{{ detail.deleted ? '删除前计分' : '计分' }}</dt><dd>{{ detail.scoringMode === 'RECORD_ONLY' ? '仅登记，不计分' : points(item?.signedPoints) }}</dd>
            <template v-if="detail.deleted"><dt>原说明</dt><dd>{{ item?.description || '—' }}</dd></template>
          </template>
          <dt>状态</dt><dd>{{ detail.deleted ? '已删除' : adjustmentStates[detail.status] }}</dd>
          <template v-if="detail.retainedDescription">
            <dt>原事项说明</dt><dd>{{ detail.retainedDescription }}</dd>
          </template>
          <dt>{{ detail.deleted ? '删除原因' : detail.retainedDescription ? '本次说明' : '说明' }}</dt><dd>{{ detail.description || '—' }}</dd>
          <dt>操作人</dt><dd>{{ detail.changedByName || (detail.status === 'MANUAL' ? '无历史记录' : '—') }}</dd>
          <dt>操作时间</dt><dd>{{ formatTime(detail.changedAt) }}</dd>
          <template v-if="ruleVersion === '3' && detail.indicator === 'PROPOSAL'">
            <dt>提案计分</dt><dd>各笔按原分保留，当月合计最高计 5 分。</dd>
          </template>
          <template v-if="ruleVersion === '3' && detail.roleCode?.endsWith('_LEAD') && isDeduction(detail.indicator)">
            <dt>组长计分</dt><dd>本条核定影响个人分，单项得分为本人和同类组员个人分的平均值，向下取整。</dd>
          </template>
          <template v-if="detail.score != null"><dt>单项得分</dt><dd>{{ detail.score }}</dd></template>
          <template v-if="detail.total != null"><dt>月度总分</dt><dd>{{ detail.total }}</dd></template>
        </dl>
        <ReviewAdjustmentImpact :scoring-mode="detail.scoringMode" :score-delta="detail.scoreDelta" :total-delta="detail.totalDelta"
          :before="detail.beforeValue" :after="detail.afterValue"
          :from-revision="detail.fromRevision" :to-revision="detail.toRevision" :origin="detail.origin" />
        <p v-if="detail.disabledReason" class="muted">{{ detail.disabledReason }}</p>
      </template>
    </LoadFeedback>
    <template v-if="detail && !editing" #footer>
      <button type="button" class="button" @click="emit('history', detail)">调整历史</button>
      <template v-if="periodVersion && !detail.deleted && !stale">
        <button v-if="detail.actions?.includes('RESTORE')" class="button" type="button" @click="editing = 'RESTORE'">恢复规则值</button>
        <button v-if="detail.actions?.includes('SET')" class="button primary" type="button" @click="editing = 'SET'">修改最终扣分</button>
        <button v-if="detail.actions?.includes('REMOVE')" class="button danger-button" type="button" @click="editing = 'REMOVE'">删除</button>
        <button v-if="detail.actions?.includes('EDIT')" class="button primary" type="button" @click="editing = 'EDIT'">编辑</button>
      </template>
    </template>
  </ModalPanel>
</template>
<style scoped>
dl { display: grid; grid-template-columns: 6.5em minmax(0, 1fr); gap: 10px 14px; }
dt { color: var(--muted); }
dd, h3 { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
