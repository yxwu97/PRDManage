<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { commentCenterApi, type CollaborationGroup, type CollaborationTarget } from '../../api/commentCenter'
import type { CommentTarget } from '../../api/comment'
import { describeError } from '../../composables/useFormFeedback'
import { targetKey, typeLabels } from './presentation'

const props = defineProps<{ id: string; group?: CollaborationGroup; type?: CommentTarget; allowEmpty?: boolean; disabled?: boolean }>()
const model = defineModel<CollaborationTarget | null>({ required: true })
const search = ref('')
const rows = ref<CollaborationTarget[]>([])
const page = ref(1)
const total = ref(0)
const loading = ref(false)
const failure = ref('')
const selectedKey = computed(() => model.value ? targetKey(model.value) : '')
const options = computed(() => model.value && !rows.value.some(row => targetKey(row) === selectedKey.value) ? [model.value, ...rows.value] : rows.value)
let sequence = 0

async function load(more = false) {
  const request = ++sequence
  loading.value = true
  failure.value = ''
  const nextPage = more ? page.value + 1 : 1
  try {
    const result = await commentCenterApi.list({
      objectType: props.group, targetType: props.type, q: search.value.trim() || undefined, pageNum: nextPage, pageSize: 20,
    })
    if (request !== sequence) return
    rows.value = more ? [...rows.value, ...result.items] : result.items
    page.value = nextPage
    total.value = result.total
  } catch (error) {
    if (request === sequence) failure.value = describeError(error)
  } finally {
    if (request === sequence) loading.value = false
  }
}

function choose(event: Event) {
  const key = (event.target as HTMLSelectElement).value
  model.value = options.value.find(row => targetKey(row) === key) ?? null
}

watch([() => props.type, () => props.group], () => {
  rows.value = []
  void load()
}, { immediate: true })
</script>
<template>
  <div class="target-picker">
    <input v-model="search" type="search" maxlength="200" aria-label="搜索关联对象" placeholder="输入名称或编号"
      :disabled="disabled" @input="load()" @keydown.enter.prevent />
    <select :id="id" :value="selectedKey" :disabled="disabled" :aria-busy="loading" @change="choose">
      <option value="">{{ allowEmpty ? '全部对象' : '请选择关联对象' }}</option>
      <option v-for="row in options" :key="targetKey(row)" :value="targetKey(row)">
        {{ row.name }} · {{ typeLabels[row.targetType] }}{{ row.number ? ' · ' + row.number : '' }}
      </option>
    </select>
    <button v-if="failure" class="text-button" type="button" @click="load()">查询失败，点击重试</button>
    <button v-else-if="rows.length < total" class="text-button" type="button" :disabled="loading || disabled" @click="load(true)">加载更多对象</button>
    <span v-else-if="!loading && !options.length" class="muted">没有匹配对象</span>
  </div>
</template>
<style scoped>
.target-picker { display: grid; gap: 6px; }
.target-picker .text-button { justify-self: start; }
</style>
