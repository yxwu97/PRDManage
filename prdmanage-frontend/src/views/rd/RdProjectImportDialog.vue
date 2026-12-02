<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, useId, useTemplateRef } from 'vue'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { rdImportApi, type RdImportRun } from '../../api/rdImport'
import { describeError } from '../../composables/useFormFeedback'
import { downloadBlob } from '../../utils/blob'
import { ApiError } from '../../utils/http'

const emit = defineEmits<{ finished: [] }>()
const limit = 50 * 1024 * 1024
const open = ref(false)
const view = ref<'upload' | 'latest'>('upload')
const file = shallowRef<File>()
const attachments = shallowRef<File[]>([])
const run = ref<RdImportRun | null>(null)
const runPending = computed(() => isActive(run.value))
const reading = ref(false)
const submitting = ref(false)
const downloading = ref(false)
const formError = ref('')
const readError = ref('')
const downloadError = ref('')
const formId = useId()
const form = useTemplateRef('importForm')
const lifecycle = new AbortController()
let pollTimer: number | undefined

const statusLabels = {
  QUEUED: '等待执行',
  RUNNING: '导入中',
  SUCCEEDED: '导入成功',
  PARTIAL_FAILED: '部分失败',
  FAILED: '导入失败',
}
const workbookError = computed(() => {
  if (!file.value) return ''
  if (file.value.size > limit) return `${file.value.name} 超过 50 MiB。`
  return /\.xlsx$/i.test(file.value.name) ? '' : '请选择 .xlsx 工作簿。'
})
const largeAttachments = computed(() => attachments.value.filter(item => item.size > limit))
const mixedArchives = computed(() => attachments.value.length > 1 && attachments.value.some(item => /\.zip$/i.test(item.name)))
const canSubmit = computed(() => file.value && !workbookError.value && !largeAttachments.value.length
  && !mixedArchives.value && !runPending.value && !submitting.value && !reading.value)

function isActive(value: RdImportRun | null) {
  return value?.status === 'QUEUED' || value?.status === 'RUNNING'
}

function showUpload() {
  open.value = true
  view.value = runPending.value ? 'latest' : 'upload'
  if (!runPending.value) void readRun()
}

function showRecent() {
  view.value = 'latest'
  downloadError.value = ''
  if (!runPending.value) void readRun()
}

function setFiles(event: Event, kind: 'workbook' | 'attachments') {
  const selected = Array.from((event.target as HTMLInputElement).files ?? [])
  if (kind === 'workbook') file.value = selected[0]
  else attachments.value = selected
  formError.value = ''
}

function receiveRun(value: RdImportRun | null, started = false) {
  const finished = isActive(run.value) && value?.runId === run.value?.runId && !isActive(value)
  run.value = value
  if (value && isActive(value)) {
    if (open.value) view.value = 'latest'
    pollTimer = window.setTimeout(() => readRun(value.runId), 600)
  } else if (finished || (started && value)) {
    emit('finished')
  }
}

async function readRun(id?: string) {
  if (reading.value || submitting.value) return
  window.clearTimeout(pollTimer)
  reading.value = true
  readError.value = ''
  try {
    const value = id ? await rdImportApi.get(id, lifecycle.signal) : await rdImportApi.latest(lifecycle.signal)
    if (!lifecycle.signal.aborted) receiveRun(value)
  } catch (error) {
    if (!lifecycle.signal.aborted) readError.value = describeError(error)
  } finally {
    reading.value = false
  }
}

async function start() {
  if (!file.value || !canSubmit.value) return
  submitting.value = true
  formError.value = ''
  readError.value = ''
  downloadError.value = ''
  try {
    const result = await rdImportApi.start(file.value, attachments.value, lifecycle.signal)
    if (lifecycle.signal.aborted) return
    view.value = 'latest'
    form.value?.reset()
    file.value = undefined
    attachments.value = []
    receiveRun(result, true)
  } catch (error) {
    if (lifecycle.signal.aborted) return
    formError.value = error instanceof ApiError && error.status === 413
      ? `${describeError(error)}。单件文件（含 ZIP 解压后的文件）上限 50 MiB，整次上传上限 54 MB。`
      : describeError(error)
  } finally {
    submitting.value = false
  }
}

async function download() {
  if (!run.value?.failureExportable || downloading.value) return
  const id = run.value.runId
  downloading.value = true
  downloadError.value = ''
  try {
    const content = await rdImportApi.downloadFailures(id, lifecycle.signal)
    if (!lifecycle.signal.aborted) downloadBlob(content, `rd-project-import-${id}-failures.xlsx`)
  } catch (error) {
    if (!lifecycle.signal.aborted) downloadError.value = describeError(error)
  } finally {
    downloading.value = false
  }
}

onBeforeUnmount(() => {
  lifecycle.abort()
  window.clearTimeout(pollTimer)
})
</script>

<template>
  <button type="button" class="button" @click="showUpload">导入项目</button>
  <ModalPanel v-model="open" title="导入研发项目" :dismissible="!submitting">
    <div class="actions import-views">
      <button type="button" class="button" :class="{ active: view === 'upload' }" :aria-pressed="view === 'upload'"
        :disabled="runPending || submitting" @click="view = 'upload'">上传工作簿</button>
      <button type="button" class="button" :class="{ active: view === 'latest' }" :aria-pressed="view === 'latest'"
        :disabled="submitting" @click="showRecent">查看最近导入</button>
    </div>
    <form v-show="view === 'upload'" :id="formId" ref="importForm" @submit.prevent="start">
      <FormField label="研发项目工作簿" required :error="workbookError" hint="选择 .xlsx 文件，单件上限 50 MiB。" v-slot="{ id, descriptionId }">
        <input :id="id" type="file" accept=".xlsx" required :disabled="submitting" :aria-describedby="descriptionId"
          :aria-invalid="!!workbookError" @change="setFiles($event, 'workbook')" />
      </FormField>
      <FormField label="配套附件（可选）" :error="mixedArchives ? '请选择一个 ZIP 文件，或选择多个附件原文件。' : ''"
        hint="可选一个保留相对路径的 ZIP，或多个附件原文件。单件上限 50 MiB。" v-slot="{ id, descriptionId }">
        <input :id="id" type="file" multiple :disabled="submitting" :aria-describedby="descriptionId"
          :aria-invalid="mixedArchives || !!largeAttachments.length" @change="setFiles($event, 'attachments')" />
      </FormField>
      <ul v-if="largeAttachments.length" class="inline-error" role="alert">
        <li v-for="(item, index) in largeAttachments" :key="index">{{ item.name }} 超过 50 MiB。</li>
      </ul>
      <p v-if="formError" class="inline-error" role="alert">{{ formError }}</p>
    </form>
    <section v-if="view === 'latest'" class="import-result" aria-label="导入结果">
      <p v-if="readError" class="inline-error" role="alert">
        {{ readError }} <button type="button" class="text-button" :disabled="reading" @click="readRun(runPending ? run?.runId : undefined)">重新读取</button>
      </p>
      <p v-if="!run && !readError">{{ reading ? '正在读取批次…' : '暂无导入记录' }}</p>
      <template v-if="run">
        <p class="muted">批次 {{ run.runId }} · {{ run.fileName }}</p>
        <p role="status"><strong>{{ statusLabels[run.status] }}</strong></p>
        <p>已处理工作表 {{ run.processedSheets }} / {{ run.sheetCount }}<span v-if="run.currentSheetName"> · {{ run.currentSheetName }}</span></p>
        <progress v-if="run.sheetCount > 0" :value="run.processedSheets" :max="run.sheetCount" aria-label="工作表处理进度" />
        <p>已处理记录 {{ run.processedRows }} / {{ run.totalRows }}</p>
        <progress v-if="run.totalRows > 0" :value="run.processedRows" :max="run.totalRows" aria-label="记录处理进度" />
        <dl class="record-details">
          <dt>成功数量</dt><dd>{{ run.succeededCount }}</dd>
          <dt>失败数量</dt><dd>{{ run.failedCount }}</dd>
          <dt>新建项目</dt><dd>{{ run.createdProjectCount }}</dd>
          <dt>新建任务包</dt><dd>{{ run.createdPackageCount }}</dd>
          <dt>新增任务</dt><dd>{{ run.createdTaskCount }}</dd>
          <dt>更新任务</dt><dd>{{ run.updatedTaskCount }}</dd>
          <dt>导入文档</dt><dd>{{ run.importedDocumentCount }}</dd>
        </dl>
        <p v-if="run.batchError" class="inline-error" role="alert">{{ run.batchError }}</p>
      </template>
      <p v-if="downloadError" class="inline-error" role="alert">{{ downloadError }}</p>
    </section>
    <template #footer>
      <button v-if="view === 'upload'" type="submit" :form="formId" class="button primary" :disabled="!canSubmit">
        {{ submitting ? '正在上传…' : '开始导入' }}
      </button>
      <button v-if="view === 'latest' && run?.failureExportable" type="button" class="button primary" :disabled="downloading" @click="download">导出失败记录</button>
      <button class="button" type="button" :disabled="submitting" @click="open = false">关闭弹窗</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.import-views { margin-bottom: 16px; }
.form-field + .form-field { margin-top: 14px; }
.import-result, .inline-error { overflow-wrap: anywhere; }
.inline-error li + li { margin-top: 4px; }
input[type='file'] { min-width: 0; width: 100%; }
progress { width: 100%; accent-color: var(--accent); }
.record-details { margin-top: 12px; }
</style>
