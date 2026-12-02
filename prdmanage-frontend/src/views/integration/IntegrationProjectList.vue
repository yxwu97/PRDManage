<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { integrationApi, type IntegrationProject, type ProjectFilter, type ProjectMergeResult } from '../../api/integration'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { projectSorts, projectStatuses, projectTypes } from './presentation'
import IntegrationProjectInfo from './IntegrationProjectInfo.vue'
import IntegrationProjectMergeDialog from './IntegrationProjectMergeDialog.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const { state, query, reset, changeSize, changeSort } = useListState('integration-projects', {
  q: '', status: '', projectType: '', archive: 'ACTIVE', partnerName: '', province: '', city: '',
})
const filters = computed<ProjectFilter>(() => ({
  q: state.filters.q.trim() || undefined,
  status: (state.filters.status || undefined) as ProjectFilter['status'],
  projectType: (state.filters.projectType || undefined) as ProjectFilter['projectType'],
  archive: state.filters.archive === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE',
  partnerName: state.filters.partnerName.trim() || undefined,
  province: state.filters.province.trim() || undefined,
  city: state.filters.city.trim() || undefined,
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, integrationApi.projects)
const selected = ref<IntegrationProject>()
const drawer = ref(false)
const exportOpen = ref(false)
const checked = ref(new Set<string>())
const mergeIds = ref<string[]>()
const selectable = computed(() => rows.value.filter(row => !row.archived))
const checkedOnPage = computed(() => selectable.value.filter(row => checked.value.has(row.id)).length)
const allChecked = computed(() => selectable.value.length > 0 && checkedOnPage.value === selectable.value.length)
const partlyChecked = computed(() => checkedOnPage.value > 0 && !allChecked.value)
const { notify } = useNotice()

function summary(item: IntegrationProject) { selected.value = item; drawer.value = true }
function link(item: IntegrationProject, edit = false) {
  return { path: '/integration-projects/' + item.id + (edit ? '/edit' : ''), query: { from: route.fullPath } }
}

function checkRow(id: string, value: boolean) {
  if (value) checked.value.add(id)
  else checked.value.delete(id)
}

function checkPage(value: boolean) {
  selectable.value.forEach(row => checkRow(row.id, value))
}

function prepareMerge() {
  if (checked.value.size < 2) {
    notify('请至少选择 2 个未归档集成项目')
  } else if (checked.value.size > 50) {
    notify('单次最多合并 50 个集成项目，请调整选择')
  } else {
    mergeIds.value = [...checked.value]
  }
}

function mergeCompleted(result: ProjectMergeResult) {
  mergeIds.value = undefined
  checked.value.clear()
  notify(`已将 ${result.mergedCount} 个项目合并至 ${result.project.projectNo}，迁移 ${result.migratedPresalesSupports} 条售前支持`)
  void load()
}
</script>

<template>
  <div class="actions page-actions">
    <RouterLink v-if="session.can('INTEGRATION_PROJECT', 'CREATE')" class="button primary"
    :to="{ path: '/integration-projects/new', query: { from: route.fullPath } }">新建集成项目</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">名称 / 编号 / OA客户名<input v-model="state.draft.q" placeholder="输入名称、编号或 OA 客户名" /></label>
    <label class="filter-field">项目类型<BusinessSelect v-model="state.draft.projectType" :choices="projectTypes" placeholder="全部类型" /></label>
    <label class="filter-field">项目状态<BusinessSelect v-model="state.draft.status" :choices="projectStatuses" placeholder="全部状态" /></label>
    <label class="filter-field">合作商<input v-model="state.draft.partnerName" /></label>
    <label class="filter-field">省份<input v-model="state.draft.province" /></label>
    <label class="filter-field">城市<input v-model="state.draft.city" /></label>
    <label class="filter-field">归档状态<BusinessSelect v-model="state.draft.archive" :choices="{ ACTIVE: '未归档', ARCHIVED: '已归档' }" /></label>
  </ListFilters>
  <BusinessResults title="集成项目清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <span v-if="checked.size" class="muted" role="status">已选 {{ checked.size }} 条</span>
      <button v-if="checked.size" class="text-button" type="button" @click="checked.clear()">清空选择</button>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="projectSorts" @update:model-value="changeSort" /></label>
      <button v-if="session.can('INTEGRATION_PROJECT', 'EDIT')" class="button" type="button" @click="prepareMerge">项目合并</button>
      <button v-if="session.can('INTEGRATION_PROJECT', 'EXPORT')" class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table class="integration-projects">
      <thead><tr>
        <th v-if="session.can('INTEGRATION_PROJECT', 'EDIT')" class="project-check"><input type="checkbox" aria-label="选择本页未归档集成项目"
          :disabled="!selectable.length" :checked="allChecked" :indeterminate.prop="partlyChecked"
          @change="checkPage(($event.target as HTMLInputElement).checked)" /></th>
        <th class="project-number">项目编号</th><th class="project-name">项目名称</th>
        <th>客户类型</th><th>项目类型</th><th>合作商</th><th>省市</th><th>负责人</th><th>状态</th>
        <th class="project-date">验收日期</th><th class="project-actions">操作</th>
      </tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td v-if="session.can('INTEGRATION_PROJECT', 'EDIT')" class="project-check" :title="item.archived ? '已归档，恢复后可选择' : undefined">
          <input type="checkbox" :aria-label="`选择集成项目 ${item.projectNo}${item.archived ? '（已归档）' : ''}`"
            :disabled="item.archived" :checked="!item.archived && checked.has(item.id)"
            @change="checkRow(item.id, ($event.target as HTMLInputElement).checked)" />
        </td>
        <td class="mono">{{ item.projectNo }}</td>
        <td><button class="text-button project-name-button" type="button" @click="summary(item)">{{ item.name }}</button></td>
        <td>{{ item.customerTypeLabel }}</td><td>{{ projectTypes[item.projectType] }}</td><td>{{ item.partnerName ?? '—' }}</td>
        <td>{{ [item.province, item.city].filter(Boolean).join(' · ') || '—' }}</td><td>{{ item.managerName ?? '—' }}</td>
        <td><BusinessStatus :status="item.status" :labels="projectStatuses" :archived="item.archived" /></td><td class="table-date">{{ item.acceptedOn ?? '—' }}</td>
        <td><div class="actions"><RouterLink class="text-button" :to="link(item)">详情</RouterLink>
          <RouterLink v-if="!item.archived && session.can('INTEGRATION_PROJECT', 'EDIT')" class="text-button" :to="link(item, true)">编辑</RouterLink></div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <IntegrationProjectMergeDialog v-if="mergeIds" :ids="mergeIds"
    @close="mergeIds = undefined" @completed="mergeCompleted" />
  <DetailsDrawer v-model="drawer" title="集成项目概览">
    <IntegrationProjectInfo v-if="selected" :row="selected" />
    <template v-if="selected" #footer><RouterLink class="button primary" :to="link(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="integration-projects" :filters="{ ...filters }" :sort="state.sort || undefined"
    :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.integration-projects {
  min-width: 1128px;
  table-layout: fixed;
}
.project-check { width: 48px; padding-inline: 8px; text-align: center; }
.project-check input { min-height: 0; margin: 0; accent-color: var(--accent); vertical-align: middle; }
.project-number { width: 128px; }
.project-name { width: 220px; }
.project-date { width: 112px; }
.project-actions { width: 104px; }
.integration-projects td { overflow-wrap: anywhere; }
.project-name-button {
  display: inline-block;
  max-width: 100%;
  white-space: normal;
  text-align: left;
  overflow-wrap: anywhere;
}
</style>

