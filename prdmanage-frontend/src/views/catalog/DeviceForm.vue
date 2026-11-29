<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { catalogApi, type DeviceWrite, type Product } from '../../api/catalog'
import type { UserOption } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from '../rd/presentation'
import { modelStatuses } from './presentation'
import ProductSelect from './ProductSelect.vue'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string | undefined
const from = returnPath(route.query.from, '/device-models')
const back = computed(() => id ? { path: '/device-models/' + id, query: { from } } : from)
const draft = reactive<DeviceWrite>({ productId: idFrom(route.query.productId) ?? '', name: '', modelNo: '',
  internalModelNo: '', status: 'UNRELEASED', releasedOn: null, discontinuedOn: null, maintainerId: null, description: '' })
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const loading = ref(false)
const loadError = ref('')
const product = ref<Pick<Product, 'id' | 'name' | 'productNo'>>()
const maintainer = ref<UserOption>()
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    if (id) {
      const row = await catalogApi.device(id)
      Object.assign(draft, { productId: row.productId, name: row.name, modelNo: row.modelNo,
        internalModelNo: row.internalModelNo ?? '', status: row.status, releasedOn: row.releasedOn,
        discontinuedOn: row.discontinuedOn, maintainerId: row.maintainerId, description: row.description ?? '', version: row.version })
      product.value = { id: row.productId, name: row.productName, productNo: row.productNo }
      if (row.maintainerId) maintainer.value = {
        userId: row.maintainerId, displayName: row.maintainerName ?? '维护者', userNo: '—', departmentName: '—',
      }
    } else if (draft.productId) product.value = await catalogApi.product('HARDWARE', draft.productId)
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}
function save() {
  return submit(async () => {
    if (!draft.productId) {
      fields.value.productId = '请选择硬件产品'
      return
    }
    const saved = await catalogApi.saveDevice({ ...draft, name: draft.name.trim(), modelNo: draft.modelNo.trim(),
      releasedOn: draft.releasedOn || null, discontinuedOn: draft.discontinuedOn || null }, id)
    notify(id ? '设备型号已保存' : '设备型号已创建')
    await router.push({ path: '/device-models/' + saved.id, query: { from } })
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回设备型号详情' : '返回设备清单' }}</RouterLink>
  <section class="surface catalog-form">
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form @submit.prevent="save">
        <h2>基本信息</h2>
        <div class="form-grid">
          <FormField label="设备名称" required :error="fields.name" v-slot="{ id: field }"><input :id="field" v-model="draft.name" maxlength="120" required /></FormField>
          <FormField label="设备型号" required :error="fields.modelNo" v-slot="{ id: field }"><input :id="field" v-model="draft.modelNo" maxlength="100" required /></FormField>
          <FormField label="所属产品" required :error="fields.productId" v-slot="{ id: field }">
            <ProductSelect :id="field" v-model="draft.productId" type="HARDWARE" :selected="product" label="所属产品" />
          </FormField>
          <FormField label="内部型号" :error="fields.internalModelNo" v-slot="{ id: field }"><input :id="field" v-model="draft.internalModelNo" maxlength="100" /></FormField>
          <FormField label="销售状态" required :error="fields.status" v-slot="{ id: field }">
            <select :id="field" v-model="draft.status"><option v-for="(label, value) in modelStatuses" :key="value" :value="value">{{ label }}</option></select>
          </FormField>
          <FormField label="维护者" :error="fields.maintainerId" v-slot="{ id: field, descriptionId }">
            <PersonSelect :id="field" v-model="draft.maintainerId" :seed="maintainer" :description-id="descriptionId" />
          </FormField>
          <FormField label="发布日期" :error="fields.releasedOn" v-slot="{ id: field }"><input :id="field" v-model="draft.releasedOn" type="date" /></FormField>
          <FormField label="停产日期" :error="fields.discontinuedOn" v-slot="{ id: field }"><input :id="field" v-model="draft.discontinuedOn" type="date" /></FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" rows="3" maxlength="12000" /></FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="actions form-actions"><RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending">保存设备型号</button></div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.catalog-form { padding: 22px; }
.catalog-form h2 { margin-bottom: 16px; }
.form-actions { justify-content: flex-end; margin-top: 18px; }
</style>
