<script setup lang="ts">
import { ref } from 'vue'
import type { CommentTarget } from '../../api/comment'
import type { CollaborationTarget } from '../../api/commentCenter'
import FormField from '../../components/common/FormField.vue'
import TargetPicker from './TargetPicker.vue'
import { typeLabels } from './presentation'

const props = defineProps<{ fixed?: boolean; disabled?: boolean; fields?: Record<string, string> }>()
const model = defineModel<CollaborationTarget | null>({ required: true })
const type = ref<CommentTarget | ''>(model.value?.targetType ?? '')
function changeType() {
  if (!props.fixed) model.value = null
}
</script>
<template>
  <FormField label="对象类型" required :error="fields?.targetType" v-slot="{ id }">
    <input v-if="fixed" :id="id" :value="model ? typeLabels[model.targetType] : ''" readonly />
    <select v-else :id="id" v-model="type" :disabled="disabled" required @change="changeType">
      <option value="">请选择对象类型</option>
      <option v-for="(label, value) in typeLabels" :key="value" :value="value">{{ label }}</option>
    </select>
  </FormField>
  <FormField label="关联对象" required :error="fields?.targetId" v-slot="{ id }">
    <input v-if="fixed" :id="id" :value="model?.name ?? ''" readonly />
    <TargetPicker v-else-if="type" :id="id" v-model="model" :type="type" :disabled="disabled" />
    <input v-else :id="id" placeholder="请先选择对象类型" disabled />
  </FormField>
</template>
