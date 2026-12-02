<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import type { Project } from '../../api/rd'

defineProps<{ id?: string; projects: Project[]; placeholder?: string }>()
const model = defineModel<string>({ required: true })
</script>

<template>
  <ElSelect :id="id" :model-value="model" filterable clearable :placeholder="placeholder || '全部研发项目'"
    no-match-text="没有找到匹配项目" @update:model-value="value => { model = value || '' }">
    <ElOption v-for="project in projects" :key="project.id" :label="`${project.name} · ${project.projectNo}`" :value="project.id" />
  </ElSelect>
</template>
