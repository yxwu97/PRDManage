<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { catalogApi, productPath, type Product } from '../../api/catalog'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import { describeError } from '../../composables/useFormFeedback'
import { idFrom, objectBackLabel, returnPath } from '../rd/presentation'
import CatalogRelations from './CatalogRelations.vue'
import SoftwareVersions from './SoftwareVersions.vue'
import { catalogType, productStatuses, productTypes, softwareTypes } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const type = catalogType(route.path)
const anchor = idFrom(route.query.commentId)
const from = returnPath(route.query.from, '/products')
const tabs = computed(() => [
  { key: 'devices', label: '设备清单', module: 'DEVICE_MODEL' },
  ...(type === 'SOFTWARE' ? [{ key: 'versions', label: '版本管理' }] : []),
  { key: 'issues', label: '需求与 Bug', module: 'ISSUE' },
  { key: 'related', label: '关联产品' },
  { key: 'documents', label: '文档', module: 'DOCUMENT' },
  { key: 'comments', label: '评论', module: 'COMMENT' },
].filter(item => !item.module || session.can(item.module, 'VIEW')))
const tab = computed(() => tabs.value.find(item => item.key === route.query.tab)?.key ?? tabs.value[0]?.key)
const product = ref<Product>()
const related = ref<Product[]>([])
const loading = ref(false)
const failure = ref('')
async function load() {
  loading.value = true
  failure.value = ''
  try {
    product.value = await catalogApi.product(type, id)
    if (tab.value === 'related') related.value = await catalogApi.related(type, id)
  } catch (error) { failure.value = describeError(error) }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回来源清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <template v-if="product">
      <RecordHeading :title="product.name" :number="product.productNo">
        <template #actions><RouterLink v-if="session.can('PRODUCT', 'EDIT')" class="button primary" :to="{ path: productPath(type, id) + '/edit', query: { from } }">编辑产品</RouterLink></template>
      </RecordHeading>
      <section class="surface catalog-summary">
        <dl class="record-details">
          <dt>产品类型</dt><dd>{{ productTypes[type] }}</dd>
          <template v-if="product.softwareType"><dt>软件类型</dt><dd>{{ softwareTypes[product.softwareType] }}</dd></template>
          <dt>状态</dt><dd><BusinessStatus :status="product.status" :labels="productStatuses" /></dd>
          <dt>维护者</dt><dd>{{ product.maintainerName ?? '—' }}</dd>
          <template v-if="type === 'SOFTWARE'">
            <dt>当前版本</dt><dd>{{ product.currentVersionNo ?? '—' }}</dd><dt>发布日期</dt><dd>{{ product.releasedOn ?? '—' }}</dd>
            <dt>技术架构</dt><dd>{{ product.techArchitecture ?? '—' }}</dd>
          </template>
          <dt>说明</dt><dd>{{ product.description ?? '—' }}</dd>
        </dl>
      </section>
      <nav class="actions catalog-tabs" aria-label="产品详情页签">
        <RouterLink v-for="item in tabs" :key="item.key" class="button" :class="{ active: tab === item.key }"
          :to="{ path: route.path, query: { from, tab: item.key } }">{{ item.label }}</RouterLink>
      </nav>
      <CatalogRelations v-if="tab === 'devices'" view="models" :target-id="id" :product-type="type" />
      <SoftwareVersions v-else-if="tab === 'versions'" :product="product" @published="product = $event" />
      <CatalogRelations v-else-if="tab === 'issues'" view="issues" :target-id="id" :product-type="type" />
      <section v-else-if="tab === 'related'" class="surface catalog-summary">
        <h2>关联产品</h2>
        <ul v-if="related.length" class="catalog-related">
          <li v-for="item in related" :key="item.productType + ':' + item.id">
            <span class="table-name">
              <RouterLink class="text-button" :to="{ path: productPath(item.productType, item.id), query: { from: route.fullPath } }">{{ item.name }}</RouterLink>
            </span>
            <span class="mono">{{ item.productNo }}</span><span>{{ productTypes[item.productType] }}</span>
          </li>
        </ul>
        <p v-else class="muted">暂无通过设备型号或版本关联的产品</p>
      </section>
      <DocumentList v-else-if="tab === 'documents'" :target="type === 'HARDWARE' ? 'HARDWARE_PRODUCT' : 'SOFTWARE_PRODUCT'" :target-id="id" />
      <CommentPanel v-else :target="type === 'HARDWARE' ? 'HARDWARE_PRODUCT' : 'SOFTWARE_PRODUCT'" :target-id="id" :anchor-id="anchor" />
    </template>
  </LoadFeedback>
</template>
<style scoped>
.catalog-summary { padding: 20px; }
.catalog-summary .record-details { grid-template-columns: repeat(2, minmax(66px, max-content) minmax(100px, 1fr)); }
.catalog-tabs { margin-block: 16px 12px; }
.catalog-related { list-style: none; padding: 0; margin: 10px 0 0; }
.catalog-related li { display: flex; flex-wrap: wrap; gap: 8px 18px; align-items: center; padding: 8px 0; border-bottom: 1px solid var(--border); }
.catalog-related .table-name { min-width: 0; }
.catalog-related li > :not(.table-name) { white-space: nowrap; }
</style>
