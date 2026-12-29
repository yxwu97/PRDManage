<script setup lang="ts">
import { computed, ref } from 'vue'
import { issueApiFor, type IssueAction, type IssueDetail, type TransitionWrite } from '../../api/issue'
import type { ParticipantWrite } from '../../api/rd'
import FormField from '../../components/common/FormField.vue'
import ParticipantFields from '../../components/common/ParticipantFields.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import RichTextEditor from '../../components/editor/RichTextEditor.vue'
import { richImageIds } from '../../components/editor/richText'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { issueActions } from './presentation'
import { useSessionStore } from '../../stores/session'

import { useRoute } from 'vue-router'
const operations = useRoute().query.workflowType === 'BSCM04'
const issueApi = issueApiFor(operations)

const session = useSessionStore()

const props = defineProps<{ issue: IssueDetail }>()
const emit = defineEmits<{ changed: [IssueDetail] }>()
const action = ref<IssueAction>('ASSIGN')
const open = ref(false)
const participants = ref<ParticipantWrite[]>([])
const solution = ref('')
const reason = ref('')
const note = ref('')
const imageBusy = ref(false)
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const actions = computed<IssueAction[]>(() => {
  if (props.issue.hasOaSource !== false || !session.can('ISSUE', 'EDIT')) return []
  switch (props.issue.status) {
    case 'UNASSIGNED': return ['ASSIGN']
    case 'IN_PROGRESS': return ['RESOLVE']
    case 'RESOLVED': return ['RETURN', 'CLOSE']
    case 'CLOSED': return []
  }
})
function prepare(next: IssueAction) {
  action.value = next
  if (next === 'ASSIGN') {
    const existing = props.issue.participants.map(({ role, userId }) => ({ role, userId }))
    participants.value = existing.length ? existing : [{ role: 'OWNER', userId: '' }]
  }
  solution.value = props.issue.solutionHtml ?? ''
  reason.value = ''
  note.value = ''
  failure.value = ''
  fields.value = {}
  open.value = true
}
function save() {
  if (props.issue.hasOaSource !== false) return
  return submit(async () => {
    const data: TransitionWrite = { action: action.value, version: props.issue.version }
    if (action.value === 'ASSIGN') data.participants = participants.value.filter(person => person.userId)
    if (action.value === 'RESOLVE') {
      data.solutionHtml = solution.value
      data.solutionImageFileIds = richImageIds(solution.value)
    }
    if (action.value === 'RETURN') data.reason = reason.value.trim()
    if (action.value !== 'ASSIGN') data.verificationNote = note.value.trim()
    const updated = await issueApi.transition(props.issue.id, data)
    emit('changed', updated)
    open.value = false
    notify('工单状态已更新')
  })
}
</script>
<template>
  <button v-for="item in actions" :key="item" class="button" type="button" @click="prepare(item)">{{ issueActions[item] }}</button>
  <ModalPanel v-model="open" :title="issueActions[action]" :dismissible="!pending && !imageBusy">
    <form v-if="open" id="issue-transition" class="form-grid" @submit.prevent="save">
      <FormField v-if="action === 'ASSIGN'" label="处理人员" wide required :error="fields.participants"><ParticipantFields v-model="participants" :seed="issue.participants" owner-required /></FormField>
      <FormField v-if="action === 'RESOLVE'" label="解决方案" wide required :error="fields.solutionHtml || fields.solutionImageFileIds" v-slot="{ id }">
        <RichTextEditor :id="id" v-model="solution" label="解决方案" purpose="ISSUE_SOLUTION_IMAGE" @busy="imageBusy = $event" />
      </FormField>
      <FormField v-if="action === 'RETURN'" label="退回原因" wide required :error="fields.reason" v-slot="{ id }"><textarea :id="id" v-model="reason" rows="3" required /></FormField>
      <FormField v-if="action !== 'ASSIGN'" label="验证说明" wide :error="fields.verificationNote" v-slot="{ id }"><textarea :id="id" v-model="note" rows="3" /></FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending || imageBusy" @click="open = false">取消</button>
      <button class="button primary" form="issue-transition" :disabled="pending || imageBusy">确认{{ issueActions[action] }}</button>
    </template>
  </ModalPanel>
</template>
