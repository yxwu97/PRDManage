<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { packageApi, type Project, type TaskPackage, type TaskPackageQuery } from '../../api/rd'
import BusinessResults from '../../components/common/BusinessResults.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import type { EntityId } from '../../utils/decimalString'
import RdProjectSelect from './RdProjectSelect.vue'
import { idFrom, packageDeleteMessage } from './presentation'

const props = defineProps<{ projects: Project[]; refreshKey: number }>()
const emit = defineEmits<{ select: [TaskPackage]; selectProject: [EntityId] }>()
const route = useRoute()
const session = useSessionStore()
const { notify } = useNotice()
const initialProject = idFrom(route.query.projectId) ?? ''
const { state, query, reset, changeSize } = useListState(`rd-global-packages:${initialProject}`, { q: '', projectId: initialProject })
const filters = computed<TaskPackageQuery>(() => ({
  q: state.filters.q.trim() || undefined,
  projectId: state.filters.projectId || undefined,
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, packageApi.listAll)
const selected = ref<TaskPackage>()
const deleteOpen = ref(false)
const removeFeedback = useFormFeedback()
watch(() => props.refreshKey, load)

function canEdit(row: TaskPackage) {
  return !row.archived && session.can('RD_PROJECT', 'VIEW') && session.can('RD_PROJECT', 'EDIT')
    && props.projects.find(project => project.id === row.projectId)?.status !== 'CLOSED'
}

function editPackage(row: TaskPackage) {
  return { path: `/rd-projects/${row.projectId}`, query: { tab: 'tasks', editPackageId: row.id, from: route.fullPath } }
}

function viewTasks(row: TaskPackage) {
  return { path: '/tasks', query: { view: 'tasks', projectId: row.projectId, packageId: row.id, mine: 'false', from: route.fullPath } }
}

function viewGantt(row: TaskPackage) {
  return { path: '/tasks', query: { view: 'gantt', ganttMode: 'PACKAGE', projectId: row.projectId, packageId: row.id } }
}

function confirmDelete(row: TaskPackage) {
  selected.value = row
  removeFeedback.failure.value = ''
  deleteOpen.value = true
}

function removePackage() {
  const row = selected.value
  if (!row) return
  return removeFeedback.submit(async () => {
    await packageApi.remove(row.projectId, row.id, row.version)
    deleteOpen.value = false
    notify('任务包已删除')
    await load()
  })
}
</script>

<template>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">任务包名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
    <div class="filter-field"><label for="package-project">研发项目</label>
      <RdProjectSelect id="package-project" v-model="state.draft.projectId" :projects="projects" />
    </div>
  </ListFilters>
  <BusinessResults title="研发任务包清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <table>
      <thead><tr>
        <th>任务包编号</th><th class="table-name">名称</th><th class="table-name">研发项目</th>
        <th class="table-summary">下达人</th><th>截止日期</th>
        <th>任务数</th><th>已完成任务</th><th>未完成任务</th><th>操作</th>
      </tr></thead>
      <tbody><tr v-for="row in rows" :key="row.id">
        <td class="mono">{{ row.packageNo }}</td>
        <td class="table-name"><button class="text-button" type="button" @click="emit('select', row)">{{ row.name }}</button></td>
        <td class="table-name">
          <button v-if="row.projectName" class="text-button" type="button" @click="emit('selectProject', row.projectId)">{{ row.projectName }}</button>
          <span v-else>—</span>
        </td>
        <td class="table-summary">{{ row.issuedByName || '—' }}</td>
        <td class="table-date">{{ row.dueDate || '—' }}</td>
        <td class="mono">{{ row.taskCount }}</td><td class="mono">{{ row.completedCount }}</td><td class="mono">{{ row.uncompletedCount }}</td>
        <td><div class="actions package-row-actions">
          <RouterLink class="text-button" :to="viewTasks(row)">查看任务</RouterLink>
          <RouterLink class="text-button" :to="viewGantt(row)">甘特图</RouterLink>
          <RouterLink v-if="canEdit(row)" class="text-button" :to="editPackage(row)">编辑</RouterLink>
          <button v-if="!row.archived && session.can('RD_PROJECT', 'DELETE')" class="text-button danger"
            type="button" @click="confirmDelete(row)">删除</button>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <ModalPanel v-model="deleteOpen" title="删除任务包" :dismissible="!removeFeedback.pending.value">
    <p v-if="selected" class="deletion-text">{{ packageDeleteMessage(selected.name, selected.taskCount) }}</p>
    <p v-if="removeFeedback.failure.value" class="inline-error" role="alert">{{ removeFeedback.failure.value }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="removeFeedback.pending.value" @click="deleteOpen = false">取消</button>
      <button class="button" type="button" :disabled="removeFeedback.pending.value" @click="removePackage">删除</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.package-row-actions { flex-wrap: nowrap; }
.deletion-text { overflow-wrap: anywhere; }
</style>
