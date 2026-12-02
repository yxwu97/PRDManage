<script setup lang="ts">
import { computed, ref, watchEffect } from 'vue'
import { useRoute } from 'vue-router'
import { projectApi, type Project, type ProjectQuery } from '../../api/rd'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import ListFilters from '../../components/common/ListFilters.vue'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import ProjectActions from './ProjectActions.vue'
import RdProjectDrawer from './RdProjectDrawer.vue'
import RdProjectImportDialog from './RdProjectImportDialog.vue'
import { developmentTypes, idFrom, listSorts, projectSizes, projectStatuses, projectTaskMetrics, projectTaskQuery,
  projectTypes, type ProjectTaskMetric } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const parentId = idFrom(route.query.parentId)
const tree = route.query.tree === 'true' || !!parentId
const cacheKey = tree ? 'rd-projects-tree-' + (parentId ?? 'root') : 'rd-projects'
const { state, query, reset, changeSize, changeSort } = useListState(cacheKey, {
  q: typeof route.query.q === 'string' ? route.query.q : '',
  projectType: typeof route.query.projectType === 'string' && route.query.projectType in projectTypes ? route.query.projectType : '',
  status: typeof route.query.status === 'string' && route.query.status in projectStatuses ? route.query.status : '',
  archive: route.query.archive === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE',
})
const filters = computed<ProjectQuery>(() => ({
  q: state.filters.q.trim() || undefined,
  projectType: (state.filters.projectType || undefined) as ProjectQuery['projectType'],
  status: (state.filters.status || undefined) as ProjectQuery['status'],
  archive: state.filters.archive === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE',
  tree, parentId,
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, projectApi.list)
const selectedProjectId = ref<string | null>(null)
const taskMetrics = projectTaskMetrics.slice(0, 4)
const canViewTasks = computed(() => session.can('RD_TASK', 'VIEW'))
const parent = ref<Project>()
const drawerOpen = ref(false)
const exportOpen = ref(false)
const personDrawerOpen = ref(false)
const selectedPersonId = ref<string | null>(null)
watchEffect(async () => {
  if (parentId) parent.value = await projectApi.get(parentId).catch(() => undefined)
})

function openSummary(row: Project) {
  selectedProjectId.value = row.id
  drawerOpen.value = true
}
function openPerson(id: string) {
  selectedPersonId.value = id
  personDrawerOpen.value = true
}
function projectLink(id: string, edit = false) {
  return { path: `/rd-projects/${id}${edit ? '/edit' : ''}`, query: { from: route.fullPath } }
}
function projectTasksLink(row: Project, metric: ProjectTaskMetric) {
  return { path: `/rd-projects/${row.id}`, query: { ...projectTaskQuery(metric), from: route.fullPath } }
}
function children(id?: string | null) {
  return { path: '/rd-projects', query: { tree: 'true', parentId: id || undefined } }
}
</script>

<template>
  <div class="actions page-actions">
    <RdProjectImportDialog v-if="session.user?.systemAdmin === true" @finished="load" />
    <RouterLink v-if="session.can('RD_PROJECT', 'CREATE')" class="button primary" :to="{ path: '/rd-projects/new', query: { parentId, from: route.fullPath } }">新建研发项目</RouterLink>
  </div>
  <div class="actions tree-navigation">
    <RouterLink class="button" :class="{ active: !tree }" to="/rd-projects">全部项目</RouterLink>
    <RouterLink class="button" :class="{ active: tree }" :to="children()">按层级查看</RouterLink>
    <RouterLink v-if="parentId" class="text-button" :to="children(parent?.parentId)">返回上一级</RouterLink>
    <span v-if="parentId">{{ parent?.name ?? '当前项目' }} / 子级项目</span>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">项目名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
    <label class="filter-field">项目类型<BusinessSelect v-model="state.draft.projectType" :choices="projectTypes" placeholder="全部类型" /></label>
    <label class="filter-field">项目状态<BusinessSelect v-model="state.draft.status" :choices="projectStatuses" placeholder="全部状态" /></label>
    <label class="filter-field">归档<BusinessSelect v-model="state.draft.archive" :choices="{ ACTIVE: '未归档', ARCHIVED: '已归档' }" /></label>
  </ListFilters>
  <BusinessResults title="研发项目清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="listSorts" @update:model-value="changeSort" /></label>
      <button v-if="session.can('RD_PROJECT', 'EXPORT')" class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr><th>项目编号</th><th class="table-name">项目名称</th><th>项目类型</th><th>需求类型</th>
        <th class="table-name manager-name">项目负责人</th><th>状态</th><th>规模</th>
        <th v-for="metric in taskMetrics" :key="metric.key" scope="col" class="task-count">{{ metric.label }}</th>
        <th>预计完成</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="row in rows" :key="row.id">
          <td class="mono">{{ row.projectNo }}</td>
          <td class="table-name"><button class="text-button" type="button" @click="openSummary(row)">{{ row.name }}</button></td>
          <td>{{ projectTypes[row.projectType] }}</td><td>{{ developmentTypes[row.developmentType] }}</td>
          <td class="table-name manager-name">
            <button v-if="row.managerId && row.managerName" class="text-button" type="button" @click="openPerson(row.managerId)">{{ row.managerName }}</button>
            <span v-else>—</span>
          </td>
          <td><BusinessStatus :status="row.status" :labels="projectStatuses" :archived="row.archived" /></td>
          <td>{{ projectSizes[row.projectSize] }}</td>
          <td v-for="metric in taskMetrics" :key="metric.key" class="task-count mono">
            <RouterLink v-if="canViewTasks && row[metric.key] > 0" class="text-button mono"
              :class="{ overdue: metric.key === 'overdueCount' }" :to="projectTasksLink(row, metric)"
              :aria-label="`${metric.label} ${row[metric.key]} 条`">{{ row[metric.key] }}</RouterLink>
            <template v-else>{{ row[metric.key] }}</template>
          </td>
          <td class="table-date">{{ row.plannedEndDate || '—' }}</td>
          <td><div class="actions row-actions">
            <RouterLink class="text-button" :to="projectLink(row.id)">详情</RouterLink>
            <RouterLink v-if="row.hasChildren" class="text-button" :to="children(row.id)">查看子级</RouterLink>
            <RouterLink v-if="!row.archived && row.status !== 'CLOSED' && session.can('RD_PROJECT', 'EDIT')" class="text-button" :to="projectLink(row.id, true)">编辑</RouterLink>
            <ProjectActions v-if="!row.archived && session.can('RD_PROJECT', 'DELETE')" :project="row" delete-only @removed="load" />
          </div></td>
        </tr>
      </tbody>
    </table>
  </BusinessResults>
  <RdProjectDrawer v-model="drawerOpen" :project-id="selectedProjectId" :from="route.fullPath" @changed="load" @removed="load" />
  <PersonDetailDrawer v-model="personDrawerOpen" :user-id="selectedPersonId" :from="route.fullPath" />
  <ExportDialog v-model="exportOpen" resource="rd-projects" :filters="{ ...filters }"
    :sort="state.sort || undefined" :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.tree-navigation { margin-bottom: 16px; }
.tree-navigation span { color: var(--muted); }
.manager-name { width: 140px; min-width: 104px; max-width: 160px; }
.task-count { width: 96px; min-width: 96px; text-align: right; white-space: nowrap; }
.task-count .overdue { color: var(--danger); }
.row-actions { flex-wrap: nowrap; }
</style>
