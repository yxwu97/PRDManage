<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import { supportApi, type PresalesAction, type PresalesDetail, type PresalesTransitionWrite } from '../../api/presales'
import type { ParticipantWrite } from '../../api/rd'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import ParticipantFields from '../../components/common/ParticipantFields.vue'
import RichTextEditor from '../../components/editor/RichTextEditor.vue'
import { richImageIds } from '../../components/editor/richText'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { presalesActions } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ support: PresalesDetail }>()
const emit = defineEmits<{ changed: [PresalesDetail] }>()
const action = ref<PresalesAction>('ASSIGN')
const open = ref(false)
const participants = ref<ParticipantWrite[]>([])
const solution = ref('')
const report = ref('')
const reason = ref('')
const solutionBusy = ref(false)
const reportBusy = ref(false)
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const blocked = computed(() => pending.value || solutionBusy.value || reportBusy.value)
const formId = useId()
const actions = computed<PresalesAction[]>(() => {
  if (props.support.hasOaSource !== false || !session.can('PRESALES_SUPPORT', 'EDIT')) return []
  switch (props.support.status) {
    case 'UNASSIGNED': return ['ASSIGN']
    case 'IN_PROGRESS': return ['RESOLVE']
    case 'RESOLVED': return ['RETURN', 'CLOSE']
    case 'CLOSED': return []
  }
})

function prepare(next: PresalesAction) {
  action.value = next
  participants.value = props.support.participants.map(({ role, userId }) => ({ role, userId }))
  if (!participants.value.some(({ role }) => role === 'OWNER')) participants.value.push({ role: 'OWNER', userId: '' })
  solution.value = props.support.solutionHtml ?? ''
  report.value = props.support.reportHtml ?? ''
  reason.value = ''
  failure.value = ''
  fields.value = {}
  open.value = true
}

function actionFields(): PresalesTransitionWrite {
  const data: PresalesTransitionWrite = { action: action.value, version: props.support.version }
  if (action.value === 'ASSIGN') data.participants = participants.value.filter(person => person.userId)
  if (action.value === 'RESOLVE') {
    data.solutionHtml = solution.value
    data.solutionImageFileIds = richImageIds(solution.value)
    if (report.value !== (props.support.reportHtml ?? '')) {
      data.reportHtml = report.value || null
      data.reportImageFileIds = richImageIds(report.value)
    }
  }
  if (action.value === 'RETURN') data.reason = reason.value.trim()
  return data
}

function save() {
  if (blocked.value || !actions.value.includes(action.value)) return
  return submit(async () => {
    const updated = await supportApi(props.support.workflowType).transition(props.support.id, actionFields())
    emit('changed', updated)
    open.value = false
    notify('技术支持状态已更新')
  })
}
</script>

<template>
  <button v-for="item in actions" :key="item" class="button" type="button" @click="prepare(item)">{{ presalesActions[item] }}</button>
  <ModalPanel v-if="actions.includes(action)" v-model="open" :title="presalesActions[action]" :dismissible="!blocked">
    <form v-if="open" :id="formId" class="form-grid" @submit.prevent="save">
      <FormField v-if="action === 'ASSIGN'" label="处理人员" wide required :error="fields.participants">
        <ParticipantFields v-model="participants" :seed="support.participants" owner-required />
      </FormField>
      <template v-if="action === 'RESOLVE'">
        <FormField label="解决方案（处理人意见）" wide required :error="fields.solutionHtml || fields.solutionImageFileIds" v-slot="{ id }">
          <RichTextEditor :id="id" v-model="solution" label="解决方案（处理人意见）" purpose="PRESALES_SOLUTION_IMAGE" @busy="solutionBusy = $event" />
        </FormField>
        <FormField label="支持报告" wide :error="fields.reportHtml || fields.reportImageFileIds" v-slot="{ id }">
          <RichTextEditor :id="id" v-model="report" label="支持报告" purpose="PRESALES_REPORT_IMAGE" @busy="reportBusy = $event" />
        </FormField>
      </template>
      <FormField v-if="action === 'RETURN'" label="退回原因" wide required :error="fields.reason" v-slot="{ id }">
        <textarea :id="id" v-model="reason" rows="3" required />
      </FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="blocked" @click="open = false">取消</button>
      <button class="button primary" :form="formId" :disabled="blocked">确认{{ presalesActions[action] }}</button>
    </template>
  </ModalPanel>
</template>
