<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { catalogApi, productPath, type Device } from '../../api/catalog'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { idFrom, objectBackLabel, returnPath } from '../rd/presentation'
import CatalogRelations from './CatalogRelations.vue'
import DeviceCompatibility from './DeviceCompatibility.vue'
import DeviceImages from './DeviceImages.vue'
import { modelStatuses } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const anchor = idFrom(route.query.commentId)
const from = returnPath(route.query.from, '/device-models')
const tabs = computed(() => [
  { key: 'installed', label: '具体设备清单', module: 'INTEGRATION_PROJECT' }, { key: 'images', label: '型号图片' },
  { key: 'compatibility', label: '软件版本兼容' }, { key: 'issues', label: '需求与 Bug', module: 'ISSUE' },
  { key: 'documents', label: '文档', module: 'DOCUMENT' }, { key: 'comments', label: '评论', module: 'COMMENT' },
].filter(item => !item.module || session.can(item.module, 'VIEW')))
const tab = computed(() => tabs.value.find(item => item.key === route.query.tab)?.key ?? tabs.value[0]?.key)
const device = ref<Device>()
const loading = ref(false)
const failure = ref('')
async function load() {
  loading.value = true
  failure.value = ''
  try { device.value = await catalogApi.device(id) }
  catch (error) { failure.value = describeError(error) }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回来源清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <template v-if="device">
      <RecordHeading :title="device.name" :number="device.modelNo">
        <template #actions><RouterLink v-if="session.can('DEVICE_MODEL', 'EDIT')" class="button primary" :to="{ path: route.path + '/edit', query: { from } }">编辑设备型号</RouterLink></template>
      </RecordHeading>
      <section class="surface catalog-summary">
        <dl class="record-details">
          <dt>设备型号</dt><dd class="mono">{{ device.modelNo }}</dd><dt>内部型号</dt><dd>{{ device.internalModelNo ?? '—' }}</dd>
          <dt>所属产品</dt><dd><RouterLink v-if="device.productName" class="text-button" :to="{ path: productPath('HARDWARE', device.productId), query: { from: route.fullPath } }">{{ device.productName }}</RouterLink><template v-else>—</template></dd>
          <dt>销售状态</dt><dd><BusinessStatus :status="device.status" :labels="modelStatuses" /></dd>
          <dt>发布日期</dt><dd>{{ device.releasedOn ?? '—' }}</dd><dt>停产日期</dt><dd>{{ device.discontinuedOn ?? '—' }}</dd>
          <dt>维护者</dt><dd>{{ device.maintainerName ?? '—' }}</dd><dt>说明</dt><dd>{{ device.description ?? '—' }}</dd>
        </dl>
      </section>
      <nav class="actions catalog-tabs" aria-label="型号详情页签">
        <RouterLink v-for="item in tabs" :key="item.key" class="button" :class="{ active: tab === item.key }"
          :to="{ path: route.path, query: { from, tab: item.key } }">{{ item.label }}</RouterLink>
      </nav>
      <CatalogRelations v-if="tab === 'installed'" view="installed" :target-id="id" />
      <DeviceImages v-else-if="tab === 'images'" :device="device" @changed="device = $event" />
      <DeviceCompatibility v-else-if="tab === 'compatibility'" :device-id="id" />
      <CatalogRelations v-else-if="tab === 'issues'" view="issues" :target-id="id" />
      <DocumentList v-else-if="tab === 'documents'" target="DEVICE_MODEL" :target-id="id" />
      <CommentPanel v-else target="DEVICE_MODEL" :target-id="id" :anchor-id="anchor" />
    </template>
  </LoadFeedback>
</template>
<style scoped>
.catalog-summary { padding: 20px; }
.catalog-summary .record-details { grid-template-columns: repeat(2, minmax(66px, max-content) minmax(100px, 1fr)); }
.catalog-tabs { margin-block: 16px 12px; }
</style>
