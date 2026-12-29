<script setup lang="ts">
import { computed, markRaw, ref, watch } from 'vue'
import { documentApi, type DocumentCreate, type BatchResultItem } from '../../api/document'
import type { PrivateFile } from '../../api/file'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import DocumentInput from './DocumentInput.vue'
import DocumentTargetFields from './DocumentTargetFields.vue'
import { newRequestId } from './presentation'
import { documentDescription, uploadDocument, useDocumentForm, validateDocumentFile } from './useDocumentForm'

interface BatchRow {
  requestId: string
  file: File
  name: string
  number: string
  description: string
  uploaded?: PrivateFile
  payload?: DocumentCreate
  status: 'READY' | 'FAILED' | 'UNKNOWN' | 'SUCCESS'
  message: string
}

const { from, fixed, target, categories, loadError, loading, load } = useDocumentForm()
const { pending, failure, submit } = useFormFeedback()
const category = ref('')
const rows = ref<BatchRow[]>([])
const fileError = ref('')
const completed = computed(() => rows.value.filter(row => row.status === 'SUCCESS').length)
const failed = computed(() => rows.value.filter(row => row.status === 'FAILED').length)
const unknown = computed(() => rows.value.some(row => row.status === 'UNKNOWN'))
const labels = { READY: '待导入', FAILED: '失败', UNKNOWN: '结果待确认', SUCCESS: '已导入' }

function addFiles(files: File[]) {
  fileError.value = ''
  if (pending.value || unknown.value) return
  if (rows.value.length + files.length > 50) {
    fileError.value = '每批最多 50 个文件'
    return
  }
  for (const file of files) {
    try {
      validateDocumentFile(file)
      rows.value.push({ requestId: newRequestId(), file: markRaw(file), name: file.name.slice(0, 200),
        number: 'V1', description: '', status: 'READY', message: '' })
    } catch (error) {
      fileError.value = (fileError.value ? fileError.value + '。' : '') + file.name + '：' + describeError(error)
    }
  }
}

function replaceFile(row: BatchRow, files: File[]) {
  const file = files[0]
  if (!file) return
  try {
    validateDocumentFile(file)
    row.file = markRaw(file)
    row.uploaded = undefined
    row.message = ''
  } catch (error) {
    row.message = describeError(error)
  }
}

function editable(row: BatchRow) {
  return !pending.value && row.status !== 'SUCCESS' && row.status !== 'UNKNOWN'
}

function remove(row: BatchRow) {
  if (editable(row)) rows.value = rows.value.filter(item => item.requestId !== row.requestId)
}

async function prepare(row: BatchRow, object: NonNullable<typeof target.value>) {
  if (row.status === 'UNKNOWN') return row.payload
  try {
    if (!row.name.trim() || !row.number.trim()) throw new Error('请填写文档名称和版本号')
    const description = documentDescription(row.description)
    row.uploaded ??= await uploadDocument(row.file)
    row.payload = { clientRequestId: row.requestId, name: row.name.trim(), versionNo: row.number.trim(),
      targetType: object.targetType, targetId: object.targetId, categoryItemId: category.value,
      fileId: row.uploaded.fileId, description }
    return row.payload
  } catch (error) {
    row.status = 'FAILED'
    row.message = describeError(error)
  }
}

function applyResult(row: BatchRow, result: BatchResultItem) {
  row.status = result.status
  row.message = result.error?.message ?? ''
  if (result.error?.errorCode === 'INVALID_FILE_BINDING') row.uploaded = undefined
}

async function save() {
  await submit(async () => {
    const object = target.value
    if (!object || object.readOnly || !category.value) throw new Error('请选择可新建文档的关联对象和文档分类')
    const attempted: BatchRow[] = []
    const payloads: DocumentCreate[] = []
    for (const row of rows.value) {
      if (row.status === 'SUCCESS') continue
      const payload = await prepare(row, object)
      if (payload) {
        attempted.push(row)
        payloads.push(payload)
      }
    }
    if (!payloads.length) return
    if (new TextEncoder().encode(JSON.stringify({ items: payloads })).length > 4 * 1024 * 1024) {
      throw new Error('批量请求超过 4 MiB，请缩短版本说明后重试')
    }
    for (const row of attempted) row.status = 'UNKNOWN'
    let items: BatchResultItem[]
    try {
      ({ items } = await documentApi.batch(payloads))
    } catch (error) {
      if (error instanceof ApiError && (error.status === 413 || error.status === 422)) {
        for (const row of attempted) row.status = 'FAILED'
      }
      throw error
    }
    const results = new Map(items.map(result => [result.clientRequestId, result]))
    for (const row of attempted) {
      const result = results.get(row.requestId)
      if (result) applyResult(row, result)
    }
  })
}

watch([target, category], () => { fileError.value = '' })
</script>
<template>
  <RouterLink class="back-link" :to="from">← 返回来源</RouterLink>
  <section class="surface edit-surface batch-surface">
    <h2>导入文档</h2>
    <p class="form-context muted">每个文件保存为一份文档，每批最多 50 项。</p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form @submit.prevent="save">
        <div class="form-grid">
          <DocumentTargetFields v-model="target" :fixed="!!fixed" :disabled="pending || unknown" />
          <FormField label="文档分类" required v-slot="{ id }">
            <select :id="id" v-model="category" :disabled="pending || unknown" required>
              <option value="">请选择分类</option>
              <option v-for="option in categories" :key="option.id" :value="option.id">{{ option.label }}</option>
            </select>
          </FormField>
          <FormField label="导入文件" required :error="fileError" v-slot="{ id }">
            <DocumentInput :id="id" multiple :disabled="pending || unknown" @files="addFiles" />
          </FormField>
        </div>
        <div v-if="rows.length" class="table-scroll batch-rows">
          <table>
            <thead><tr><th class="batch-filename">文件</th><th class="table-name">文档名称</th><th>版本号</th><th>版本说明</th><th>导入结果</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="row in rows" :key="row.requestId">
                <td class="batch-filename">{{ row.file.name }}</td>
                <td class="table-name"><input v-model="row.name" aria-label="文档名称" maxlength="200" :disabled="!editable(row)" /></td>
                <td><input v-model="row.number" aria-label="版本号" maxlength="64" :disabled="!editable(row)" /></td>
                <td><textarea v-model="row.description" aria-label="版本说明" rows="2" :disabled="!editable(row)" /></td>
                <td>
                  <span :class="{ 'field-error': row.status === 'FAILED' }">{{ labels[row.status] }}</span>
                  <span v-if="row.message" class="inline-error batch-message">{{ row.message }}</span>
                </td>
                <td v-if="editable(row)">
                  <label v-if="row.status === 'FAILED'" class="text-button replace-file">替换文件
                    <input type="file" aria-label="替换文件" @change="replaceFile(row, Array.from(($event.target as HTMLInputElement).files ?? []))" />
                  </label>
                  <button class="text-button danger" type="button" @click="remove(row)">移除</button>
                </td>
                <td v-else>—</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="target?.readOnly" class="inline-error">
          {{ target.targetType === 'ISSUE' || target.targetType === 'PRESALES_SUPPORT' ? 'OA 同步数据仅可查看' : '此对象已归档，仅可查看文档。' }}
        </p>
        <p v-if="failure" role="alert" class="inline-error">{{ failure }}</p>
        <p v-if="unknown" class="muted" role="status">提交结果待确认。重试会沿用原请求编号。</p>
        <div class="form-actions">
          <span v-if="completed || failed" class="batch-count" role="status">已导入 {{ completed }} 项，失败 {{ failed }} 项</span>
          <RouterLink v-if="!pending" class="button" :to="from">{{ completed ? '返回文档清单' : '取消' }}</RouterLink>
          <button class="button primary" type="submit" :disabled="pending || !rows.length || completed === rows.length || target?.readOnly">
            {{ pending ? '导入中…' : failed || unknown ? '重试未完成项' : '开始导入' }}
          </button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.batch-surface { max-width: 1180px; }
.batch-rows { margin-block: 18px; }
.batch-rows input, .batch-rows textarea { width: 100%; min-width: 100px; }
.batch-filename { width: 200px; min-width: 120px; max-width: 200px; overflow-wrap: anywhere; }
.batch-message { display: block; min-width: 100px; }
.batch-count { margin-right: auto; align-self: center; }
.replace-file { cursor: pointer; display: block; position: relative; margin-bottom: 8px; white-space: nowrap; }
.replace-file input { opacity: 0; position: absolute; inset: 0; min-width: 0; cursor: pointer; }
.replace-file:focus-within { outline: 2px solid var(--accent); }
</style>
