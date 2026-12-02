<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { catalogApi, productPath, type Compatibility, type Product, type SoftwareVersion } from '../../api/catalog'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import ProductSelect from './ProductSelect.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ deviceId: string }>()
const route = useRoute()
const rows = ref<Compatibility[]>([])
const available = ref<SoftwareVersion[]>([])
const productId = ref('')
const product = ref<Pick<Product, 'id' | 'name' | 'productNo'>>()
const versionId = ref('')
const description = ref('')
const open = ref(false)
const deleting = ref<Compatibility>()
const loading = ref(false)
const versionsLoading = ref(false)
const loadError = ref('')
const versionError = ref('')
let serial = 0
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try { rows.value = await catalogApi.compatibility(props.deviceId) }
  catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}
watch(productId, async id => {
  const current = ++serial
  available.value = []
  versionError.value = ''
  versionsLoading.value = !!id
  if (!id) return
  try {
    const result = await catalogApi.versions(id)
    if (current !== serial) return
    available.value = result
    if (!result.some(item => item.id === versionId.value)) versionId.value = ''
  } catch (error) {
    if (current === serial) versionError.value = describeError(error)
  } finally {
    if (current === serial) versionsLoading.value = false
  }
})
function edit(item?: Compatibility, remove = false) {
  deleting.value = remove ? item : undefined
  productId.value = item?.softwareProductId ?? ''
  product.value = item ? { id: item.softwareProductId, name: item.softwareProductName, productNo: '—' } : undefined
  versionId.value = item?.softwareVersionId ?? ''
  description.value = item?.description ?? ''
  failure.value = ''
  fields.value = {}
  open.value = true
}
function save() {
  return submit(async () => {
    if (deleting.value) {
      rows.value = await catalogApi.removeCompatibility(props.deviceId, deleting.value.softwareVersionId)
      notify('兼容关系已移除')
    } else {
      if (!versionId.value || !available.value.some(item => item.id === versionId.value)) {
        fields.value.softwareVersionId = '请选择软件版本'
        return
      }
      rows.value = await catalogApi.setCompatibility(props.deviceId, versionId.value, description.value)
      notify('兼容关系已保存')
    }
    open.value = false
  })
}
onMounted(load)
</script>
<template>
  <section class="surface catalog-panel">
    <div class="catalog-panel-heading"><h2>软件版本兼容关系</h2>
      <button v-if="session.can('DEVICE_MODEL', 'EDIT')" class="button primary" type="button" @click="edit()">添加兼容版本</button></div>
    <LoadFeedback :loading="loading" :failure="loadError" :empty="!rows.length" empty-text="暂无兼容版本" @retry="load">
      <table>
        <thead><tr><th class="table-name">软件产品</th><th class="table-name">版本号</th><th>发布日期</th><th>说明</th><th>操作</th></tr></thead>
        <tbody><tr v-for="row in rows" :key="row.softwareVersionId">
          <td class="table-name"><RouterLink class="text-button" :to="{ path: productPath('SOFTWARE', row.softwareProductId), query: { tab: 'versions', from: route.fullPath } }">{{ row.softwareProductName }}</RouterLink></td>
          <td class="mono table-name">{{ row.versionNo }}</td><td class="table-date">{{ row.releasedOn ?? '—' }}</td><td class="table-summary">{{ row.description ?? '—' }}</td>
          <td><div class="actions"><button v-if="session.can('DEVICE_MODEL', 'EDIT')" class="text-button" type="button" @click="edit(row)">编辑说明</button>
            <button v-if="session.can('DEVICE_MODEL', 'DELETE')" class="text-button" type="button" @click="edit(row, true)">移除</button></div></td>
        </tr></tbody>
      </table>
    </LoadFeedback>
  </section>
  <ModalPanel v-model="open" :title="deleting ? '移除兼容关系' : '维护兼容版本'" :dismissible="!pending">
    <p v-if="deleting">移除「{{ deleting.softwareProductName }} {{ deleting.versionNo }}」与本型号的兼容关系？</p>
    <form v-else id="catalog-compatibility-form" class="form-grid" @submit.prevent="save">
      <FormField label="软件产品" required v-slot="{ id }">
        <ProductSelect :id="id" v-model="productId" type="SOFTWARE" :selected="product" :teleported="false" label="软件产品" />
      </FormField>
      <FormField label="软件版本" required :error="fields.softwareVersionId || versionError" v-slot="{ id }">
        <select :id="id" v-model="versionId" :disabled="versionsLoading" required><option value="" disabled>选择版本</option>
          <option v-for="item in available" :key="item.id" :value="item.id">{{ item.versionNo }}</option>
        </select>
      </FormField>
      <FormField label="兼容说明" wide v-slot="{ id }"><textarea :id="id" v-model="description" rows="3" maxlength="12000" /></FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer><button class="button" type="button" :disabled="pending" @click="open = false">取消</button>
      <button v-if="deleting" class="button danger" type="button" :disabled="pending" @click="save">确认移除</button>
      <button v-else class="button primary" form="catalog-compatibility-form" :disabled="pending || versionsLoading">保存兼容关系</button></template>
  </ModalPanel>
</template>
<style scoped>
.catalog-panel { padding: 16px; overflow: auto; }
.catalog-panel-heading { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.catalog-panel table { width: 100%; }
</style>
