<script setup lang="ts">
import { supportLabels } from '../../api/supportTypes'
import type { PresalesDetail, PresalesSupport } from '../../api/presales'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import RecordLink from '../../components/common/RecordLink.vue'
import { formatTime } from '../../utils/format'
import { issueAssociations } from '../issue/presentation'
import { presalesStatuses } from './presentation'

defineProps<{ support: PresalesSupport | PresalesDetail }>()
</script>

<template>
  <dl class="record-details">
    <dt>{{ supportLabels[support.workflowType] }}编号</dt><dd class="mono">{{ support.supportNo }}</dd>
    <dt>{{ supportLabels[support.workflowType] }}名称</dt><dd>{{ support.title }}</dd>
    <dt>处理状态</dt><dd><BusinessStatus :status="support.status" :labels="presalesStatuses" /></dd>
    <dt>重要程度</dt><dd>{{ support.importanceLabel || '—' }}</dd>
    <dt>紧急程度</dt><dd>{{ support.urgencyLabel || '—' }}</dd>
    <dt>责任人</dt><dd>{{ support.ownerNames || '—' }}</dd>
    <dt>关联研发项目</dt><dd>
      <RecordLink :to="support.rdProjectId ? '/rd-projects/' + support.rdProjectId : null" :label="support.rdProjectName" />
    </dd>
    <template v-for="association in issueAssociations" :key="association.id">
      <dt>{{ '关联' + association.label }}</dt>
      <dd><RecordLink :to="support[association.id] ? association.path + support[association.id] : null"
        :label="support[association.name]" /></dd>
    </template>
    <dt>提出人</dt><dd>{{ support.proposedBy ? support.proposerName || '—' : '来源未提供' }}</dd>
    <dt>提出日期</dt><dd>{{ support.proposedOn || '—' }}</dd>
    <dt>要求完成日期</dt><dd>{{ support.requiredCompletionDate || '—' }}</dd>
    <dt>预计完成日期</dt><dd>{{ support.expectedCompletionDate || '—' }}</dd>
    <dt>实际完成日期</dt><dd>{{ support.actualCompletionDate || '—' }}</dd>
    <template v-if="'assignedOn' in support">
      <dt>分配人</dt><dd>{{ support.assignerName || '—' }}</dd>
      <dt>分配日期</dt><dd>{{ support.assignedOn || '—' }}</dd>
      <dt>解决人</dt><dd>{{ support.resolverName || '—' }}</dd>
      <dt>解决日期</dt><dd>{{ support.resolvedOn || '—' }}</dd>
      <dt>关闭人</dt><dd>{{ support.closerName || '—' }}</dd>
      <dt>关闭日期</dt><dd>{{ support.closedOn || '—' }}</dd>
    </template>
    <dt>更新时间</dt><dd>{{ formatTime(support.updateTime) }}</dd>
  </dl>
</template>
