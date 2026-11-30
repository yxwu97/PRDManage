<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import {
  issueApi, type Issue, type IssueBatchDateMode, type IssueBatchStatusResult, type IssueBatchStatusWrite, type IssueBatchTarget,
} from '../../api/issue'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import { issueStatuses } from './presentation'

type BatchRow = Pick<Issue, 'id' | 'version' | 'status' | 'requiredCompletionDate'> &
  ({ issueNo: string; supportNo?: never } | { supportNo: string; issueNo?: never })
const props = defineProps<{
  target: IssueBatchTarget
  rows: BatchRow[]
  submitBatch?: (data: IssueBatchStatusWrite) => Promise<IssueBatchStatusResult>
}>()
const emit = defineEmits<{ close: []; completed: [IssueBatchStatusResult]; reload: [] }>()
const { pending, failure, fields, submit } = useFormFeedback()
const formId = useId()
const open = ref(true)
const mode = ref<IssueBatchDateMode>('TODAY')
const date = ref('')
const stale = ref(false)
const title = computed(() => props.target === 'CLOSED' ? '标志关闭' : '标志解决')
const missingDate = computed(() => mode.value === 'REQUIRED' ? props.rows.filter(row =>
  !row.requiredCompletionDate && row.status !== 'CLOSED' && row.status !== props.target) : [])

watch(open, visible => { if (!visible) emit('close') })
watch([mode, date], () => {
  if (!stale.value) failure.value = ''
  fields.value = {}
})

function save() {
  if (missingDate.value.length || stale.value) return
  return submit(async () => {
    try {
      const result = await (props.submitBatch ?? issueApi.batchStatus)({
        items: props.rows.map(({ id, version }) => ({ id, version })),
        targetStatus: props.target,
        completionDateMode: mode.value,
        ...(mode.value === 'EXPLICIT' ? { actualCompletionDate: date.value } : {}),
      })
      emit('completed', result)
    } catch (error) {
      stale.value = error instanceof ApiError && error.details.errorCode === 'VERSION_CONFLICT'
      throw error
    }
  })
}
</script>

<template>
  <ModalPanel v-model="open" :title="title" :dismissible="!pending">
    <form :id="formId" class="bulk-status-form" @submit.prevent="save">
      <p>确定要将 {{ rows.length }} 条记录标志为{{ issueStatuses[target] }}？</p>
      <FormField label="实际完成日期来源" :error="fields.completionDateMode" required v-slot="{ id, descriptionId }">
        <select :id="id" v-model="mode" :disabled="pending" :aria-describedby="descriptionId">
          <option value="TODAY">今天</option>
          <option value="EXPLICIT">指定日期</option>
          <option value="REQUIRED">使用要求完成日期</option>
        </select>
      </FormField>
      <FormField v-if="mode === 'EXPLICIT'" label="实际完成日期" :error="fields.actualCompletionDate" required
        v-slot="{ id, descriptionId }">
        <input :id="id" v-model="date" type="date" required :disabled="pending" :aria-describedby="descriptionId" />
      </FormField>
      <p v-if="missingDate.length" class="inline-error" role="alert">
        有 {{ missingDate.length }} 条待处理记录缺少要求完成日期。涉及记录 {{ missingDate.map(row => row.supportNo ?? row.issueNo).join('、') }}
      </p>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    </form>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="open = false">取消</button>
      <button v-if="stale" class="button" type="button" @click="emit('reload')">重新加载</button>
      <button class="button primary" :form="formId" type="submit" :disabled="pending || !!missingDate.length || stale">
        {{ pending ? '正在提交…' : '确认' }}
      </button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.bulk-status-form { display: grid; gap: 12px; }
.bulk-status-form p { margin: 0; }
.bulk-status-form .inline-error { overflow-wrap: anywhere; }
</style>
