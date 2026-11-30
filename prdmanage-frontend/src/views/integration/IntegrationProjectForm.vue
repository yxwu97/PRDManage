<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { integrationApi, type ProjectWrite } from '../../api/integration'
import { dictionaryApi, type UserOption } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from '../rd/presentation'
import { projectTypes, stripProjectSeparators, trimCustomerName } from './presentation'

const route = useRoute()
const router = useRouter()
const id = idFrom(route.params.id)
const from = returnPath(route.query.from, '/integration-projects')
const back = id ? { path: '/integration-projects/' + id, query: { from } } : from
const projectNo = ref('')
const draft = reactive<ProjectWrite>({
  name: '', oaCustomerNames: '', customerTypeItemId: '', projectType: 'LIBRARY', partnerName: '',
  province: '', city: '', address: '', longitude: null, latitude: null, managerId: null, description: '',
})
const categories = ref<{ id: string; label: string }[]>([])
const manager = ref<UserOption>()
const archived = ref(false)
const loading = ref(true)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [options, row] = await Promise.all([dictionaryApi.options('CUSTOMER_TYPE'), id ? integrationApi.project(id) : null])
    categories.value = options
    if (!row) return
    archived.value = row.archived
    projectNo.value = row.projectNo
    Object.assign(draft, {
      version: row.version, name: row.name, oaCustomerNames: row.oaCustomerNames ?? '', customerTypeItemId: row.customerTypeItemId,
      projectType: row.projectType, partnerName: row.partnerName ?? '', province: row.province ?? '',
      city: row.city ?? '', address: row.address ?? '', longitude: row.longitude, latitude: row.latitude,
      managerId: row.managerId, description: row.description ?? '',
    })
    if (!options.some(item => item.id === row.customerTypeItemId)) {
      categories.value.unshift({ id: row.customerTypeItemId, label: row.customerTypeLabel })
    }
    if (row.managerId) manager.value = {
      userId: row.managerId, displayName: row.managerName ?? '负责人', userNo: '—', departmentName: '—',
    }
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}

function coordinate(event: Event): number | null {
  const value = (event.target as HTMLInputElement).valueAsNumber
  return Number.isFinite(value) ? value : null
}

function updateName(event: Event) {
  if (event instanceof InputEvent && event.isComposing) return
  const input = event.target as HTMLInputElement
  const cleaned = stripProjectSeparators(input.value)
  if (input.value !== cleaned) {
    const start = stripProjectSeparators(input.value.slice(0, input.selectionStart ?? input.value.length)).length
    const end = stripProjectSeparators(input.value.slice(0, input.selectionEnd ?? input.value.length)).length
    input.value = cleaned
    input.setSelectionRange(start, end)
  }
  draft.name = cleaned
}

function save() {
  return submit(async () => {
    const name = trimCustomerName(stripProjectSeparators(draft.name))
    const saved = await integrationApi.saveProject({ ...draft, name }, id)
    notify(id ? '集成项目已保存' : '集成项目已创建')
    await router.push({ path: '/integration-projects/' + saved.id, query: { from } })
  })
}

onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回集成项目详情' : '返回集成项目清单' }}</RouterLink>
  <section class="surface integration-form">
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <p v-if="archived" class="muted">归档项目仅可查看，可在项目详情恢复后编辑。</p>
      <form v-else @submit.prevent="save">
        <div class="form-grid">
          <FormField label="项目编号" v-slot="{ id: field }">
            <input :id="field" :value="projectNo" placeholder="保存后分配 OA-P- 五位顺序号" readonly />
          </FormField>
          <FormField label="项目名称" required :error="fields.name" v-slot="{ id: field, descriptionId }">
            <input :id="field" :value="draft.name" :aria-describedby="descriptionId" required
              @input="updateName" @compositionend="updateName" />
          </FormField>
          <FormField label="OA关联客户名称" wide :error="fields.oaCustomerNames"
            hint="多个客户名称以 | 分隔，每项最多 120 个字符，合计最多 12000 个字符。"
            v-slot="{ id: field, descriptionId }">
            <textarea :id="field" v-model="draft.oaCustomerNames" :aria-describedby="descriptionId" rows="3" />
          </FormField>
          <FormField label="客户类型" required :error="fields.customerTypeItemId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.customerTypeItemId" required>
              <option value="">请选择客户类型</option>
              <option v-for="item in categories" :key="item.id" :value="item.id">{{ item.label }}</option>
            </select>
          </FormField>
          <FormField label="项目类型" required :error="fields.projectType" v-slot="{ id: field }">
            <select :id="field" v-model="draft.projectType" required>
              <option v-for="(label, value) in projectTypes" :key="value" :value="value">{{ label }}</option>
            </select>
          </FormField>
          <FormField label="合作商" :error="fields.partnerName" v-slot="{ id: field }">
            <input :id="field" v-model.trim="draft.partnerName" maxlength="120" />
          </FormField>
          <FormField label="负责人" :error="fields.managerId" v-slot="{ id: field, descriptionId }">
            <PersonSelect :id="field" v-model="draft.managerId" :seed="manager" :description-id="descriptionId" />
          </FormField>
          <FormField label="省份" :error="fields.province" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.province" maxlength="40" /></FormField>
          <FormField label="城市" :error="fields.city" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.city" maxlength="40" /></FormField>
          <FormField label="详细地址" wide :error="fields.address" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.address" maxlength="255" /></FormField>
          <FormField label="经度" :error="fields.longitude" v-slot="{ id: field }">
            <input :id="field" :value="draft.longitude" type="number" step="0.0000001" min="-180" max="180" @input="draft.longitude = coordinate($event)" />
          </FormField>
          <FormField label="纬度" :error="fields.latitude" v-slot="{ id: field }">
            <input :id="field" :value="draft.latitude" type="number" step="0.0000001" min="-90" max="90" @input="draft.latitude = coordinate($event)" />
          </FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }">
            <textarea :id="field" v-model="draft.description" maxlength="12000" rows="3" />
          </FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="actions form-actions">
          <RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending">保存集成项目</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.integration-form { padding: 22px; }
.form-actions { justify-content: flex-end; margin-top: 18px; }
</style>
