<script setup lang="ts">
import { computed, reactive } from 'vue'
import { performanceApi, performanceMetrics, type PerformanceMetric, type PerformanceRow } from '../../api/performance'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { issueStatuses } from '../issue/presentation'

import { useSessionStore } from '../../stores/session'

const session = useSessionStore()
const props = defineProps<{
  person: Pick<PerformanceRow, 'userId' | 'displayName'>; metric: PerformanceMetric; month: string; from: string
}>()
const open = defineModel<boolean>({ required: true })
const page = reactive({ pageNum: 1, pageSize: 10, sort: '' })
const filters = computed(() => ({ month: props.month, metric: props.metric }))
const { rows, total, loading, failure, load } = useBusinessList(page, filters,
  params => performanceApi.issues(props.person.userId, params))

function changeSize(size: number) {
  page.pageSize = size
  page.pageNum = 1
}
</script>

<template>
  <DetailsDrawer v-model="open" :title="performanceMetrics[metric].label + ' · 工单清单'">
    <p class="muted performance-context">{{ person.displayName ? person.displayName + ' · ' : '' }}{{ month }}</p>
    <LoadFeedback :loading="loading" :failure="failure" :empty="total === 0" @retry="load">
      <div class="table-scroll">
        <table class="list-table performance-drawer-table">
          <thead>
            <tr>
              <th scope="col" class="table-title">工单</th><th scope="col" class="table-status">状态</th>
              <th scope="col" class="table-date">申请日期</th><th scope="col" class="table-date">预计完成日期</th>
              <th scope="col" class="table-date">实际完成日期</th><th scope="col" class="table-days">逾期天数</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in rows" :key="item.id">
              <td class="table-title">
                <span v-if="session.user?.legacyLastMonth">{{ item.title }}</span><RouterLink v-else class="text-button" :to="{ name: 'issue-detail', params: { id: item.id }, query: { from } }">{{ item.title }}</RouterLink>
                <small class="muted">{{ item.issueNo }}</small>
              </td>
              <td><BusinessStatus :status="item.status" :labels="issueStatuses" /></td>
              <td class="table-date">{{ item.proposedOn }}</td>
              <td class="table-date">{{ item.expectedCompletionDate ?? '—' }}</td>
              <td class="table-date">{{ item.actualCompletionDate ?? '—' }}</td>
              <td class="table-days">{{ item.overdueDays }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </LoadFeedback>
    <ListPager :total="total" :page-num="page.pageNum" :page-size="page.pageSize" :disabled="loading"
      @page="page.pageNum = $event" @size="changeSize" />
  </DetailsDrawer>
</template>

<style scoped>
.performance-context { margin-top: 0; overflow-wrap: anywhere; }
</style>

<style scoped src="./performance-drawer-table.css"></style>
