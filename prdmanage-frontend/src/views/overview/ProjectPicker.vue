<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { overviewApi, type ProjectFilter, type ProjectOption } from '../../api/overview'
import ListPager from '../../components/common/ListPager.vue'
import { alertLabels } from './navigation'

defineProps<{ project?: ProjectFilter; projectName?: string }>()
const emit = defineEmits<{ select: [ProjectOption | null]; forbidden: [] }>()
const open = ref(false)
const loading = ref(false)
const items = ref<ProjectOption[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)
const query = ref('')
const failure = ref('')
let generation = 0

async function load() {
  const request = ++generation
  failure.value = ''
  loading.value = true
  try {
    const result = await overviewApi.projects({ q: query.value, pageNum: page.value, pageSize: pageSize.value })
    if (request !== generation) return
    total.value = result.total
    const last = Math.max(1, Math.ceil(result.total / pageSize.value))
    if (page.value > last) {
      page.value = last
      return
    }
    items.value = result.items
  } catch (error) {
    if (request !== generation) return
    if (error && typeof error === 'object' && 'status' in error && error.status === 403) emit('forbidden')
    else failure.value = '项目查询失败'
  } finally {
    if (request === generation) loading.value = false
  }
}

watch([open, page, pageSize, query], ([visible]) => {
  if (visible) void load()
  else {
    generation++
    loading.value = false
  }
})
onScopeDispose(() => { generation++ })
function changeSize(size: number) {
  pageSize.value = size
  page.value = 1
}
function select(item: ProjectOption | null) {
  open.value = false
  emit('select', item)
}
</script>

<template>
  <div class="project-picker" @keydown.esc="open = false">
    <button type="button" class="button" :aria-expanded="open" @click="open = !open">
      {{ projectName || (project ? '当前' + alertLabels[project.projectType] : '全部可见项目') }} ▾
    </button>
    <section v-if="open" class="surface picker-popup" aria-label="驾驶舱项目选择">
      <input v-model.trim="query" aria-label="搜索项目" placeholder="项目名称或编号" maxlength="120" @input="page = 1">
      <button type="button" class="text-button" @click="select(null)">全部可见项目</button>
      <p v-if="loading" role="status">正在加载…</p>
      <button v-else-if="failure" type="button" class="button" @click="load">{{ failure }}，重试</button>
      <p v-else-if="!items.length" role="status">没有符合条件的项目</p>
      <div v-else class="picker-results">
        <button v-for="item in items" :key="item.projectKey.targetType + item.projectKey.targetId" type="button" class="picker-item"
          :aria-pressed="item.projectKey.targetType === project?.projectType && item.projectKey.targetId === project?.projectId"
          @click="select(item)"><strong>{{ item.name }}</strong><small>{{ alertLabels[item.projectKey.targetType] }} · {{ item.code }}</small></button>
      </div>
      <ListPager class="picker-pages" :total="total" :page-num="page" :page-size="pageSize" :disabled="loading"
        @page="page = $event" @size="changeSize" />
    </section>
  </div>
</template>

<style scoped>
.project-picker { position: relative; min-width: 0; max-width: min(360px, 100%); }
.project-picker > .button { max-width: 100%; white-space: normal; overflow-wrap: anywhere; text-align: start; }
.picker-popup {
  position: absolute; z-index: 3; top: calc(100% + 6px); right: 0;
  width: min(490px, calc(100vw - 96px)); padding: 12px;
  display: grid; grid-template-columns: minmax(0, 1fr); gap: 7px; box-shadow: 0 4px 18px #0002;
}
.picker-results { max-height: min(320px, 45dvh); overflow: auto; }
.picker-item {
  display: flex; justify-content: space-between; align-items: center; gap: 10px; width: 100%; padding: 7px 5px;
  text-align: left; overflow-wrap: anywhere; color: var(--text); border: 0; background: transparent; cursor: pointer;
}
.picker-item:hover { background: var(--hover); }
.picker-item small { color: var(--muted); }
.picker-pages { width: 100%; padding: 8px 0 0; }
@media (max-width: 720px) {
  .picker-popup { position: fixed; top: auto; right: 12px; width: min(490px, calc(100vw - 24px)); margin-top: 6px; }
  .picker-pages :deep(.list-pager-pages) { flex-basis: 100%; }
}
</style>
