<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { catalogApi, productPath, type Product, type ProductQuery } from '../../api/catalog'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ExportDialog from '../../components/common/ExportDialog.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useListState } from '../../composables/useListState'
import { productSorts, productStatuses, productTypes, softwareTypes } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const { state, query, reset, changeSize, changeSort } = useListState('catalog-products', { q: '', productType: '', status: '' })
const filters = computed<ProductQuery>(() => ({
  q: state.filters.q.trim() || undefined,
  productType: (state.filters.productType || undefined) as ProductQuery['productType'],
  status: (state.filters.status || undefined) as ProductQuery['status'],
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, catalogApi.products)
const selected = ref<Product>()
const drawer = ref(false)
const exportOpen = ref(false)
function summary(item: Product) {
  selected.value = item
  drawer.value = true
}
function link(item: Product, edit = false) {
  return { path: productPath(item.productType, item.id) + (edit ? '/edit' : ''), query: { from: route.fullPath } }
}
</script>
<template>
  <div class="actions page-actions">
    <RouterLink v-if="session.can('PRODUCT', 'CREATE')" class="button primary" to="/products/new">新建产品</RouterLink>
  </div>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">产品名称或编号<input v-model="state.draft.q" placeholder="输入名称或编号" /></label>
    <label class="filter-field">产品类型<BusinessSelect v-model="state.draft.productType" :choices="productTypes" placeholder="全部类型" /></label>
    <label class="filter-field">状态<BusinessSelect v-model="state.draft.status" :choices="productStatuses" placeholder="全部状态" /></label>
  </ListFilters>
  <BusinessResults title="产品清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions>
      <label>排序 <BusinessSelect :model-value="state.sort" :choices="productSorts" @update:model-value="changeSort" /></label>
      <button v-if="session.can('PRODUCT', 'EXPORT')" class="button" type="button" @click="exportOpen = true">导出</button>
    </template>
    <table>
      <thead><tr><th>产品编号</th><th class="table-name">产品名称</th><th>产品类型</th><th>状态</th><th>维护者</th><th>当前版本</th><th>操作</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.productType + ':' + item.id">
        <td class="mono">{{ item.productNo }}</td><td class="table-name"><button class="text-button" type="button" @click="summary(item)">{{ item.name }}</button></td>
        <td>{{ productTypes[item.productType] }}<small v-if="item.softwareType"> · {{ softwareTypes[item.softwareType] }}</small></td>
        <td><BusinessStatus :status="item.status" :labels="productStatuses" /></td><td class="table-summary">{{ item.maintainerName ?? '—' }}</td>
        <td class="table-summary">{{ item.currentVersionNo ?? '—' }}</td><td><div class="actions">
          <RouterLink class="text-button" :to="link(item)">详情</RouterLink>
          <RouterLink v-if="session.can('PRODUCT', 'EDIT')" class="text-button" :to="link(item, true)">编辑</RouterLink>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="drawer" title="产品概览">
    <dl v-if="selected" class="record-details">
      <dt>产品编号</dt><dd>{{ selected.productNo }}</dd><dt>产品名称</dt><dd>{{ selected.name }}</dd>
      <dt>产品类型</dt><dd>{{ productTypes[selected.productType] }}</dd><dt>状态</dt><dd>{{ productStatuses[selected.status] }}</dd>
      <dt>维护者</dt><dd>{{ selected.maintainerName ?? '—' }}</dd><dt>说明</dt><dd>{{ selected.description ?? '—' }}</dd>
    </dl>
    <template v-if="selected" #footer><RouterLink class="button primary" :to="link(selected)">查看详情</RouterLink></template>
  </DetailsDrawer>
  <ExportDialog v-model="exportOpen" resource="products" :filters="{ ...filters }" :sort="state.sort || undefined"
    :page-num="state.pageNum" :page-size="state.pageSize" />
</template>
