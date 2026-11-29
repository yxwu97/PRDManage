<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { integrationApi, type InstalledDeviceWrite } from '../../api/integration'
import { catalogApi, type Device } from '../../api/catalog'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from '../rd/presentation'
import DeviceModelSelect from './DeviceModelSelect.vue'
import { deviceStatuses, warrantyUnits } from './presentation'

const route = useRoute()
const router = useRouter()
const projectId = route.params.id as string
const id = idFrom(route.params.deviceId)
const back = returnPath(route.query.from, '/integration-projects/' + projectId + '?tab=devices')
const draft = reactive<InstalledDeviceWrite>({
  deviceModelId: idFrom(route.query.deviceModelId) ?? '', name: '', location: '', customization: '',
  installedOn: null, serialNo: '', ipAddresses: '', status: 'ACTIVE', warrantyDuration: null, warrantyUnit: 'MONTH',
  warrantyRuleSource: '', description: '',
})
const model = ref<Pick<Device, 'id' | 'name' | 'modelNo'>>()
const projectName = ref('')
const archived = ref(false)
const loading = ref(true)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [project, row] = await Promise.all([
      integrationApi.project(projectId), id ? integrationApi.device(projectId, id) : null,
    ])
    projectName.value = project.name
    archived.value = project.archived
    if (row) {
      Object.assign(draft, {
        deviceModelId: row.deviceModelId, name: row.name, location: row.location ?? '',
        customization: row.customization ?? '', installedOn: row.installedOn, serialNo: row.serialNo ?? '',
        ipAddresses: row.ipAddresses.join(', '), status: row.status, warrantyDuration: row.warrantyDuration,
        warrantyUnit: row.warrantyUnit ?? 'MONTH', warrantyRuleSource: row.warrantyRuleSource ?? '',
        description: row.description ?? '', version: row.version,
      })
      model.value = { id: row.deviceModelId, name: row.modelName, modelNo: row.modelNo }
    } else if (draft.deviceModelId) {
      model.value = await catalogApi.device(draft.deviceModelId)
    }
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}

function duration(event: Event) {
  const value = (event.target as HTMLInputElement).valueAsNumber
  draft.warrantyDuration = Number.isFinite(value) ? value : null
}

function save() {
  return submit(async () => {
    if (!draft.deviceModelId) {
      fields.value.deviceModelId = '请选择设备型号'
      return
    }
    await integrationApi.saveDevice(projectId, { ...draft, installedOn: draft.installedOn || null }, id)
    notify(id ? '部署设备已保存' : '设备已部署')
    await router.push(back)
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← 返回项目部署设备</RouterLink>
  <section class="surface integration-form">
    <p v-if="projectName" class="form-context muted">所属项目 {{ projectName }}</p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <p v-if="archived" class="muted">归档项目的部署设备仅可查看。</p>
      <form v-else @submit.prevent="save">
        <div class="form-grid">
          <FormField label="设备名称" required :error="fields.name" v-slot="{ id: field }">
            <input :id="field" v-model.trim="draft.name" maxlength="120" required />
          </FormField>
          <FormField label="设备型号" required :error="fields.deviceModelId" v-slot="{ id: field }">
            <DeviceModelSelect :id="field" v-model="draft.deviceModelId" :selected="model" />
          </FormField>
          <FormField label="设备位置" :error="fields.location" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.location" maxlength="255" /></FormField>
          <FormField label="安装日期" :error="fields.installedOn" v-slot="{ id: field }"><input :id="field" v-model="draft.installedOn" type="date" /></FormField>
          <FormField label="序列号" :error="fields.serialNo" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.serialNo" maxlength="100" /></FormField>
          <FormField label="设备状态" :error="fields.status" v-slot="{ id: field }">
            <select :id="field" v-model="draft.status">
              <option v-for="(label, value) in deviceStatuses" :key="value" :value="value">{{ label }}</option>
            </select>
          </FormField>
          <FormField label="IP 地址" hint="多个 IPv4 或 IPv6 地址用中文或英文逗号分隔" wide :error="fields.ipAddresses"
            v-slot="{ id: field, descriptionId }">
            <textarea :id="field" v-model.trim="draft.ipAddresses" :aria-describedby="descriptionId" maxlength="4096" rows="2" />
          </FormField>
          <FormField label="质保时长" :error="fields.warrantyDuration" v-slot="{ id: field }">
            <input :id="field" :value="draft.warrantyDuration" type="number" min="1" max="2147483647" step="1" @input="duration" />
          </FormField>
          <FormField label="质保单位" :error="fields.warrantyUnit" v-slot="{ id: field }">
            <select :id="field" v-model="draft.warrantyUnit">
              <option v-for="(label, value) in warrantyUnits" :key="value" :value="value">{{ label }}</option>
            </select>
          </FormField>
          <FormField label="质保约定依据" wide :error="fields.warrantyRuleSource" v-slot="{ id: field }">
            <input :id="field" v-model.trim="draft.warrantyRuleSource" maxlength="64" />
          </FormField>
          <FormField label="定制内容" wide :error="fields.customization" v-slot="{ id: field }">
            <textarea :id="field" v-model="draft.customization" maxlength="12000" rows="2" />
          </FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }">
            <textarea :id="field" v-model="draft.description" maxlength="12000" rows="3" />
          </FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="actions form-actions">
          <RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending">保存部署设备</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.integration-form { padding: 22px; }
.form-actions { justify-content: flex-end; margin-top: 18px; }
</style>
