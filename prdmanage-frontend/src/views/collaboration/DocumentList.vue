<script setup lang="ts">
import { computed, onMounted, ref, useId } from 'vue'
import { useRoute } from 'vue-router'
import type { CommentTarget } from '../../api/comment'
import { commentCenterApi, type CollaborationGroup, type CollaborationTarget } from '../../api/commentCenter'
import { documentApi, type DocumentItem, type DocumentWriteResult } from '../../api/document'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import BusinessResults from '../../components/common/BusinessResults.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import DocumentFileActions from './DocumentFileActions.vue'
import DocumentVersions from './DocumentVersions.vue'
import TargetPicker from './TargetPicker.vue'
import { groupLabels, objectPath, targetFrom, typeLabels } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ target?: CommentTarget; targetId?: string; readOnly?: boolean }>()
const route = useRoute()
const routeTarget = targetFrom(route.query)
const embedded = computed(() => !!props.target && !!props.targetId)
const targetKey = props.target && props.targetId ? props.target + ':' + props.targetId : ''
const initialKey = routeTarget ? routeTarget.type + ':' + routeTarget.id : ''
const { state, query, reset, changeSize } = useListState(targetKey ? 'object-documents:' + targetKey : 'documents:' + initialKey, {
  q: '', categoryItemId: '', objectType: '', targetType: routeTarget?.type ?? '', targetId: routeTarget?.id ?? '',
})
const filters = computed(() => ({
  q: state.filters.q.trim() || undefined,
  categoryItemId: state.filters.categoryItemId || undefined,
  objectType: embedded.value ? undefined : (state.filters.objectType as CollaborationGroup) || undefined,
  targetType: props.target ?? ((state.filters.targetType as CommentTarget) || undefined),
  targetId: props.targetId ?? (state.filters.targetId || undefined),
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, documentApi.list)
const categories = ref<DictionaryItem[]>([])
const optionsError = ref('')
const chosen = ref<CollaborationTarget | null>(null)
const doc = ref<DocumentItem>()
const showing = ref(false)
const pickerId = useId()

async function loadCategories() {
  try {
    optionsError.value = ''
    categories.value = await dictionaryApi.options('DOCUMENT_CATEGORY')
  } catch (error) {
    optionsError.value = describeError(error)
  }
}

onMounted(async () => {
  void loadCategories()
  const type = state.draft.targetType as CommentTarget
  const id = state.draft.targetId
  if (embedded.value || !type || !id) return
  try {
    const result = await commentCenterApi.get(type, id)
    if (state.draft.targetType === type && state.draft.targetId === id) chosen.value = result ?? null
  } catch {
    // The exact ID remains applied to the list until the filter is changed.
  }
})

function select(target: CollaborationTarget | null) {
  chosen.value = target
  state.draft.targetType = target?.targetType ?? ''
  state.draft.targetId = target?.targetId ?? ''
}

async function clear() {
  reset()
  chosen.value = null
  if (!routeTarget) return
  const selected = await commentCenterApi.get(routeTarget.type, routeTarget.id).catch(() => null)
  if (state.draft.targetType === routeTarget.type && state.draft.targetId === routeTarget.id) {
    chosen.value = selected ?? null
  }
}

function link(path: string) {
  return { path, query: { from: route.fullPath, targetType: props.target, targetId: props.targetId } }
}
function history(row: DocumentItem) {
  doc.value = row
  showing.value = true
}
function updated(saved: DocumentWriteResult) {
  if (doc.value?.id === saved.id) doc.value = { ...doc.value, version: saved.version, currentVersion: saved.savedVersion }
  void load()
}
</script>
<template>
  <div v-if="!embedded && session.can('DOCUMENT', 'CREATE')" class="actions page-actions">
    <RouterLink class="button" :to="link('/documents/batch')">批量导入</RouterLink>
    <RouterLink class="button primary" :to="link('/documents/new')">新建文档</RouterLink>
  </div>
  <ListFilters @query="query" @reset="clear">
    <label class="filter-field">关键词
      <input v-model="state.draft.q" type="search" maxlength="200" placeholder="输入名称或描述" />
    </label>
    <label class="filter-field">文档分类
      <select v-model="state.draft.categoryItemId">
        <option value="">全部分类</option>
        <option v-for="category in categories" :key="category.id" :value="category.id">{{ category.label }}</option>
      </select>
      <button v-if="optionsError" class="text-button" type="button" @click="loadCategories">分类加载失败，点击重试</button>
    </label>
    <label v-if="!embedded" class="filter-field">对象类型
      <select v-model="state.draft.objectType" @change="select(null)">
        <option value="">全部类型</option>
        <option v-for="(label, key) in groupLabels" :key="key" :value="key">{{ label }}</option>
      </select>
    </label>
    <div v-if="!embedded" class="filter-field">
      <label :for="pickerId">关联对象</label>
      <TargetPicker :id="pickerId" :model-value="chosen" :group="(state.draft.objectType as CollaborationGroup) || undefined"
        allow-empty @update:model-value="select" />
    </div>
  </ListFilters>
  <BusinessResults title="文档清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @page="state.pageNum = $event" @size="changeSize" @retry="load">
    <template v-if="embedded && !readOnly && session.can('DOCUMENT', 'CREATE')" #actions>
      <RouterLink class="button" :to="link('/documents/batch')">批量导入</RouterLink>
      <RouterLink class="button primary" :to="link('/documents/new')">新建文档</RouterLink>
    </template>
    <table>
      <thead><tr><th class="table-name">文档名称</th><th>文档分类</th><th v-if="!embedded">对象类型</th><th v-if="!embedded" class="table-name">关联对象</th><th>版本</th><th>上传人</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="row in rows" :key="row.id">
          <td class="table-name"><button class="text-button" type="button" @click="history(row)">{{ row.name }}</button></td>
          <td>{{ row.categoryLabel }}</td>
          <td v-if="!embedded">{{ typeLabels[row.targetType] }}</td>
          <td v-if="!embedded" class="table-name">
            <RouterLink class="text-button" :to="{ path: objectPath(row.targetType, row.targetId), query: { tab: 'documents', from: route.fullPath } }">{{ row.targetName }}</RouterLink>
          </td>
          <td class="table-summary">{{ row.currentVersion.versionNo }}</td>
          <td class="table-summary">{{ row.currentVersion.uploaderName }}</td>
          <td>
            <div class="actions">
              <DocumentFileActions :key="row.currentVersion.id" :document-id="row.id" :version="row.currentVersion" />
              <button class="text-button" type="button" @click="history(row)">版本</button>
            </div>
          </td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <DocumentVersions v-if="showing && doc" v-model="showing" :document="doc" :read-only="readOnly" @updated="updated" />
</template>
