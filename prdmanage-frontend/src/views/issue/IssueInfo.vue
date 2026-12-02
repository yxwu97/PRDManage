<script setup lang="ts">
import type { Issue, IssueDetail } from '../../api/issue'
import RecordLink from '../../components/common/RecordLink.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { formatTime } from '../../utils/format'
import { issueAssociations, issueStatuses, issueTypes, issueWorkOrderFields } from './presentation'
defineProps<{ issue: Issue | IssueDetail }>()
</script>
<template>
  <dl class="record-details">
    <dt>工单编号</dt><dd class="mono">{{ issue.issueNo }}</dd>
    <dt>标题</dt><dd>{{ issue.title }}</dd>
    <dt>类型</dt><dd>{{ issueTypes[issue.type] }}</dd>
    <dt>状态</dt><dd><BusinessStatus :status="issue.status" :labels="issueStatuses" /></dd>
    <dt>优先级</dt><dd>{{ issue.priorityLabel || '—' }}</dd>
    <dt>重要程度</dt><dd>{{ issue.importanceLabel || '—' }}</dd>
    <dt>紧急程度</dt><dd>{{ issue.urgencyLabel || '—' }}</dd>
    <template v-if="issue.type === 'BUG'"><dt>产品模块</dt><dd>{{ issue.moduleLabel || '未归类' }}</dd></template>
    <dt>责任人</dt><dd>{{ issue.ownerNames || '—' }}</dd>
    <dt>关联研发项目</dt><dd><RecordLink :to="issue.rdProjectId ? '/rd-projects/' + issue.rdProjectId : null" :label="issue.rdProjectName" /></dd>
    <template v-for="association in issueAssociations" :key="association.id">
      <dt>{{ '关联' + association.label }}</dt>
      <dd><RecordLink :to="issue[association.id] && issue[association.name] ? association.path + issue[association.id] : null" :label="issue[association.name]" /></dd>
    </template>
    <dt>提出人</dt><dd>{{ issue.proposerName }}</dd>
    <dt>提出日期</dt><dd class="mono issue-date">{{ issue.proposedOn || '—' }}</dd>
    <dt>要求完成日期</dt><dd class="mono issue-date">{{ issue.requiredCompletionDate || '—' }}</dd>
    <dt>预计完成日期</dt><dd class="mono issue-date">{{ issue.expectedCompletionDate || '—' }}</dd>
    <dt class="actual-date-label">实际完成日期</dt><dd class="mono issue-date">{{ issue.actualCompletionDate || '—' }}</dd>
    <dt>关闭日期</dt><dd class="mono issue-date">{{ issue.closedOn || '—' }}</dd>
    <template v-if="'hasOaSource' in issue">
      <template v-for="item in issueWorkOrderFields" :key="item.name">
        <template v-if="item.name !== 'requiredCompletionDate' && item.name !== 'expectedCompletionDate'">
          <dt>{{ item.label }}</dt><dd>{{ issue[item.name] || '—' }}</dd>
        </template>
      </template>
    </template>
    <dt>更新时间</dt><dd>{{ formatTime(issue.updateTime) }}</dd>
  </dl>
</template>
<style scoped>
.record-details .issue-date { white-space: nowrap; }
.issue-summary .actual-date-label { grid-column: 1; }
</style>
