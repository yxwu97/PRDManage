<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { integrationApi, type IntegrationProject, type ProjectFilter } from '../../api/integration'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { projectSorts, projectStatuses, projectTypes } from './presentation'
import IntegrationProjectInfo from './IntegrationProjectInfo.vue'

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
function summary(item: IntegrationProject) { selected.value = item; drawer.value = true }
function link(item: IntegrationProject, edit = false) {
  return { path: '/integration-projects/' + item.id + (edit ? '/edit' : ''), query: { from: route.fullPath } }
}
</script>

<template>
  <div class="actions page-actions">
    <RouterLink class="button primary"
    :to="{ path: '/integration-projects/new', query: { from: route.fullPath } }">新建集成项目</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">项目名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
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
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="projectSorts" @update:model-value="changeSort" /></label>
      <button class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table class="integration-projects">
      <thead><tr>
        <th class="project-number">项目编号</th><th class="project-name">项目名称</th>
        <th>客户类型</th><th>项目类型</th><th>合作商</th><th>省市</th><th>负责人</th><th>状态</th>
        <th class="project-date">验收日期</th><th class="project-actions">操作</th>
      </tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td class="mono">{{ item.projectNo }}</td>
        <td><button class="text-button project-name-button" type="button" @click="summary(item)">{{ item.name }}</button></td>
        <td>{{ item.customerTypeLabel }}</td><td>{{ projectTypes[item.projectType] }}</td><td>{{ item.partnerName ?? '—' }}</td>
        <td>{{ [item.province, item.city].filter(Boolean).join(' · ') || '—' }}</td><td>{{ item.managerName ?? '—' }}</td>
        <td><BusinessStatus :status="item.status" :labels="projectStatuses" :archived="item.archived" /></td><td class="table-date">{{ item.acceptedOn ?? '—' }}</td>
        <td><div class="actions"><RouterLink class="text-button" :to="link(item)">详情</RouterLink>
          <RouterLink v-if="!item.archived" class="text-button" :to="link(item, true)">编辑</RouterLink></div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="drawer" title="集成项目概览">
    <IntegrationProjectInfo v-if="selected" :row="selected" />
    <template v-if="selected" #footer><RouterLink class="button primary" :to="link(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="integration-projects" :filters="{ ...filters }" :sort="state.sort || undefined"
    :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
<style scoped>
.integration-projects {
  min-width: 1080px;
  table-layout: fixed;
}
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

