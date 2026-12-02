<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { deliveryApi, type DeliveryQuery, type DeliveryTask } from '../../api/delivery'
import { allPages } from '../../api/rd'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { idFrom, listSorts } from '../rd/presentation'
import { deliveryTaskStatuses } from './presentation'
import DeliveryTaskInfo from './DeliveryTaskInfo.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ projectId?: string; writable?: boolean }>()
const route = useRoute()
const initial = {
  q: '', projectId: props.projectId || idFrom(route.query.projectId) || '',
  ownerId: idFrom(route.query.ownerId) || '',
  status: typeof route.query.status === 'string' && Object.hasOwn(deliveryTaskStatuses, route.query.status) ? route.query.status : '',
  plannedEndBefore: typeof route.query.plannedEndBefore === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(route.query.plannedEndBefore)
    ? route.query.plannedEndBefore : '',
}
const cacheKey = (props.projectId ? 'project-delivery-tasks:' : 'delivery-tasks:') + [initial.projectId, initial.ownerId, initial.status, initial.plannedEndBefore].join('|')
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, initial)
const filters = computed<DeliveryQuery>(() => ({
  q: state.filters.q.trim() || undefined,
  projectId: !props.projectId && state.filters.projectId ? state.filters.projectId : undefined,
  ownerId: state.filters.ownerId || undefined,
  status: (state.filters.status || undefined) as DeliveryQuery['status'],
  plannedEndBefore: state.filters.plannedEndBefore || undefined,
}))
const results = useBusinessList(state, filters, params => deliveryApi.list(params, props.projectId))
const projects = ref<{ id: string; name: string }[]>([])
const open = ref(false)
const selected = ref<DeliveryTask>()
onMounted(async () => {
  if (!props.projectId) projects.value = await allPages(deliveryApi.projects).catch(() => [])
})
function show(task: DeliveryTask) {
  selected.value = task
  open.value = true
}
function link(task: DeliveryTask) {
  return { path: '/integration-tasks/' + task.id, query: { from: route.fullPath } }
}
</script>

<template>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">名称或编号<input v-model="state.draft.q" placeholder="搜索交付任务" /></label>
    <label v-if="!projectId" class="filter-field">集成项目
      <select v-model="state.draft.projectId">
        <option value="">全部集成项目</option>
        <option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }}</option>
      </select>
    </label>
    <div class="filter-field"><label for="delivery-owner">责任人</label>
      <PersonSelect id="delivery-owner" :model-value="state.draft.ownerId || null" @update:model-value="state.draft.ownerId = $event || ''" />
    </div>
    <label class="filter-field">任务状态<BusinessSelect v-model="state.draft.status" :choices="deliveryTaskStatuses" placeholder="全部状态" /></label>
    <label class="filter-field">预计完成早于<input v-model="state.draft.plannedEndBefore" type="date" /></label>
  </ListFilters>
  <BusinessResults title="交付任务清单" :total="results.total.value" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="results.loading.value" :failure="results.failure.value" @retry="results.load"
    @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="listSorts" @update:model-value="changeSort" /></label>
      <RouterLink v-if="projectId && writable && session.can('INTEGRATION_TASK', 'CREATE')" class="button primary"
        :to="{ path: '/integration-tasks/new', query: { projectId, from: route.fullPath } }">新建交付任务</RouterLink>
    </template>
    <table>
      <thead><tr><th>任务编号</th><th class="table-name">任务名称</th><th v-if="!projectId" class="table-name">集成项目</th>
        <th>责任人</th><th>状态</th><th>预计完成</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="task in results.rows.value" :key="task.id">
          <td class="mono">{{ task.taskNo }}</td>
          <td class="table-name"><button type="button" class="text-button" @click="show(task)">{{ task.name }}</button></td>
          <td v-if="!projectId" class="table-name">{{ task.projectName || '—' }}</td>
          <td class="table-summary">{{ task.ownerName || '—' }}</td>
          <td><BusinessStatus :status="task.status" :labels="deliveryTaskStatuses" :archived="task.archived" /></td>
          <td class="table-date" :class="{ required: task.overdue }">{{ task.plannedEndDate || '—' }}</td>
          <td><RouterLink class="text-button" :to="link(task)">详情</RouterLink></td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="open" title="交付任务摘要">
    <DeliveryTaskInfo v-if="selected" :task="selected" />
    <template v-if="selected" #footer>
      <RouterLink class="button primary" :to="link(selected)">查看详情</RouterLink>
    </template>
  </DetailsDrawer>
</template>
