<script setup lang="ts">
import type { Task } from '../../api/rd'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import RecordLink from '../../components/common/RecordLink.vue'
import TaskPredecessors from './TaskPredecessors.vue'
import { taskStatuses } from './presentation'
defineProps<{ task: Task }>()
</script>
<template>
  <dl class="record-details">
    <dt>任务编号</dt><dd class="mono">{{ task.taskNo }}</dd>
    <dt>任务名称</dt><dd>{{ task.name }}</dd>
    <dt>顺序号</dt><dd class="mono">{{ task.sortOrder }}</dd>
    <dt>前置任务</dt><dd><TaskPredecessors :items="task.predecessors" /></dd>
    <dt>状态</dt><dd><BusinessStatus :status="task.status" :labels="taskStatuses" :archived="task.archived" /> <strong v-if="task.overdue" class="required">已逾期</strong></dd>
    <dt>研发项目</dt><dd><RecordLink :to="'/rd-projects/' + task.projectId + '?tab=tasks'" :label="task.projectName" /></dd>
    <dt>任务包</dt><dd>{{ task.packageName || '—' }}</dd>
    <dt>来源工单</dt><dd><RecordLink :to="task.sourceIssueId ? '/issues/' + task.sourceIssueId : null"
      :label="[task.sourceIssueNo, task.sourceIssueTitle].filter(Boolean).join(' ') || null" /></dd>
    <dt>责任人</dt><dd>{{ task.ownerNames || '—' }}</dd>
    <dt>协助人</dt><dd>{{ task.assistants.map(person => person.displayName).join('、') || '—' }}</dd>
    <dt>检查人</dt><dd>{{ task.reviewers.map(person => person.displayName).join('、') || '—' }}</dd>
    <dt>优先级</dt><dd>{{ task.priorityLabel || '—' }}</dd>
    <dt>预计开始</dt><dd>{{ task.plannedStartDate || '—' }}</dd>
    <dt>预计完成</dt><dd>{{ task.plannedEndDate || '—' }}</dd>
    <dt>实际开始</dt><dd>{{ task.actualStartDate || '—' }}</dd>
    <dt>实际完成</dt><dd>{{ task.actualEndDate || '—' }}</dd>
    <dt>任务说明</dt><dd>{{ task.description || '—' }}</dd>
    <dt>交付结果</dt><dd>{{ task.deliverable || '—' }}</dd>
  </dl>
</template>
