<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { catalogApi, type Device, type DeviceQuery } from '../../api/catalog'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { idFrom } from '../rd/presentation'
import BlobThumbnail from './BlobThumbnail.vue'
import ProductSelect from './ProductSelect.vue'
import { deviceSorts, modelStatuses } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const productId = idFrom(route.query.productId) ?? ''
const { state, query, reset, changeSize, changeSort } = useListState('catalog-devices:' + productId, { q: '', productId, status: '' })
const filters = computed<DeviceQuery>(() => ({
  q: state.filters.q.trim() || undefined, productId: state.filters.productId || undefined,
  status: (state.filters.status || undefined) as DeviceQuery['status'],
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, catalogApi.devices)
const selected = ref<Device>()
const drawer = ref(false)
const exportOpen = ref(false)
function summary(item: Device) { selected.value = item; drawer.value = true }
function link(item: Device, edit = false) {
  return { path: '/device-models/' + item.id + (edit ? '/edit' : ''), query: { from: route.fullPath } }
}
</script>
<template>
  <div class="actions page-actions">
    <RouterLink v-if="session.can('DEVICE_MODEL', 'CREATE')" class="button primary" :to="{ path: '/device-models/new', query: { productId: filters.productId } }">新建设备型号</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">设备名称或型号<input v-model="state.draft.q" placeholder="输入名称或型号" /></label>
    <label class="filter-field">所属产品<ProductSelect v-model="state.draft.productId" type="HARDWARE" label="所属产品" /></label>
    <label class="filter-field">销售状态<BusinessSelect v-model="state.draft.status" :choices="modelStatuses" placeholder="全部状态" /></label>
  </ListFilters>
  <BusinessResults title="设备型号清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="deviceSorts" @update:model-value="changeSort" /></label>
      <button v-if="session.can('DEVICE_MODEL', 'EXPORT')" class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr><th>缩略图</th><th class="table-name">设备名称</th><th>型号</th><th class="table-name">所属产品</th><th>销售状态</th><th>维护者</th><th>操作</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td><BlobThumbnail :file-id="item.thumbnailFileId" :alt="item.name" /></td>
        <td class="table-name"><button class="text-button" type="button" @click="summary(item)">{{ item.name }}</button></td>
        <td class="mono">{{ item.modelNo }}</td><td class="table-name">{{ item.productName || '—' }}</td><td><BusinessStatus :status="item.status" :labels="modelStatuses" /></td>
        <td class="table-summary">{{ item.maintainerName ?? '—' }}</td><td><div class="actions">
          <RouterLink class="text-button" :to="link(item)">详情</RouterLink>
          <RouterLink v-if="session.can('DEVICE_MODEL', 'EDIT')" class="text-button" :to="link(item, true)">编辑</RouterLink>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="drawer" title="设备型号概览">
    <dl v-if="selected" class="record-details">
      <dt>设备名称</dt><dd>{{ selected.name }}</dd><dt>型号</dt><dd>{{ selected.modelNo }}</dd>
      <dt>所属产品</dt><dd>{{ selected.productName || '—' }}</dd><dt>销售状态</dt><dd>{{ modelStatuses[selected.status] }}</dd>
      <dt>发布 / 停产</dt><dd>{{ selected.releasedOn ?? '—' }} / {{ selected.discontinuedOn ?? '—' }}</dd>
      <dt>维护者</dt><dd>{{ selected.maintainerName ?? '—' }}</dd><dt>说明</dt><dd>{{ selected.description ?? '—' }}</dd>
    </dl>
    <template v-if="selected" #footer><RouterLink class="button primary" :to="link(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="device-models" :filters="{ ...filters }" :sort="state.sort || undefined"
    :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
