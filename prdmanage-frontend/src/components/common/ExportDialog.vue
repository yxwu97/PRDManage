<script setup lang="ts">
import { ref, useId } from 'vue'
import ModalPanel from './ModalPanel.vue'
import { http } from '../../utils/http'
import { downloadBlob } from '../../utils/blob'
import { useFormFeedback } from '../../composables/useFormFeedback'

const props = defineProps<{
  resource: string
  filters: Record<string, unknown>
  sort?: unknown
  pageNum: number
  pageSize: number
}>()
const open = defineModel<boolean>({ required: true })
const formId = useId()
const scope = ref<'FILTERED_ALL' | 'CURRENT_PAGE'>('FILTERED_ALL')
const format = ref<'CSV' | 'XLSX'>('XLSX')
const { pending, failure, submit } = useFormFeedback()

function run() {
  return submit(async () => {
    const { data } = await http.post<Blob>(`/${props.resource}/exports`, {
      filters: props.filters,
      sort: props.sort,
      scope: scope.value,
      format: format.value,
      ...(scope.value === 'CURRENT_PAGE' ? { pageNum: props.pageNum, pageSize: props.pageSize } : {}),
    }, { responseType: 'blob', timeout: 120_000 })
    downloadBlob(data, `${props.resource.split('/').pop()}.${format.value.toLowerCase()}`)
    open.value = false
  })
}
</script>
<template>
  <ModalPanel v-model="open" title="导出清单">
    <form :id="formId" class="form-grid" @submit.prevent="run">
      <label class="form-field">范围
        <select v-model="scope">
          <option value="FILTERED_ALL">当前筛选结果（全部页）</option>
          <option value="CURRENT_PAGE">仅当前页</option>
        </select>
      </label>
      <label class="form-field">格式
        <select v-model="format"><option value="XLSX">Excel</option><option value="CSV">CSV</option></select>
      </label>
      <p v-if="failure" class="inline-error wide" role="alert">{{ failure }}</p>
    </form>
    <template #footer>
      <button class="button" type="button" @click="open = false">取消</button>
      <button class="button primary" :form="formId" :disabled="pending">导出</button>
    </template>
  </ModalPanel>
</template>
