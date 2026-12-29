<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { monthlyReview, type AdjustmentChoice, type Indicator } from '../../api/monthlyReview'
import { performanceAdjustmentApi } from '../../api/performanceAdjustment'
import { compactAdjustmentMonth } from './presentation'
import { describeError } from '../../composables/useFormFeedback'

const props = defineProps<{ id: string; month: string; indicator?: Indicator; creating?: boolean; archive?: boolean }>()
const selection = defineModel<AdjustmentChoice>()
const rows = shallowRef<AdjustmentChoice[]>([])
const query = ref('')
const page = ref(0)
const total = ref(0)
const busy = ref(false)
const failure = ref('')
let pending: AbortController | undefined
const options = computed(() => {
  const selected = selection.value
  if (selected && !query.value && !rows.value.some(row => row.userId === selected.userId)) return [selected, ...rows.value]
  return rows.value
})

function clear() {
  pending?.abort()
  busy.value = false
  rows.value = []
  total.value = page.value = 0
  query.value = failure.value = ''
}

async function search(term: string, more = false) {
  if (!more) clear()
  query.value = term.trim()
  if (query.value.length > 120) {
    failure.value = '请输入 120 个字符以内的姓名或工号'
    return
  }
  const { signal } = pending = new AbortController()
  busy.value = true
  try {
    const params = { q: query.value || undefined, pageNum: page.value + 1, pageSize: 20 }
    const data = props.archive
      ? await performanceAdjustmentApi.people({ ...params, assessmentMonth: compactAdjustmentMonth(props.month) }, signal)
      : await monthlyReview.adjustmentPeople(props.month, { ...params, indicator: props.indicator }, signal)
    if (signal.aborted) return
    page.value = data.pageNum
    total.value = data.total
    rows.value = [...rows.value, ...data.items]
  } catch (e) {
    if (!signal.aborted) failure.value = describeError(e)
  } finally { if (!signal.aborted) busy.value = false }
}

function allowed(person: AdjustmentChoice) {
  if (!props.creating) return true
  return !!props.indicator && !!person.actions?.[props.indicator]?.includes('ADD')
}
watch([() => props.month, () => props.indicator, () => props.archive], clear, { flush: 'sync' })
onScopeDispose(clear)
</script>

<template>
  <ElSelect :id="id" :model-value="selection?.userId ?? ''" clearable filterable remote :remote-method="search"
    :teleported="!creating" :loading="busy && !page" placeholder="搜索姓名或工号" :no-data-text="failure || '没有匹配的员工'"
    @visible-change="visible => visible && !busy && !page && !query && !failure && search('')"
    @update:model-value="value => selection = options.find(row => row.userId === value)">
    <template #label>{{ selection?.displayName }} · {{ selection?.userNo }}</template>
    <ElOption v-for="person in options" :key="person.userId" :value="person.userId" :disabled="!allowed(person)"
      :label="person.displayName + ' · ' + person.userNo + (allowed(person) ? '' : ' · ' + (person.disabledReason || '不可新增'))" />
    <template v-if="rows.length < total" #footer>
      <button class="text-button" type="button" :disabled="busy" @click="search(query, true)">加载更多员工</button>
      <span v-if="failure" role="alert">{{ failure }}</span>
    </template>
  </ElSelect>
</template>
