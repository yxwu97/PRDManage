<script setup lang="ts">
import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { monthlyReview, isReviewConflict, type AdjustmentChoice, type AdjustmentReceipt, type Indicator, type ManualIndicator,
  type ReviewEvent, type ReviewAdjustmentDetail } from '../../api/monthlyReview'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import ReviewEventFields from '../performance/review/ReviewEventFields.vue'
import { blankEvent, eventContent, eventHint, eventIssue, eventKinds } from '../performance/review/reviewEvents'
import { adjustmentTypes, points } from './adjustments'
import AdjustmentPersonSelect from './AdjustmentPersonSelect.vue'
import { useAdjustmentChange } from './useAdjustmentChange'
import { checkReviewDenial } from '../performance/review/reviewRefresh'

const props = defineProps<{
  month: string; revision: string; periodVersion: string; operation: 'ADD' | 'EDIT' | 'REMOVE'
  ruleVersion?: string | null; stale?: boolean; choices?: ManualIndicator[]; indicator?: Indicator; selectedPerson?: AdjustmentChoice; row?: ReviewAdjustmentDetail
}>()
const emit = defineEmits<{ saved: [AdjustmentReceipt]; cancel: []; refresh: []; busy: [boolean] }>()
const indicator = ref<Indicator | ''>(props.row?.indicator ?? props.indicator ?? '')
const person = shallowRef(props.selectedPerson)
const available = computed(() => props.choices?.filter(key =>
  key !== 'MANAGEMENT' || props.ruleVersion !== '3' || !person.value?.roleCode?.endsWith('_MEMBER')))
const userId = computed(() => props.row?.userId ?? person.value?.userId)
const version = ref('')
const original = shallowRef<ReviewEvent>()
const event = ref<ReviewEvent>()
const status = ref('')
const reason = ref('')
const recordOnly = ref(false)
const zero = ref(false)
let read: AbortController | undefined
const replaceZero = ref(false)
const loading = ref(false)
const readError = ref('')
const { pending, conflict, failure, save } = useAdjustmentChange(props.month,
  receipt => emit('saved', receipt), busy => emit('busy', busy))
let sequence = 0

async function prepare() {
  const current = ++sequence
  read?.abort()
  recordOnly.value = false
  event.value = original.value = undefined
  version.value = status.value = readError.value = failure.value = ''
  loading.value = conflict.value = replaceZero.value = zero.value = false
  const id = userId.value
  const key = indicator.value
  if (!id || !key) return
  if (props.operation === 'ADD' && !available.value?.some(code => code === key)) {
    indicator.value = ''
    return
  }
  loading.value = true
  try {
    read = new AbortController()
    const group = await monthlyReview.editorContext(props.month, {
      userId: id, indicator: key, revision: props.revision,
    }, read.signal)
    if (current !== sequence) return
    if (group.revision !== props.revision || group.periodVersion !== props.periodVersion ||
        (props.row && group.version !== props.row.version)) {
      conflict.value = true
      throw new Error('个人月表版本已变化，请刷新清单后核对。')
    }
    if (!group.actions.includes(props.operation)) throw new Error(group.disabledReason || '当前员工或指标不允许此操作。')
    const count = group.eventCount
    recordOnly.value = group.scoringMode === 'RECORD_ONLY'
    zero.value = group.confirmedZero
    version.value = group.version
    status.value = count ? '已登记 ' + count + ' 笔真实事项' : (zero.value ? '已核实为零次' : '未登记事项')
    if (props.operation === 'ADD') {
      if (key === 'PROPOSAL' && props.ruleVersion !== '3' && count) throw new Error('该员工本月已登记提案，请在清单中编辑原记录。')
      if (count >= 500) throw new Error('该指标已登记 500 条，无法继续新增。')
      event.value = blankEvent(key, group.provider ?? '')
    } else {
      const item = props.row
      if (!item?.eventKey || !item.kind || !item.quantity || !item.provider || !item.evidenceRef) {
        conflict.value = true
        throw new Error('事项资料不完整，请刷新清单后核对。')
      }
      const { eventKey, kind, quantity, provider, evidenceRef, recognizedPoints, description } = item
      original.value = { eventKey, kind, quantity, provider, evidenceRef, recognizedPoints: recognizedPoints ?? null, description }
      event.value = { ...original.value }
    }
  } catch (e) {
    if (current === sequence) {
      checkReviewDenial(e)
      conflict.value ||= isReviewConflict(e)
      readError.value = describeError(e)
    }
  } finally { if (current === sequence) loading.value = false }
}

function submit() {
  if (props.stale || !userId.value || !indicator.value || !event.value || !version.value || loading.value || pending.value || conflict.value) return
  const { operation, revision, periodVersion } = props
  const command = { userId: userId.value, indicator: indicator.value, revision, periodVersion, version: version.value,
    description: (operation === 'REMOVE' ? reason.value : event.value.description ?? '').trim() }
  if (!command.description) {
    failure.value = operation === 'REMOVE' ? '请填写删除原因' : '请填写事项说明'
    return
  }
  if (operation === 'REMOVE') return save({ ...command, operation, eventKey: event.value.eventKey })
  const issue = eventIssue(event.value, original.value)
  if (issue) {
    failure.value = issue
    return
  }
  const content = eventContent(event.value)
  if (operation === 'EDIT') return save({ ...command, operation, event: content, eventKey: event.value.eventKey })
  if (zero.value && !replaceZero.value) {
    failure.value = '请确认替换已核实零次'
    return
  }
  return save({ ...command, operation, event: content, confirmReplaceZero: zero.value ? true : undefined })
}
watch([indicator, userId], prepare, { immediate: true })
onScopeDispose(() => { sequence++; read?.abort() })
</script>

<template>
  <form @submit.prevent="submit">
    <fieldset :disabled="pending || conflict || stale">
      <legend>{{ operation === 'REMOVE' ? '确认删除事项' : operation === 'EDIT' ? '编辑人工事项' : '新增人工事项' }}</legend>
      <template v-if="operation === 'ADD'">
        <label class="form-field">类型
          <select v-model="indicator" required>
            <option value="" disabled>选择人工事项类型</option>
            <option v-for="key in available" :key="key" :value="key">{{ adjustmentTypes[key] }}</option>
          </select>
        </label>
        <label v-if="indicator" class="form-field" for="manual-adjustment-person">员工
          <AdjustmentPersonSelect id="manual-adjustment-person" v-model="person" creating :month="month" :indicator="indicator" />
        </label>
      </template>
      <p v-else-if="row">{{ row.displayName }} · {{ row.userNo }} · {{ adjustmentTypes[row.indicator] }}</p>
      <LoadFeedback :loading="loading" :failure="readError" @retry="conflict ? emit('refresh') : prepare()">
        <template v-if="event && indicator">
          <p class="muted">{{ status }}。{{ recordOnly ? '组员人员管理仅登记，不计分。' : eventHint(indicator, ruleVersion) }}</p>
          <template v-if="operation === 'REMOVE'">
            <p>将删除 {{ eventKinds[indicator]?.[event.kind] }}（{{ recordOnly ? '仅登记，不计分' : points(row?.signedPoints) }}），依据编号 {{ event.evidenceRef }}。
              <template v-if="!recordOnly">系统会重算该员工本项和月度总分。</template>删除最后一笔后，该项恢复为未登记，保留变更历史。</p>
            <label class="form-field">删除原因<textarea v-model="reason" required rows="3" maxlength="500" /></label>
          </template>
          <template v-else>
            <ReviewEventFields v-model="event" :indicator="indicator" :original="original" require-description />
            <label v-if="zero"><input v-model="replaceZero" type="checkbox" required /> 确认用真实事项替换已核实零次</label>
          </template>
        </template>
      </LoadFeedback>
    </fieldset>
    <p v-if="failure" role="alert" class="inline-error">{{ failure }}</p>
    <footer class="form-actions">
      <button type="button" class="button" :disabled="pending" @click="emit('cancel')">取消</button>
      <button v-if="conflict" type="button" class="button primary" @click="emit('refresh')">刷新清单</button>
      <button v-else class="button" :class="operation === 'REMOVE' ? 'danger-button' : 'primary'"
        :disabled="stale || pending || loading || !event">{{ operation === 'REMOVE' ? '确认删除' : '保存调整' }}</button>
    </footer>
  </form>
</template>
<style scoped>
fieldset { min-width: 0; display: grid; gap: 14px; border: 1px solid var(--border); padding: 14px; }
p { margin: 0; overflow-wrap: anywhere; }
.form-field :deep(.el-select) { width: 100%; }
</style>
