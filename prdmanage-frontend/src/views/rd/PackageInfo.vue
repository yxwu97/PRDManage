<script setup lang="ts">
import type { TaskPackage } from '../../api/rd'
import RecordLink from '../../components/common/RecordLink.vue'

defineProps<{ item: TaskPackage }>()
</script>

<template>
  <dl class="record-details">
    <dt>任务包编号</dt><dd class="mono">{{ item.packageNo }}</dd>
    <dt>任务包名称</dt><dd>{{ item.name }}</dd>
    <dt>研发项目</dt><dd><RecordLink :to="`/rd-projects/${item.projectId}?tab=tasks`" :label="item.projectName" /></dd>
    <dt>下达人</dt><dd>{{ item.issuedByName || '—' }}</dd>
    <dt>下达日期</dt><dd>{{ item.issuedOn || '—' }}</dd>
    <dt>截止日期</dt><dd>{{ item.dueDate || '—' }}</dd>
    <dt>任务数</dt><dd>{{ item.taskCount }}</dd>
    <dt>已完成任务</dt><dd>{{ item.completedCount }}</dd>
    <dt>未完成任务</dt><dd>{{ item.uncompletedCount }}</dd>
    <dt>来源说明</dt><dd>{{ item.sourceDescription || '—' }}</dd>
    <dt>包说明</dt><dd>{{ item.description || '—' }}</dd>
  </dl>
</template>
