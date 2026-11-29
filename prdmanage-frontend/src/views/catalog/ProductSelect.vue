<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { ElSelect, ElOption } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { catalogApi, type Product, type ProductType } from '../../api/catalog'

type Option = Pick<Product, 'id' | 'name' | 'productNo'>
const props = defineProps<{ type: ProductType; selected?: Option; label?: string; id?: string; disabled?: boolean; teleported?: boolean }>()
const value = defineModel<string>({ required: true })
const loaded = ref<Option[]>([])
const options = computed(() => !props.selected || loaded.value.some(row => row.id === props.selected?.id)
  ? loaded.value : [props.selected, ...loaded.value])
const loading = ref(false)
const failed = ref(false)
let sequence = 0

async function search(q = '') {
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    const response = await catalogApi.products({ q: q.trim() || undefined, productType: props.type, pageSize: 20 })
    if (current === sequence) loaded.value = response.items
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}
onMounted(() => { void search() })
</script>
<template>
  <ElSelect :id="id" :model-value="value" :aria-label="label ?? '选择产品'" filterable remote clearable
    :remote-method="search" :loading="loading" :disabled="disabled" :teleported="teleported ?? true"
    :no-data-text="failed ? '查询失败，重新输入可重试' : '没有匹配的产品'"
    placeholder="输入名称或编号检索" @update:model-value="value = $event || ''">
    <ElOption v-for="item in options" :key="item.id" :value="item.id" :label="item.productNo ? item.name + ' · ' + item.productNo : item.name" />
  </ElSelect>
</template>
