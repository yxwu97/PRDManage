<script setup lang="ts">
import { computed, onScopeDispose, ref } from 'vue'
import { monthlyReview, isReviewConflict, type ReviewEvent, type ReviewLine, type ReviewSheet } from '../../../api/monthlyReview'
import { requestIdForPayload, newRequestId } from '../../collaboration/presentation'
import { useNotice } from '../../../composables/useNotice'
import { describeError } from '../../../composables/useFormFeedback'
import { blankEvent, eventHint, eventChanged, eventContent, eventIssue, eventKinds } from './reviewEvents'
import { checkReviewDenial, notifyReviewChanged } from './reviewRefresh'
import ReviewEventFields from './ReviewEventFields.vue'

const props = defineProps<{ invalidated?: boolean; month: string; sheet: ReviewSheet; revision: string; line: ReviewLine; initial: ReviewEvent[]; zero: boolean }>()
const emit = defineEmits<{ saved: [revision: string]; refresh: []; cancel: []; busy: [boolean] }>()
const indicator = props.line.indicator
const initial = new Map(props.initial.map(event => [event.eventKey, event]))
const actions = props.sheet.adjustmentActions?.[indicator] ?? []
const canAdd = actions.includes('ADD') && (!props.zero || actions.includes('REMOVE'))
const canEdit = actions.includes('EDIT')
const canRemove = actions.includes('REMOVE')
const events = ref(props.initial.map(e => ({ ...e })))
const limit = indicator === 'PROPOSAL' && props.sheet.ruleVersion !== '3' ? 1 : 500
const removed = computed(() => {
  const active = new Set(events.value.map(event => event.eventKey))
  return props.initial.filter(event => !active.has(event.eventKey))
})
const reasons = ref<Record<string, string>>(Object.create(null))
const zero = ref(props.zero)
const replaceZero = ref(false)
const pending = ref(false)
let disposed = false
onScopeDispose(() => { disposed = true })
const failure = ref('')
const conflict = ref(false)
const nextId = requestIdForPayload()
const { notify } = useNotice()
const changed = computed(() => removed.value.length || zero.value !== props.zero ||
  events.value.some(event => eventChanged(event, initial.get(event.eventKey))))

function add() {
  if (!canAdd || events.value.length >= limit) return
  zero.value = replaceZero.value = false
  events.value.push(blankEvent(indicator, props.line.provider ?? '', newRequestId()))
}
function undo(event: ReviewEvent) {
  if (events.value.length >= limit) return
  zero.value = false
  events.value.push({ ...event })
  delete reasons.value[event.eventKey]
}

async function save() {
  if (props.invalidated || pending.value || conflict.value || !changed.value || (!zero.value && !events.value.length)) return
  failure.value = ''
  const replacing = props.zero && !!events.value.length
  if (replacing && !replaceZero.value) {
    failure.value = '请先确认用真实事项替换核实零次'
    return
  }
  const removalReasons = removed.value.map(({ eventKey }) => ({ eventKey, reason: reasons.value[eventKey]?.trim() }))
  if (removalReasons.some(item => !item.reason)) {
    failure.value = '每条被移除的事项都须填写删除原因'
    return
  }
  const submitted: ReviewEvent[] = []
  for (const event of events.value) {
    const original = initial.get(event.eventKey)
    if (original && !eventChanged(event, original)) {
      submitted.push(original)
      continue
    }
    const issue = eventIssue(event, original)
    if (issue) {
      failure.value = issue
      return
    }
    submitted.push({ ...eventContent(event), eventKey: event.eventKey, description: event.description?.trim() })
  }
  const payload = {
    revision: props.revision, version: props.sheet.version, indicator, confirmedZero: zero.value,
    events: submitted, auditVersion: 2 as const, removalReasons, confirmReplaceZero: replacing ? true as const : undefined,
  }
  pending.value = true
  emit('busy', true)
  try {
    const result = await monthlyReview.events(props.month, props.sheet.userId, { ...payload, requestId: nextId(payload) })
    if (disposed) {
      notifyReviewChanged(props.month)
      return
    }
    notify('事件已保存，月表版本 ' + result.revision)
    emit('saved', result.revision)
    notifyReviewChanged(props.month)
  } catch (e) {
    if (disposed) return
    checkReviewDenial(e)
    conflict.value = isReviewConflict(e)
    failure.value = describeError(e) + (conflict.value ? '。本次修改未提交，刷新后请重新核对。' : '')
  } finally { pending.value = false; if (!disposed) emit('busy', false) }
}
</script>

<template>
  <form @submit.prevent="save">
    <fieldset :disabled="invalidated || pending || conflict">
      <legend>整组更新 · {{ line.name }}</legend>
      <p>{{ eventHint(indicator, sheet.ruleVersion) }}保存将更新本项全部事件并重新核算。</p>
      <label><input v-model="zero" type="checkbox" :disabled="!!events.length || !canAdd" /> 已核实为零次</label>
      <p v-if="!events.length && !zero" class="muted">
        <template v-if="sheet.ruleVersion === '3'">未登记事项按默认分计算，无须确认零次。</template>
        <template v-else>没有真实事项时请确认零次。</template>要恢复为未登记，请在绩效调整清单删除对应事项。</p>
      <section v-for="(event, index) in events" :key="event.eventKey" class="event">
        <ReviewEventFields v-model="events[index]" :indicator="indicator" :original="initial.get(event.eventKey)"
          :disabled="initial.has(event.eventKey) && !canEdit" />
        <button v-if="!initial.has(event.eventKey) || canRemove" type="button" class="text-button danger" @click="events.splice(index, 1)">移除</button>
      </section>
      <section v-for="event in removed" :key="event.eventKey" class="event">
        <p>将移除 {{ eventKinds[indicator]?.[event.kind] }} · {{ event.evidenceRef }}，重算该员工成绩。</p>
        <label class="form-field">删除原因
          <textarea v-model="reasons[event.eventKey]" required maxlength="500" rows="2" />
        </label>
        <button type="button" class="text-button" :disabled="events.length >= limit" @click="undo(event)">撤销移除</button>
      </section>
      <button v-if="canAdd" class="button" type="button" :disabled="events.length >= limit" @click="add">添加事件</button>
      <label v-if="props.zero && events.length"><input v-model="replaceZero" type="checkbox" required /> 确认用真实事项替换已核实零次</label>
    </fieldset>
    <p v-if="failure" role="alert" class="inline-error">{{ failure }}</p>
    <footer class="form-actions">
      <button type="button" class="button" :disabled="pending" @click="emit('cancel')">取消</button>
      <button v-if="conflict" type="button" class="button" @click="emit('refresh')">刷新列表</button>
      <button v-else class="button primary" :disabled="invalidated || pending || !changed || (!events.length && !zero)">保存并重算</button>
    </footer>
  </form>
</template>
<style scoped>
fieldset { border: 1px solid var(--border); min-width: 0; }
.event { display: grid; gap: 10px; padding: 14px 0; margin-top: 14px; border-top: 1px solid var(--border); overflow-wrap: anywhere; }
.event button { justify-self: start; }
</style>
