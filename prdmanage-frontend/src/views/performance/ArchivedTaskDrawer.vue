<script setup lang="ts">
import { onUnmounted } from 'vue'
import { computed, reactive } from 'vue'
import { performanceApi, performanceTaskMetrics, type PerformanceTaskMetric, type PerformanceTaskRow } from '../../api/performance'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import BusinessResults from '../../components/common/BusinessResults.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { taskStatuses } from '../rd/presentation'

const trigger = document.activeElement
onUnmounted(() => {
  if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
})
const props = defineProps<{ person: PerformanceTaskRow; month: string; metric: PerformanceTaskMetric }>()
const emit = defineEmits<{ close: [] }>()
const state = reactive({ pageNum: 1, pageSize: 10, sort: '' })
const filter = computed(() => ({ month: props.month, metric: props.metric }))
const { rows, loading, total, failure, load } = useBusinessList(state, filter,
  params => performanceApi.archivedTasks(props.person.userId, params))
</script>
<template>
  <DetailsDrawer :model-value="true" class="archive" :title="person.displayName + ' · 研发任务 · 历史只读'" @update:model-value="emit('close')">
    <BusinessResults :title="month + ' · ' + performanceTaskMetrics[metric].label" :total="total" :loading="loading"
      :failure="failure" :page-num="state.pageNum" :page-size="state.pageSize" @retry="load"
      @page="state.pageNum=$event" @size="state.pageSize=$event; state.pageNum=1">
      <table class="list-table">
        <thead><tr><th>编号</th><th>任务名称</th><th>状态</th><th>计划完成</th><th>实际完成</th><th>逾期天数</th></tr></thead>
        <tbody><tr v-for="item in rows" :key="item.taskId">
          <td>{{ item.taskCode }}</td><td>{{ item.title }}</td><td>{{ taskStatuses[item.status] ?? item.status }}</td>
          <td>{{ item.plannedOn ?? '—' }}</td><td>{{ item.completedOn ?? '—' }}</td><td>{{ item.overdueDays }}</td>
        </tr></tbody>
      </table>
    </BusinessResults>
  </DetailsDrawer>
</template>
<style scoped>
.archive { width: min(960px,95vw); }
.archive :deep(.panel-heading h2) { max-width: 90%; overflow-wrap:anywhere; white-space:normal; }
td { max-width: 240px; overflow-wrap:anywhere; white-space:normal; }
</style>
