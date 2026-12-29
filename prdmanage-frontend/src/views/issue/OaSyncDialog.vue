<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { oaSyncApi, supportSyncFor, type SyncMode, type OaRun, type PresalesOaSettings } from '../../api/oaSync'
import { describeError } from '../../composables/useFormFeedback'
import { downloadBlob } from '../../utils/blob'
import { ApiError } from '../../utils/http'

import { supportLabels, type SupportWorkflow } from '../../api/supportTypes'
const props = defineProps<{ mode?: 'issue' | 'presales'; workflowType?: SupportWorkflow }>()
const emit = defineEmits<{ finished: [] }>()
const presales = props.mode === 'presales'
const workflow = props.workflowType ?? 'SER01'
const api = presales ? supportSyncFor(workflow) : oaSyncApi
const syncMode = ref<SyncMode>('DEFAULT')
const dateLabel = presales && workflow === 'BSAL05' ? '申请日期' : '归档日期'
const customDate = computed(() => !presales || syncMode.value === 'INCREMENTAL')
const open = ref(false)
const busy = ref(false)
const settings = ref<PresalesOaSettings>()
const run = ref<OaRun | null>(null)
const runId = ref<string>()
const startDate = ref('')
const dateError = ref('')
const failure = ref('')
const retryRead = ref(false)
const active = computed(() => isActive(run.value))
const choosingDate = computed(() => !!settings.value && !runId.value)
const formId = useId()
const labels = { SUCCEEDED: '同步成功', FAILED: '同步失败', PARTIAL_FAILED: '部分失败', QUEUED: '等待执行', RUNNING: '同步中' }
const stageLabels: Partial<Record<OaRun['stage'], string>> = {
  FETCHING: '正在从 OA 拉取',
  APPLYING: '正在入库',
  REPLAYING: '正在重算本地旧版映射',
}
let request: AbortController | undefined
let timer: number | undefined
let refreshed = ''
let prepareStart = false
const isActive = (value: OaRun | null) => value?.status === 'QUEUED' || value?.status === 'RUNNING'

function reset() {
  request?.abort()
  window.clearTimeout(timer)
}

function poll(context: AbortController, id: string) {
  window.clearTimeout(timer)
  timer = window.setTimeout(() => read(context, id), 600)
}

function update(value: OaRun | null, context: AbortController) {
  if (context.signal.aborted || !open.value) return
  run.value = value
  if (!value) return
  runId.value = value.runId
  if (active.value) {
    poll(context, value.runId)
  } else if (refreshed !== value.runId) {
    refreshed = value.runId
    emit('finished')
  }
}

async function read(context: AbortController, id?: string) {
  try {
    const result = id ? await api.run(id, context.signal) : await api.latest(context.signal)
    if (context.signal.aborted) return
    if (retryRead.value) failure.value = ''
    retryRead.value = false
    update(result, context)
  } catch (e) {
    reportReadError(e, context)
  }
}

function reportReadError(error: unknown, context: AbortController) {
  if (context.signal.aborted) return
  failure.value = describeError(error)
  retryRead.value = true
}

async function show(forStart: boolean) {
  if (open.value || busy.value) return
  reset()
  const context = request = new AbortController()
  prepareStart = forStart
  run.value = null
  runId.value = undefined
  settings.value = undefined
  syncMode.value = 'DEFAULT'
  startDate.value = ''
  dateError.value = ''
  failure.value = ''
  retryRead.value = false
  open.value = true
  busy.value = true
  try {
    if (forStart) await prepare(context)
    else await read(context)
  } catch (e) {
    reportReadError(e, context)
  } finally {
    if (!context.signal.aborted) busy.value = false
  }
}

async function prepare(context: AbortController) {
  const [latest, config] = await Promise.allSettled([
    api.latest(context.signal), api.settings(context.signal),
  ])
  if (context.signal.aborted) return
  if (latest.status === 'rejected') throw latest.reason
  if (isActive(latest.value)) {
    update(latest.value, context)
    return
  }
  if (config.status === 'rejected') throw config.reason
  settings.value = config.value
  startDate.value = config.value.startDate
}

async function start() {
  const context = request
  if (!context || busy.value || !choosingDate.value || !settings.value?.enabled || (customDate.value && !startDate.value)) return
  if (presales && syncMode.value === 'FULL' && !window.confirm('将同步' + supportLabels[workflow] + '全部来源记录，确认继续？')) return
  busy.value = true
  failure.value = ''
  dateError.value = ''
  try {
    const started = await api.start(!presales && startDate.value === settings.value.startDate ? undefined : {
      mode: presales ? syncMode.value : undefined,
      startDate: customDate.value ? startDate.value : undefined,
    }, context.signal)
    if (context.signal.aborted) return
    runId.value = started.runId
    await read(context, started.runId)
  } catch (e) {
    if (context.signal.aborted) return
    dateError.value = e instanceof ApiError ? e.details.fieldErrors?.startDate ?? '' : ''
    if (!dateError.value) failure.value = describeError(e)
  } finally {
    if (!context.signal.aborted) busy.value = false
  }
}

async function retry() {
  const context = request
  if (!context || busy.value) return
  if (!runId.value) {
    open.value = false
    return show(prepareStart)
  }
  busy.value = true
  try {
    await read(context, runId.value)
  } finally {
    if (!context.signal.aborted) busy.value = false
  }
}

async function stop() {
  if (!run.value || busy.value) return
  const id = run.value.runId
  reset()
  const context = request = new AbortController()
  busy.value = true
  failure.value = ''
  retryRead.value = false
  try {
    update(await api.stop(id, context.signal), context)
  } catch (e) {
    if (!context.signal.aborted) {
      failure.value = describeError(e)
      poll(context, id)
    }
  } finally {
    if (!context.signal.aborted) busy.value = false
  }
}

async function download() {
  const context = request
  if (!context || !run.value || busy.value) return
  const id = run.value.runId
  busy.value = true
  failure.value = ''
  try {
    const data = await api.failures(id, context.signal)
    const prefix = presales ? 'oa-sync-presales-' : 'oa-sync-'
    if (!context.signal.aborted) downloadBlob(data, prefix + id + '-failures.xlsx')
  } catch (e) {
    if (!context.signal.aborted) failure.value = describeError(e)
  } finally {
    if (!context.signal.aborted) busy.value = false
  }
}
watch(open, value => { if (!value) { reset(); busy.value = false } }, { flush: 'sync' })
onBeforeUnmount(reset)
</script>
<template>
  <button type="button" class="button" @click="show(true)">同步</button>
  <button type="button" class="button" @click="show(false)">查看最新结果</button>
  <ModalPanel v-model="open" :title="presales ? 'OA ' + supportLabels[workflow] + '同步' : 'OA 工单同步'">
    <p v-if="failure" role="alert" class="inline-error">{{ failure }}
      <button v-if="retryRead" type="button" class="text-button" :disabled="busy" @click="retry">重新读取</button>
    </p>
    <form v-if="choosingDate" :id="formId" @submit.prevent="start">
      <label v-if="presales" class="form-field">同步范围
        <select v-model="syncMode" :disabled="busy" @change="dateError = ''">
          <option value="DEFAULT">默认同步（按配置）</option>
          <option value="INCREMENTAL">指定日期同步</option>
          <option value="FULL">全量同步</option>
        </select>
      </label>
      <p v-if="presales && syncMode === 'DEFAULT'">{{ dateLabel }}晚于 {{ settings?.startDate }}</p>
      <p v-if="presales && syncMode === 'FULL'">不限制日期，全量处理可能需要较长时间。</p>
      <FormField v-if="customDate" :label="dateLabel + '晚于'" required :error="dateError" v-slot="{ id, descriptionId }">
        <input :id="id" v-model="startDate" type="date" required min="1000-01-01" max="9999-12-31"
          :aria-describedby="descriptionId" :aria-invalid="!!dateError" :disabled="busy" @input="dateError = ''" />
      </FormField>
      <p v-if="!settings?.enabled" class="muted">请先在系统管理启用 OA 同步。</p>
    </form>
    <p v-else-if="!run && !failure">{{ busy ? '正在读取批次…' : '暂无同步记录' }}</p>
    <template v-if="run">
      <p class="muted">批次 {{ run.runId }} · {{ run.startDate ? dateLabel + '晚于 ' + run.startDate : '全量同步' }}</p>
      <p role="status"><strong>{{ run.stopping ? '正在停止同步' : stageLabels[run.stage] ?? labels[run.status] }}</strong></p>
      <template v-if="run.totalCount !== null">
        <p>已处理 {{ run.processedCount }} / {{ run.totalCount }}，原始行数 {{ run.rawRowCount }}</p>
        <progress v-if="run.totalCount > 0" :value="run.processedCount" :max="run.totalCount" aria-label="入库进度" />
      </template>
      <dl v-if="run.totalCount !== null || !active" class="record-details">
        <dt>成功</dt><dd>{{ run.createdCount + run.updatedCount + run.unchangedCount }}</dd>
        <dt>新增</dt><dd>{{ run.createdCount }}</dd><dt>更新</dt><dd>{{ run.updatedCount }}</dd>
        <dt>无变化</dt><dd>{{ run.unchangedCount }}</dd><dt>待维护</dt><dd>{{ run.pendingCount }}</dd>
        <dt>失败</dt><dd>{{ run.failedCount }}</dd>
      </dl>
      <p v-if="run.batchError" role="alert" class="inline-error">{{ run.batchError }}</p>
    </template>
    <template #footer>
      <button v-if="choosingDate" type="submit" :form="formId" class="button primary"
        :disabled="busy || !settings?.enabled || (customDate && !startDate)">开始同步</button>
      <button v-if="active" class="button" :disabled="busy || run?.stopping" @click="stop">停止同步</button>
      <button v-if="run?.failureExportable" class="button primary" :disabled="busy" @click="download">导出失败明细</button>
      <button class="button" @click="open = false">关闭弹窗</button>
    </template>
  </ModalPanel>
</template>
<style scoped>
progress { width: 100%; accent-color: var(--accent); }
.record-details { margin-top: 12px; }
</style>
