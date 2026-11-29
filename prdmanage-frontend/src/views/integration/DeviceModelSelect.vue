<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { catalogApi, type Device } from '../../api/catalog'

type ModelOption = Pick<Device, 'id' | 'name' | 'modelNo'>
const props = defineProps<{ id?: string; selected?: ModelOption }>()
const value = defineModel<string>({ required: true })
const loaded = ref<ModelOption[]>([])
const options = computed(() => props.selected && !loaded.value.some(row => row.id === props.selected?.id)
  ? [props.selected, ...loaded.value] : loaded.value)
const loading = ref(false)
const failed = ref(false)
let query = 0

async function search(q = '') {
  const current = ++query
  loading.value = true
  failed.value = false
  try {
    const page = await catalogApi.devices({ q: q.trim() || undefined, pageSize: 20 })
    if (current === query) loaded.value = page.items
  } catch {
    if (current === query) failed.value = true
  } finally {
    if (current === query) loading.value = false
  }
}
onMounted(() => { void search() })
</script>
<template>
  <ElSelect :id="id" :model-value="value" aria-label="设备型号" filterable remote clearable
    :remote-method="search" :loading="loading" :no-data-text="failed ? '查询失败，重新输入可重试' : '没有匹配的型号'"
    placeholder="输入名称或型号检索" @update:model-value="value = $event || ''">
    <ElOption v-for="item in options" :key="item.id" :value="item.id" :label="item.modelNo ? item.name + ' · ' + item.modelNo : item.name" />
  </ElSelect>
</template>
