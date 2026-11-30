<script setup lang="ts">
import { computed, onMounted, ref, useId, watch } from 'vue'
import { integrationApi, type MergeCandidate, type ProjectMergeResult } from '../../api/integration'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import { normalizeCustomerNameKey, stripProjectSeparators, trimCustomerName } from './presentation'

const props = defineProps<{ ids: string[] }>()
const emit = defineEmits<{ close: []; completed: [ProjectMergeResult] }>()
const formId = useId()
const open = ref(true)
const rows = ref<MergeCandidate[]>([])
const targetId = ref('')
const loading = ref(false)
const previewFailure = ref('')
const stale = ref(false)
const { pending, failure, submit } = useFormFeedback()
const dateFormatter = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
})
const aliasPreview = computed(() => aliasesFor(rows.value))
const canSubmit = computed(() => Boolean(targetId.value) && !loading.value && !previewFailure.value &&
  !stale.value && !aliasPreview.value.error && !pending.value && rows.value.length >= 2)

function aliasesFor(candidates: MergeCandidate[]) {
  const names = candidates.map(row => stripProjectSeparators(row.name))
  const aliases = candidates.flatMap(row => (row.oaCustomerNames ?? '').split(/[|｜]/))
  const unique = new Map<string, string>()
  let error = ''
  for (const raw of [...names, ...aliases]) {
    const name = trimCustomerName(raw)
    if (!name) continue
    if ([...name].length > 120) error = 'OA关联客户名称单项不能超过 120 个字符，请精简后重试'
    const key = normalizeCustomerNameKey(name)
    if (!unique.has(key)) unique.set(key, name)
  }
  const value = [...unique.values()].join('|')
  const length = [...value].length
  if (!error && length > 12000) error = 'OA关联客户名称合计不能超过 12000 个字符，请先精简冗余别名'
  return { value, length, error }
}

function creationDate(value: string) {
  const timestamp = Date.parse(value)
  return Number.isFinite(timestamp) ? dateFormatter.format(timestamp) : '—'
}

async function loadPreview() {
  loading.value = true
  previewFailure.value = ''
  failure.value = ''
  try {
    rows.value = await integrationApi.mergePreview(props.ids)
    if (!rows.value.some(row => row.id === targetId.value)) targetId.value = ''
    stale.value = false
  } catch (error) {
    previewFailure.value = describeError(error)
  } finally {
    loading.value = false
  }
}

function merge() {
  if (!canSubmit.value) return
  return submit(async () => {
    try {
      emit('completed', await integrationApi.mergeProjects({
        targetProjectId: targetId.value,
        items: rows.value.map(({ id, version }) => ({ id, version })),
      }))
    } catch (error) {
      stale.value = error instanceof ApiError && (error.status === 409 || error.status === 404)
      throw error
    }
  })
}

watch(open, visible => { if (!visible) emit('close') })
onMounted(loadPreview)
</script>

<template>
  <ModalPanel v-model="open" title="项目合并" class="merge-window" :dismissible="!pending">
    <LoadFeedback :loading="loading && !rows.length" :failure="rows.length ? '' : previewFailure" @retry="loadPreview">
      <form :id="formId" v-if="rows.length" class="merge-form" @submit.prevent="merge">
        <p>请选择要保留的主项目。其他项目的关联记录将迁移至主项目，随后删除其他项目。</p>
        <div class="table-scroll">
          <table class="merge-table">
            <thead><tr>
              <th class="main-project">主项目</th>
              <th class="project-number">项目编号</th>
              <th class="project-name">项目名称</th>
              <th class="customer-names">OA关联客户名称</th>
              <th class="creation-date">创建日期</th>
              <th class="merge-count">关联工单数</th>
              <th class="merge-count">售前支持数</th>
              <th class="merge-count">关联设备数</th>
              <th class="merge-count">关联任务数</th>
              <th class="merge-count">关联文档数</th>
            </tr></thead>
            <tbody><tr v-for="row in rows" :key="row.id">
              <td class="main-project"><input type="radio" name="mergeTarget" v-model="targetId" :value="row.id"
                :aria-label="'设为主项目 ' + row.projectNo" :disabled="pending || loading" /></td>
              <td class="mono">{{ row.projectNo }}</td>
              <td class="wrap-name">{{ row.name }}</td>
              <td class="wrap-name">{{ row.oaCustomerNames || '—' }}</td>
              <td class="table-date mono">{{ creationDate(row.createTime) }}</td>
              <td class="merge-count mono">{{ row.issueCount }}</td>
              <td class="merge-count mono">{{ row.presalesSupportCount }}</td>
              <td class="merge-count mono">{{ row.deviceCount }}</td>
              <td class="merge-count mono">{{ row.taskCount }}</td>
              <td class="merge-count mono">{{ row.documentCount }}</td>
            </tr></tbody>
          </table>
        </div>
        <section class="aliases">
          <div class="actions">
            <strong>合并后的 OA关联客户名称</strong>
            <span class="muted">{{ aliasPreview.length }} / 12000 字符</span>
          </div>
          <p class="wrap-name">{{ aliasPreview.value || '—' }}</p>
          <p v-if="aliasPreview.error" class="inline-error" role="alert">{{ aliasPreview.error }}</p>
        </section>
        <p v-if="loading" class="muted" role="status">正在刷新预览…</p>
        <p v-if="previewFailure || failure" class="inline-error" role="alert">{{ previewFailure || failure }}</p>
      </form>
    </LoadFeedback>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="open = false">取消</button>
      <button v-if="stale || (rows.length && previewFailure)" class="button" type="button" :disabled="loading || pending"
        @click="loadPreview">刷新预览</button>
      <button class="button primary" :form="formId" type="submit" :disabled="!canSubmit">
        {{ pending ? '正在合并…' : '确认合并' }}
      </button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.merge-window { width: min(1120px, calc(100% - 32px)); }
.merge-window :deep(.dialog-content) { grid-template-columns: minmax(0, 1fr); }
.merge-form { display: grid; gap: 12px; }
.merge-form p { margin: 0; }
.merge-table { min-width: 1040px; table-layout: fixed; }
.merge-table :is(th, td) { padding: 10px 8px; }
.main-project { width: 64px; text-align: center; }
.main-project input { min-height: 0; margin: 0; accent-color: var(--accent); vertical-align: middle; }
.project-number { width: 118px; }
.project-name { width: 180px; }
.customer-names { width: 232px; }
.creation-date { width: 106px; }
.merge-count { width: 84px; text-align: right; }
.wrap-name { overflow-wrap: anywhere; white-space: pre-wrap; }
.aliases { display: grid; gap: 6px; min-width: 0; padding: 12px; background: var(--subtle); }
.aliases > .wrap-name { max-height: 100px; overflow-y: auto; }
</style>
