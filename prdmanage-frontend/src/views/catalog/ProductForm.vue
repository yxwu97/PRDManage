<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { catalogApi, productPath, type ProductType, type ProductWrite } from '../../api/catalog'
import type { UserOption } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { returnPath } from '../rd/presentation'
import { catalogType, productStatuses, productTypes, softwareTypes } from './presentation'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string | undefined
const type = ref<ProductType>(id ? catalogType(route.path) : route.query.type === 'SOFTWARE' ? 'SOFTWARE' : 'HARDWARE')
const from = returnPath(route.query.from, '/products')
const back = computed(() => id ? { path: productPath(type.value, id), query: { from } } : from)
const productNo = ref('')
const draft = reactive<ProductWrite>({ name: '', status: 'ACTIVE', softwareType: 'PLATFORM',
  maintainerId: null, description: '', techArchitecture: '' })
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const loading = ref(false)
const loadError = ref('')
const maintainer = ref<UserOption>()

async function load() {
  if (!id) return
  loading.value = true
  loadError.value = ''
  try {
    const row = await catalogApi.product(type.value, id)
    productNo.value = row.productNo
    Object.assign(draft, { name: row.name, status: row.status,
      softwareType: row.softwareType || 'PLATFORM', maintainerId: row.maintainerId,
      techArchitecture: row.techArchitecture ?? '', description: row.description ?? '', version: row.version })
    if (row.maintainerId) maintainer.value = {
      userId: row.maintainerId, displayName: row.maintainerName ?? '维护者', userNo: '—', departmentName: '—',
    }
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}

function save() {
  return submit(async () => {
    const payload = { ...draft, name: draft.name.trim() }
    if (type.value === 'HARDWARE') {
      delete payload.softwareType
      delete payload.techArchitecture
    }
    const saved = await catalogApi.saveProduct(type.value, payload, id)
    notify(id ? '产品已保存' : '产品已创建')
    await router.push({ path: productPath(saved.productType, saved.id), query: { from } })
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回产品详情' : '返回产品清单' }}</RouterLink>
  <section class="surface catalog-form">
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form @submit.prevent="save">
        <h2>基本信息</h2>
        <div class="form-grid">
          <FormField label="产品类型" required v-slot="{ id: field }">
            <select :id="field" v-model="type" :disabled="!!id">
              <option v-for="(label, value) in productTypes" :key="value" :value="value">{{ label }}</option>
            </select>
          </FormField>
          <FormField label="产品编号" v-slot="{ id: field }"><input :id="field" :value="productNo" placeholder="保存后分配 OA-H- 五位顺序号" readonly /></FormField>
          <FormField label="产品名称" required :error="fields.name" v-slot="{ id: field }"><input :id="field" v-model="draft.name" maxlength="120" required /></FormField>
          <FormField label="产品状态" required :error="fields.status" v-slot="{ id: field }">
            <select :id="field" v-model="draft.status"><option v-for="(label, value) in productStatuses" :key="value" :value="value">{{ label }}</option></select>
          </FormField>
          <FormField v-if="type === 'SOFTWARE'" label="软件类型" required :error="fields.softwareType" v-slot="{ id: field }">
            <select :id="field" v-model="draft.softwareType"><option v-for="(label, value) in softwareTypes" :key="value" :value="value">{{ label }}</option></select>
          </FormField>
          <FormField label="维护者" :error="fields.maintainerId" v-slot="{ id: field, descriptionId }">
            <PersonSelect :id="field" v-model="draft.maintainerId" :seed="maintainer" :description-id="descriptionId" />
          </FormField>
          <FormField v-if="type === 'SOFTWARE'" label="技术架构" wide :error="fields.techArchitecture" v-slot="{ id: field }">
            <textarea :id="field" v-model="draft.techArchitecture" rows="3" maxlength="12000" />
          </FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" rows="3" maxlength="12000" /></FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="actions form-actions"><RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending">保存产品</button></div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.catalog-form { padding: 22px; }
.catalog-form h2 { margin-bottom: 16px; }
.form-actions { justify-content: flex-end; margin-top: 18px; }
</style>
