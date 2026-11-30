<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { useId } from 'vue'
import type { IssueOwnerOption } from '../../api/overview'
import { ownerLimit, totalKey, unassignedKey } from './useCockpitOwnerTrends'

defineProps<{
  label: string
  selection: string[]
  includeInactive: boolean
  ownerIds: string[]
  ownerOptions: IssueOwnerOption[]
  ownerLabels: Map<string, string>
}>()
defineEmits<{ selection: [values: string[]]; inactive: [checked: boolean] }>()
const controlId = useId()
</script>

<template>
  <div class="trend-toolbar">
    <p class="overview-date">按当前归属及已知日期回算</p>
    <div class="trend-filters">
      <label :for="controlId">趋势负责人</label>
      <ElSelect :id="controlId" class="trend-select" :aria-label="label"
        :model-value="selection" multiple filterable clearable collapse-tags collapse-tags-tooltip fit-input-width
        placeholder="选择负责人" @update:model-value="$emit('selection', $event)">
        <ElOption label="总数" :value="totalKey" />
        <ElOption label="未分派" :value="unassignedKey" />
        <ElOption v-for="owner in ownerOptions" :key="owner.userId" :label="ownerLabels.get(owner.userId)"
          :value="owner.userId" :title="ownerLabels.get(owner.userId)"
          :disabled="ownerIds.length >= ownerLimit && !selection.includes(owner.userId)" />
      </ElSelect>
      <label class="trend-inactive">
        <input type="checkbox" :checked="includeInactive" @change="$emit('inactive', ($event.target as HTMLInputElement).checked)" />
        显示已离职人员
      </label>
      <span v-if="ownerIds.length === ownerLimit" class="overview-date">已选 {{ ownerLimit }} 名负责人</span>
    </div>
  </div>
</template>

<style scoped>
.trend-toolbar { display: flex; justify-content: space-between; gap: 8px 16px; flex-wrap: wrap; align-items: center; padding: 12px 16px 0; }
.overview-date { margin: 0; color: var(--muted); }
.trend-filters { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 12px; width: min(100%, 520px); min-width: 0; }
.trend-select { flex: none; width: min(100%, 290px); }
.trend-select :deep(.el-select__input) { min-height: 0; }
.trend-inactive { display: inline-flex; align-items: center; gap: 5px; }
.trend-inactive input { min-height: 0; margin: 0; accent-color: var(--accent); }
</style>
