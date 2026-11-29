<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { catalogApi, type Device, type InstalledDevice, type IssueLink, type ProductType } from '../../api/catalog'
import type { Page } from '../../api/system'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { issueStatuses, issueTypes } from '../issue/presentation'
import { modelStatuses, productStatuses } from './presentation'

type Result = { view: 'models'; page: Page<Device> } | { view: 'issues'; page: Page<IssueLink> }
  | { view: 'installed'; page: Page<InstalledDevice> }
const props = defineProps<{ view: Result['view']; targetId: string; productType?: ProductType }>()
const route = useRoute()
const router = useRouter()
const { state, changeSize } = useListState(`catalog-relations:${props.productType ?? 'device'}:${props.targetId}:${props.view}`, {})
const result = ref<Result>()
const loading = ref(false)
const failure = ref('')
const total = computed(() => result.value?.page.total ?? 0)
const heading = { models: '设备型号清单', issues: '关联工单', installed: '具体设备清单' }
const issueAssociation = computed(() => props.productType === 'HARDWARE' ? 'productId'
  : props.productType === 'SOFTWARE' ? 'softwareProductId' : 'deviceModelId')
let generation = 0
async function load() {
  const current = ++generation
  loading.value = true
  failure.value = ''
  const params = { pageNum: state.pageNum, pageSize: state.pageSize }
  try {
    let response: Result
    switch (props.view) {
      case 'models':
        response = { view: 'models', page: await catalogApi.devices({ ...params,
          ...(props.productType === 'SOFTWARE' ? { softwareProductId: props.targetId } : { productId: props.targetId }) }) }
        break
      case 'issues':
        response = { view: 'issues', page: props.productType ? await catalogApi.productIssues(props.productType, props.targetId, params)
          : await catalogApi.deviceIssues(props.targetId, params) }
        break
      case 'installed':
        response = { view: 'installed', page: await catalogApi.installed(props.targetId, params) }
        break
    }
    if (current !== generation) return
    const last = Math.max(1, Math.ceil(response.page.total / state.pageSize))
    if (state.pageNum > last) state.pageNum = last
    else result.value = response
  } catch (error) {
    if (current === generation) failure.value = describeError(error)
  } finally {
    if (current === generation) loading.value = false
  }
}
watch(() => [state.pageNum, state.pageSize], load, { immediate: true })
</script>
<template>
  <BusinessResults :title="heading[view]" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <RouterLink v-if="view === 'models' && productType === 'HARDWARE'" class="button"
        :to="{ path: '/device-models/new', query: { productId: targetId, from: route.fullPath } }">新建设备型号</RouterLink>
      <RouterLink v-if="view === 'issues'" class="button"
        :to="{ path: '/issues/new', query: { [issueAssociation]: targetId, from: route.fullPath } }">新建需求 / Bug</RouterLink>
    </template>
    <table v-if="result?.view === 'models'">
      <thead><tr><th class="table-name">设备名称</th><th>型号</th><th class="table-name">所属产品</th><th>销售状态</th><th>发布日期</th></tr></thead>
      <tbody><tr v-for="item in result.page.items" :key="item.id">
        <td class="table-name"><RouterLink class="text-button" :to="{ path: '/device-models/' + item.id, query: { from: route.fullPath } }">{{ item.name }}</RouterLink></td>
        <td class="mono">{{ item.modelNo }}</td><td class="table-name">{{ item.productName }}</td>
        <td><BusinessStatus :status="item.status" :labels="modelStatuses" /></td><td class="table-date">{{ item.releasedOn ?? '—' }}</td>
      </tr></tbody>
    </table>
    <table v-else-if="result?.view === 'issues'" class="catalog-issues">
      <thead><tr><th>工单编号</th><th class="table-title">标题</th><th>类型</th><th>状态</th></tr></thead>
      <tbody><tr v-for="item in result.page.items" :key="item.id">
        <td class="mono">{{ item.issueNo }}</td>
        <td class="table-title"><RouterLink class="text-button" :to="{ path: '/issues/' + item.id, query: { from: route.fullPath } }">{{ item.title }}</RouterLink></td>
        <td>{{ issueTypes[item.type] }}</td><td><BusinessStatus :status="item.status" :labels="issueStatuses" /></td>
      </tr></tbody>
    </table>
    <table v-else-if="result?.view === 'installed'">
      <thead><tr><th class="table-name">设备名称</th><th class="table-name">集成项目</th><th class="table-summary">部署位置</th><th>设备序列号</th><th>状态</th><th>质保到期</th></tr></thead>
      <tbody><tr v-for="item in result.page.items" :key="item.id">
        <td class="table-name">{{ item.name }}</td>
        <td class="table-name"><RouterLink v-if="router.hasRoute('integration-project-detail')" class="text-button"
          :to="{ path: '/integration-projects/' + item.projectId, query: { tab: 'devices', deviceModelId: targetId, from: route.fullPath } }">{{ item.projectName }}</RouterLink>
          <span v-else>{{ item.projectName }}</span></td>
        <td class="table-summary">{{ item.location ?? '—' }}</td><td class="mono">{{ item.serialNo ?? '—' }}</td>
        <td><BusinessStatus :status="item.status" :labels="productStatuses" /></td><td class="table-date">{{ item.warrantyExpiresOn ?? '—' }}</td>
      </tr></tbody>
    </table>
  </BusinessResults>
</template>
<style scoped>
.catalog-issues td:not(.table-title) { white-space: nowrap; }
</style>
