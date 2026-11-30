<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { analyticsApi, type ProductDimension, type ProjectDimension, type RankingSort } from '../../api/analytics'
import AnalyticsRankingCard from './AnalyticsRankingCard.vue'
import PresalesTrendPanel from './PresalesTrendPanel.vue'

const route = useRoute()
const router = useRouter()
const businessDate = ref('')
const refreshKey = ref(0)
const projectTypes: Record<ProjectDimension, string> = { INTEGRATION_PROJECT: '集成项目', RD_PROJECT: '研发项目' }
const productTypes: Record<ProductDimension, string> = {
  HARDWARE_PRODUCT: '硬件产品', SOFTWARE_PRODUCT: '软件产品', DEVICE_MODEL: '设备型号',
}
const projectType = computed(() => projectDimension(route.query.projectType))
const productType = computed(() => productDimension(route.query.productType))
const projectSort = computed(() => sorting(route.query.projectSort))
const productSort = computed(() => sorting(route.query.productSort))
const presalesProjectType = computed(() => projectDimension(route.query.presalesProjectType))
const presalesProductType = computed(() => productDimension(route.query.presalesProductType))
const presalesProjectSort = computed(() => sorting(route.query.presalesProjectSort))
const presalesProductSort = computed(() => sorting(route.query.presalesProductSort))

function projectDimension(value: unknown): ProjectDimension {
  return value === 'RD_PROJECT' ? value : 'INTEGRATION_PROJECT'
}
function productDimension(value: unknown): ProductDimension {
  return value === 'SOFTWARE_PRODUCT' || value === 'DEVICE_MODEL' ? value : 'HARDWARE_PRODUCT'
}
function sorting(value: unknown): RankingSort {
  return value === 'LAST_YEAR' || value === 'LAST_3_MONTHS' ? value : 'TOTAL'
}
function updateView(query: LocationQueryRaw) {
  void router.replace({ query: { ...route.query, ...query } })
}
function loadProjects() {
  return analyticsApi.projectIssues(projectType.value, projectSort.value)
}
function loadProducts() {
  return analyticsApi.productIssues(productType.value, productSort.value)
}
function loadPresalesProjects() {
  return analyticsApi.projectPresales(presalesProjectType.value, presalesProjectSort.value)
}
function loadPresalesProducts() {
  return analyticsApi.productPresales(presalesProductType.value, presalesProductSort.value)
}
</script>

<template>
  <div class="actions page-actions">
    <span v-if="businessDate" class="business-date">统计基准日 {{ businessDate }}</span>
    <button class="button" type="button" @click="refreshKey++">刷新</button>
  </div>
  <div class="ranking-grid">
    <AnalyticsRankingCard title="按项目的需求与 Bug 统计" :dimensions="projectTypes" :dimension="projectType"
      :sort-by="projectSort" :load-ranking="loadProjects" :refresh-key="refreshKey"
      @dimension="updateView({ projectType: $event })" @sort="updateView({ projectSort: $event })" @loaded="businessDate = $event" />
    <AnalyticsRankingCard title="按产品的需求与 Bug 统计" :dimensions="productTypes" :dimension="productType"
      :sort-by="productSort" :load-ranking="loadProducts" :refresh-key="refreshKey"
      @dimension="updateView({ productType: $event })" @sort="updateView({ productSort: $event })" @loaded="businessDate = $event" />
    <AnalyticsRankingCard title="按项目的售前技术支持统计" :dimensions="projectTypes" :dimension="presalesProjectType"
      target-route="presales-supports" :sort-by="presalesProjectSort" :load-ranking="loadPresalesProjects" :refresh-key="refreshKey"
      @dimension="updateView({ presalesProjectType: $event })" @sort="updateView({ presalesProjectSort: $event })" @loaded="businessDate = $event" />
    <AnalyticsRankingCard title="按产品的售前技术支持统计" :dimensions="productTypes" :dimension="presalesProductType"
      target-route="presales-supports" :sort-by="presalesProductSort" :load-ranking="loadPresalesProducts" :refresh-key="refreshKey"
      @dimension="updateView({ presalesProductType: $event })" @sort="updateView({ presalesProductSort: $event })" @loaded="businessDate = $event" />
  </div>
  <PresalesTrendPanel :refresh-key="refreshKey" @loaded="businessDate = $event" />
</template>

<style scoped>
.business-date { color: var(--muted); font-size: 13px; font-variant-numeric: tabular-nums; }
.page-actions, .ranking-grid { max-width: 1444px; }
.ranking-grid {
  display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 490px), 1fr));
  gap: 16px; align-items: start;
}
</style>
