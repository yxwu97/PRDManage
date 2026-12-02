<script setup lang="ts">
import { ref } from 'vue'
import type { Alert } from '../../api/overview'
import OwnerLinks from '../../components/common/OwnerLinks.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import type { EntityId } from '../../utils/decimalString'
import { alertLabels, alertLink, alertStatusLabel, categoryLabels } from './navigation'

defineProps<{ rows: Alert[]; from: string; businessDate: string; detailed?: boolean }>()
const personOpen = ref(false)
const personId = ref<EntityId | null>(null)
const detailDates = [
  { key: 'proposedOn', label: '申请日期' },
  { key: 'expectedCompletionDate', label: '预计完成日期' },
  { key: 'requiredCompletionDate', label: '要求完成日期' },
] as const

function showPerson(id: EntityId) {
  personId.value = id
  personOpen.value = true
}
</script>

<template>
  <div v-if="rows.length" class="overview-table-scroll" role="region" aria-label="预警列表" tabindex="0">
    <table class="overview-table alert-table" :class="{ 'alert-table-detailed': detailed }">
      <colgroup>
        <col class="alert-level-column">
        <col>
        <col class="alert-type-column">
        <col class="alert-owner-column">
        <template v-if="detailed">
          <col class="alert-status-column">
          <col class="alert-status-column">
          <col v-for="column in detailDates" :key="column.key" class="alert-date-column">
        </template>
        <col class="alert-date-column">
        <col class="alert-action-column">
      </colgroup>
      <thead>
        <tr>
          <th scope="col">预警</th>
          <th scope="col">对象 / 所属项目</th>
          <th scope="col">对象类型</th>
          <th scope="col">负责人</th>
          <template v-if="detailed">
            <th scope="col">优先级</th>
            <th scope="col">状态</th>
            <th v-for="column in detailDates" :key="column.key" scope="col">{{ column.label }}</th>
          </template>
          <th scope="col">到期日</th>
          <th scope="col">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="`${row.category}:${row.objectType}:${row.objectId}`">
          <td><strong v-if="row.superOverdue" class="late">超级预警</strong>
            <span v-else :class="{ late: row.category === 'OVERDUE' }">{{ categoryLabels[row.category] }}</span>
            <small v-if="row.overdueDays != null">逾期 {{ row.overdueDays }} 天</small>
            <small v-if="row.deviceCount != null">{{ row.deviceCount }} 台设备</small></td>
          <td class="alert-object"><RouterLink :to="alertLink(row, from, businessDate)">{{ row.title }}</RouterLink>
            <small>{{ row.code }}<template v-if="row.projectKey && row.objectType !== row.projectKey.targetType"> · {{ row.projectName }}</template>
              <template v-else-if="!row.projectKey"> · 无关联项目</template></small></td>
          <td class="alert-type">{{ alertLabels[row.objectType] }}</td>
          <td class="alert-owner">
            <span v-if="row.owners.length" :title="row.owners.map(owner => owner.displayName + ' (' + owner.userNo + ')').join('、')">
              <OwnerLinks v-if="detailed" :owners="row.owners" @select="showPerson" />
              <template v-else>{{ row.owners.map(owner => owner.displayName).join('、') }}</template>
            </span>
            <template v-else>{{ row.objectType === 'ISSUE' ? '未分派' : '—' }}</template>
          </td>
          <template v-if="detailed">
            <td class="alert-status">{{ row.priorityLabel || '—' }}</td>
            <td class="alert-status">{{ alertStatusLabel(row.objectType, row.status) }}</td>
            <td v-for="column in detailDates" :key="column.key" class="alert-date">
              <time v-if="row[column.key]" :datetime="row[column.key] ?? undefined">{{ row[column.key] }}</time>
              <template v-else>—</template>
            </td>
          </template>
          <td class="alert-date"><time :datetime="row.dueDate">{{ row.dueDate }}</time></td>
          <td class="alert-action"><RouterLink :to="alertLink(row, from, businessDate)">查看来源</RouterLink></td>
        </tr>
      </tbody>
    </table>
  </div>
  <p v-else class="overview-empty">暂无匹配预警</p>
  <PersonDetailDrawer v-if="detailed" v-model="personOpen" :user-id="personId" :from="from" />
</template>
<style scoped src="./overview.css"></style>
<style scoped>
.alert-table { table-layout: fixed; min-width: 780px; }
.alert-table-detailed { min-width: 1320px; }
.alert-level-column { width: 148px; }
.alert-type-column { width: 108px; }
.alert-owner-column { width: 18%; }
.alert-table-detailed .alert-owner-column { width: 150px; }
.alert-status-column { width: 92px; }
.alert-date-column { width: 116px; }
.alert-action-column { width: 92px; }
.alert-table td { vertical-align: top; }
.alert-table small { display: block; color: var(--muted); margin-top: 4px; }
.alert-object > a { display: block; }
.alert-object > a, .alert-object > small { max-width: 360px; }
.alert-object, .alert-owner, .alert-status { overflow-wrap: anywhere; }
.alert-type, .alert-date, .alert-action { white-space: nowrap; }
.alert-date { font-variant-numeric: tabular-nums; }
</style>
