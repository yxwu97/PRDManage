<script setup lang="ts">
import { computed, onScopeDispose, ref, watch } from 'vue'
import { checkReviewDenial } from './reviewRefresh'
import { isReviewConflict, monthlyReview, type ReviewSheet, type ReviewList, type FeedbackField, type ReviewPermission } from '../../../api/monthlyReview'
import { useSessionStore } from '../../../stores/session'
import { describeError } from '../../../composables/useFormFeedback'
import { useNotice } from '../../../composables/useNotice'
import { requestIdForPayload } from '../../collaboration/presentation'

const props = defineProps<{ sheet: ReviewSheet; period: ReviewList; month: string; revision: string; invalidated?: boolean }>()
const emit = defineEmits<{ refresh: []; busy: [boolean]; editing: [boolean] }>()
const { notify } = useNotice()
const session = useSessionStore()
const fields: { name: FeedbackField; title: string; action: ReviewPermission }[] = [
  { name: 'rating', title: '最终绩效评定', action: 'RATING' },
  { name: 'feedback', title: '考核反馈', action: 'FEEDBACK' },
  { name: 'selfConfirmation', title: '本人签字确认', action: 'SELF_CONFIRMATION' },
  { name: 'approval', title: '批准', action: 'APPROVAL' },
]
const pending = ref(false)
let disposed = false
onScopeDispose(() => { disposed = true })
const conflict = ref(false)
const failure = ref('')
const draft = ref<Record<string,string>>(Object.fromEntries(fields.map(({name}) => [name, props.sheet[name] ?? ''])))
const nextId = requestIdForPayload()
function writable(action: ReviewPermission) {
  if (props.sheet.roleRefreshPending) return false
  if (!props.period.serverMonth || props.month >= props.period.serverMonth) return false
  if (props.period.periodState === 'FROZEN' || props.sheet.state === 'FROZEN' || !props.period.permissions.includes(action)) return false
  if (props.sheet.approval || (props.sheet.selfConfirmation && action !== 'APPROVAL')) return false
  if (action === 'SELF_CONFIRMATION' && props.sheet.userId !== session.user?.id) return false
  if (action === 'SELF_CONFIRMATION' || action === 'APPROVAL') return props.sheet.state === 'READY'
  return true
}
const changes = computed(() => fields.filter(({name,action}) => writable(action) && draft.value[name].trim() !== (props.sheet[name] ?? '')))
watch(() => changes.value.length > 0, value => emit('editing', value), { flush: 'sync' })
async function save() {
  if (pending.value || conflict.value || props.invalidated || !changes.value.length) return
  const payload = { version: props.sheet.version, revision: props.revision,
    ...Object.fromEntries(changes.value.map(({ name }) => [name, draft.value[name].trim() || null])) }
  failure.value = ''
  pending.value = true
  emit('busy', true)
  try {
    await monthlyReview.feedback(props.month, props.sheet.userId, { requestId: nextId(payload), ...payload })
    if (disposed) return
    notify('已更新月表填写项')
    emit('refresh')
  } catch (error) {
    if (disposed) return
    checkReviewDenial(error)
    conflict.value = isReviewConflict(error)
    failure.value = describeError(error)
  } finally { pending.value = false; if (!disposed) emit('busy', false) }
}
</script>
<template>
  <form @submit.prevent="save">
    <h2>评定与反馈</h2>
    <p v-if="period.periodState === 'FROZEN'" class="muted">已冻结，仅可查看。</p>
    <p v-else-if="sheet.roleRefreshPending" class="muted">角色变化核对完成前，仅可查看已发布成绩。</p>
    <p v-else-if="month >= period.serverMonth" class="muted">次月起可按权限办理评定、反馈、本人确认和批准。</p>
    <p v-else-if="sheet.state === 'PENDING'" class="muted">核对完成后方可签字或批准。</p>
    <div class="feedback">
      <label v-for="field in fields" :key="field.name">
        {{ field.title }}
        <textarea v-model="draft[field.name]" rows="3" :readonly="!writable(field.action) || pending || conflict"
          :maxlength="field.name === 'rating' ? 120 : 4000" />
      </label>
    </div>
    <p v-if="failure" role="alert" class="inline-error">{{ failure }}</p>
    <footer class="form-actions">
      <button v-if="conflict" class="button" type="button" @click="emit('refresh')">刷新列表</button>
      <button v-else-if="fields.some(field => writable(field.action))" class="button primary" :disabled="invalidated || pending || !changes.length">保存修改项</button>
    </footer>
  </form>
</template>
<style scoped>
.feedback { display:grid; gap:16px; grid-template-columns:repeat(auto-fit,minmax(min(240px,100%),1fr)); }
textarea { display:block; width:100%; resize:vertical; margin-top:6px; }
textarea:read-only { background:var(--surface); color:var(--muted); }
</style>
