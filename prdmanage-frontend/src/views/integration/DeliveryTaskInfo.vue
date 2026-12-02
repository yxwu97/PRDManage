<script setup lang="ts">
import type { DeliveryTask } from '../../api/delivery'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { deliveryTaskStatuses } from './presentation'

defineProps<{ task: DeliveryTask }>()
</script>

<template>
  <dl class="record-details delivery-summary">
    <dt>任务编号</dt><dd class="mono">{{ task.taskNo }}</dd>
    <dt>集成项目</dt><dd>{{ task.projectName || '—' }}</dd>
    <dt>责任人</dt><dd>{{ task.ownerName || '—' }}</dd>
    <dt>状态</dt><dd><BusinessStatus :status="task.status" :labels="deliveryTaskStatuses" :archived="task.archived" /></dd>
    <dt>计划开始</dt><dd>{{ task.plannedStartDate || '—' }}</dd>
    <dt>预计完成</dt><dd :class="{ required: task.overdue }">{{ task.plannedEndDate || '—' }}</dd>
    <dt>实际开始</dt><dd>{{ task.actualStartDate || '—' }}</dd>
    <dt>实际完成</dt><dd>{{ task.actualEndDate || '—' }}</dd>
    <dt v-if="task.description">说明</dt><dd v-if="task.description" class="delivery-text">{{ task.description }}</dd>
    <dt v-if="task.deliverable">交付结果</dt><dd v-if="task.deliverable" class="delivery-text">{{ task.deliverable }}</dd>
  </dl>
</template>

<style scoped>
.delivery-summary { grid-template-columns: repeat(2, minmax(62px, max-content) minmax(80px, 1fr)); margin: 0; }
.delivery-text { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
