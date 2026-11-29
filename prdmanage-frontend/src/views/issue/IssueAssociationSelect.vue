<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { catalogApi } from '../../api/catalog'
import { integrationApi } from '../../api/integration'
import ProductSelect from '../catalog/ProductSelect.vue'
import DeviceModelSelect from '../integration/DeviceModelSelect.vue'
import type { IssueAssociation } from './presentation'

type Option = { id: string; name: string; number: string }
const props = defineProps<{ association: IssueAssociation; id: string; name?: string | null }>()
const value = defineModel<string>({ required: true })
const kind = props.association.id
const productType = kind === 'softwareProductId' ? 'SOFTWARE' : 'HARDWARE'
const originalId = value.value
const original = ref<Option>()
const selected = computed(() => {
  if (original.value?.id === value.value) return original.value
  if (originalId && value.value === originalId && props.name) return { id: originalId, name: props.name, number: '' }
})
const projects = ref<Option[]>([])
const options = computed(() => selected.value && !projects.value.some(row => row.id === selected.value?.id)
  ? [selected.value, ...projects.value] : projects.value)
const loading = ref(false)
const failed = ref(false)
let sequence = 0

async function searchProjects(q = '') {
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    const page = await integrationApi.projects({ q: q.trim() || undefined, pageSize: 20 })
    if (current === sequence) projects.value = page.items.map(({ id, name, projectNo }) => ({ id, name, number: projectNo }))
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

async function loadOriginal(id: string) {
  if (kind === 'integrationProjectId') {
    const row = await integrationApi.project(id)
    return { id, name: row.name, number: row.projectNo }
  }
  if (kind === 'deviceModelId') {
    const row = await catalogApi.device(id)
    return { id, name: row.name, number: row.modelNo }
  }
  const row = await catalogApi.product(productType, id)
  return { id, name: row.name, number: row.productNo }
}

onMounted(() => {
  if (kind === 'integrationProjectId') void searchProjects()
  if (value.value && !props.name) {
    void loadOriginal(value.value).then(row => { original.value = row }).catch(() => { /* Options remain available through search. */ })
  }
})
</script>
<template>
  <ElSelect v-if="kind === 'integrationProjectId'" :id="id" :model-value="value" :aria-label="association.label"
    filterable remote clearable :remote-method="searchProjects" :loading="loading"
    :no-data-text="failed ? '查询失败，重新输入可重试' : '没有匹配的集成项目'"
    placeholder="输入名称或编号检索" @update:model-value="value = $event || ''">
    <ElOption v-for="item in options" :key="item.id" :value="item.id" :label="item.number ? item.name + ' · ' + item.number : item.name" />
  </ElSelect>
  <DeviceModelSelect v-else-if="kind === 'deviceModelId'" :id="id" v-model="value"
    :selected="selected ? { ...selected, modelNo: selected.number } : undefined" />
  <ProductSelect v-else :id="id" v-model="value" :type="productType" :label="association.label"
    :selected="selected ? { ...selected, productNo: selected.number } : undefined" />
</template>
