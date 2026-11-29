<script setup lang="ts">
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import { integrationApi } from '../../api/integration'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { formatTime } from '../../utils/format'
import { issueStatuses, issueTypes } from '../issue/presentation'

const props = defineProps<{ projectId: string; archived: boolean }>()
const route = useRoute()
const { state, changeSize } = useListState('integration-issues:' + props.projectId, {})
const { rows, total, loading, failure, load } = useBusinessList(state, ref({}), params => integrationApi.issues(props.projectId, params))
</script>
<template>
  <BusinessResults title="关联工单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template v-if="!archived" #actions>
      <RouterLink class="button" :to="{ path: '/issues/new', query: { integrationProjectId: projectId, from: route.fullPath } }">新建需求 / Bug</RouterLink>
    </template>
    <table class="integration-issues">
      <thead><tr><th>工单编号</th><th class="table-title">标题</th><th>类型</th><th>状态</th><th>更新时间</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td class="mono">{{ item.issueNo }}</td>
        <td class="table-title"><RouterLink class="text-button" :to="{ path: '/issues/' + item.id, query: { from: route.fullPath } }">{{ item.title }}</RouterLink></td>
        <td>{{ issueTypes[item.type] }}</td><td><BusinessStatus :status="item.status" :labels="issueStatuses" /></td>
        <td>{{ formatTime(item.updateTime) }}</td>
      </tr></tbody>
    </table>
  </BusinessResults>
</template>
<style scoped>
.integration-issues td:not(.table-title) { white-space: nowrap; }
</style>
