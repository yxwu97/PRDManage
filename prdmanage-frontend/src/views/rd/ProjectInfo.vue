<script setup lang="ts">
import type { Project } from '../../api/rd'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { developmentTypes, projectSizes, projectStatuses, projectTypes } from './presentation'
defineProps<{ project: Project; parentName?: string }>()
</script>
<template>
  <dl class="record-details">
    <dt>项目编号</dt><dd class="mono">{{ project.projectNo }}</dd>
    <dt>项目名称</dt><dd>{{ project.name }}</dd>
    <dt>状态</dt><dd><BusinessStatus :status="project.status" :labels="projectStatuses" :archived="project.archived" /></dd>
    <dt>项目类型</dt><dd>{{ projectTypes[project.projectType] }}</dd>
    <dt>需求类型</dt><dd>{{ developmentTypes[project.developmentType] }}</dd>
    <dt>项目规模</dt><dd>{{ projectSizes[project.projectSize] }}</dd>
    <dt>上级项目</dt><dd><RouterLink v-if="project.parentId" class="text-button" :to="'/rd-projects/' + project.parentId">{{ parentName || '查看上级项目' }}</RouterLink><span v-else>—</span></dd>
    <dt>项目负责人</dt><dd>{{ project.managerName || '—' }}</dd>
    <dt>开始日期</dt><dd>{{ project.startDate || '—' }}<span v-if="project.startedLate" class="flag">晚于预计完成日期</span></dd>
    <dt>预计完成</dt><dd>{{ project.plannedEndDate || '—' }}</dd>
    <dt>实际完成</dt><dd>{{ project.actualEndDate || '—' }}</dd>
    <dt>说明</dt><dd>{{ project.description || '—' }}</dd>
  </dl>
</template>
<style scoped>
.flag { color: var(--warning); margin-inline: 8px; }
</style>
