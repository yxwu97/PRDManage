<script setup lang="ts">
import { computed, reactive, ref, shallowRef, watch } from 'vue'
import { documentApi, type DocumentItem, type DocumentWriteResult } from '../../api/document'
import type { PrivateFile } from '../../api/file'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ListPager from '../../components/common/ListPager.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { formatTime } from '../../utils/format'
import { ApiError } from '../../utils/http'
import DocumentInput from './DocumentInput.vue'
import DocumentFileActions from './DocumentFileActions.vue'
import { requestIdForPayload } from './presentation'
import { documentDescription, uploadDocument, validateDocumentFile } from './useDocumentForm'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ document: DocumentItem; readOnly?: boolean }>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ updated: [DocumentWriteResult] }>()
const { notify } = useNotice()
const state = reactive({ pageNum: 1, pageSize: 10, sort: '' })
const { rows, total, loading, failure: historyError, load } = useBusinessList(state, computed(() => ({})),
  params => documentApi.versions(props.document.id, params))
const { pending, failure, fields, submit } = useFormFeedback()
const adding = ref(false)
const number = ref('')
const description = ref('')
const file = shallowRef<File>()
const uploaded = shallowRef<PrivateFile>()
const fileError = ref('')
const version = ref(props.document.version)
const requestId = requestIdForPayload()
watch(() => props.document.version, value => { version.value = value })

function choose(files: File[]) {
  const chosen = files[0]
  if (!chosen || pending.value) return
  fileError.value = ''
  try {
    validateDocumentFile(chosen)
    file.value = chosen
    uploaded.value = undefined
  } catch (error) {
    fileError.value = describeError(error)
  }
}

function cancel() {
  adding.value = false
  number.value = ''
  description.value = ''
  file.value = undefined
  uploaded.value = undefined
  failure.value = ''
  fileError.value = ''
  fields.value = {}
}

function save() {
  return submit(async () => {
    if (!file.value || !number.value.trim()) throw new Error('请填写版本号并选择文件')
    const note = documentDescription(description.value)
    uploaded.value ??= await uploadDocument(file.value)
    const payload = { version: version.value, fileId: uploaded.value.fileId, versionNo: number.value.trim(), description: note }
    let saved: DocumentWriteResult
    try {
      saved = await documentApi.append(props.document.id, { ...payload, clientRequestId: requestId(payload) })
    } catch (error) {
      if (error instanceof ApiError && error.details.errorCode === 'INVALID_FILE_BINDING') uploaded.value = undefined
      if (error instanceof ApiError && error.details.errorCode === 'VERSION_CONFLICT') {
        const latest = await documentApi.versions(props.document.id, { pageNum: 1, pageSize: 10 })
        const current = latest.items.at(0)
        if (current) {
          // The first committed version has concurrency version zero. Appends only add rows.
          version.value = String(latest.total - 1)
          emit('updated', { id: props.document.id, version: version.value, savedVersion: current })
        }
        void load()
      }
      throw error
    }
    version.value = saved.version
    emit('updated', saved)
    cancel()
    if (state.pageNum === 1) await load()
    else state.pageNum = 1
    notify('新版本已保存')
  })
}
</script>
<template>
  <ModalPanel v-model="open" :title="document.name + ' · 版本'" drawer :dismissible="!pending" class="version-window">
    <div class="actions version-tools">
      <span class="muted">当前版本 {{ document.currentVersion.versionNo }}</span>
      <button v-if="!readOnly && !document.readOnly && !adding && session.can('DOCUMENT', 'EDIT')" class="button primary" type="button" @click="adding = true">追加版本</button>
    </div>
    <form v-if="adding" class="surface append-form" @submit.prevent="save">
      <div class="form-grid">
        <FormField label="版本号" required :error="fields.versionNo" v-slot="{ id }">
          <input :id="id" v-model="number" maxlength="64" :disabled="pending" required />
        </FormField>
        <FormField label="上传文件" required wide :error="fileError || fields.fileId" v-slot="{ id }">
          <DocumentInput :id="id" :disabled="pending" @files="choose" />
          <span v-if="file">{{ file.name }}</span>
        </FormField>
        <FormField label="版本说明" wide :error="fields.description" v-slot="{ id }">
          <textarea :id="id" v-model="description" rows="3" :disabled="pending" />
        </FormField>
      </div>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <div class="form-actions">
        <button class="button" type="button" :disabled="pending" @click="cancel">取消</button>
        <button class="button primary" type="submit" :disabled="pending">{{ pending ? '保存中…' : '保存版本' }}</button>
      </div>
    </form>
    <LoadFeedback :loading="loading" :failure="historyError" :empty="total === 0" @retry="load">
      <ul class="version-list">
        <li v-for="row in rows" :key="row.id">
          <div class="actions">
            <strong class="version-number">{{ row.versionNo }}</strong>
            <span v-if="row.id === document.currentVersion.id" class="muted">当前版本</span>
            <span class="muted">{{ row.uploaderName }} · {{ formatTime(row.createTime) }}</span>
          </div>
          <span class="version-file">{{ row.originalName }}</span>
          <p v-if="row.description" class="version-note">{{ row.description }}</p>
          <div class="actions"><DocumentFileActions :document-id="document.id" :version="row" /></div>
        </li>
      </ul>
    </LoadFeedback>
    <ListPager :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
      @page="state.pageNum = $event" @size="state.pageSize = $event; state.pageNum = 1" />
  </ModalPanel>
</template>
<style scoped>
.version-window :deep(.dialog-content) { grid-template-columns: minmax(0, 1fr); }
.version-window :deep(.panel-heading h2) { min-width: 0; overflow-wrap: anywhere; }
.version-window :deep(.panel-heading button) { flex-shrink: 0; }
.version-window :deep(.dialog-body) { min-width: 0; }
.version-tools { justify-content: space-between; margin-bottom: 12px; }
.append-form { padding: 12px; margin-bottom: 14px; }
.version-list { list-style: none; margin: 0; padding: 0; }
.version-list li { display: grid; gap: 7px; padding: 13px 0; border-bottom: 1px solid var(--border); }
.version-list li:last-child { border-bottom: 0; }
.version-number, .version-file, .version-note { max-width: 100%; overflow-wrap: anywhere; }
.version-note { white-space: pre-wrap; }
</style>
