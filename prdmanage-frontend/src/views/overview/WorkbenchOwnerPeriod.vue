<script setup lang="ts">
import { computed } from 'vue'
import type { PeriodIssueOwner } from '../../api/overview'

const props = defineProps<{ rows: PeriodIssueOwner[]; label: string }>()
const ownerTotal = (owner: PeriodIssueOwner) => owner.completedCount + owner.incompleteCount
const people = computed(() => props.rows.slice().sort((left, right) => ownerTotal(right) - ownerTotal(left)))
const max = computed(() => Math.max(1, people.value[0] ? ownerTotal(people.value[0]) : 0))
const width = (count: number) => count / max.value * 100 + '%'
</script>

<template>
  <template v-if="people.length">
    <div class="chart-legend">
      <span><i class="legend-dot" aria-hidden="true" />已完成</span>
      <span><i class="legend-dot stacked-open" aria-hidden="true" />未完成</span>
    </div>
    <div class="overview-table-scroll workbench-owners" role="region" :aria-label="label" tabindex="0">
      <table class="overview-table owner-counts">
        <thead><tr><th scope="col" class="table-name">责任人</th><th scope="col" class="stacked-cell">任务量</th>
          <th scope="col">已完成</th><th scope="col">未完成</th></tr></thead>
        <tbody>
          <tr v-for="row in people" :key="row.userId ?? 'unassigned'">
            <td class="table-name"><span class="overview-owner-name">{{ row.displayName }}</span>
              <small v-if="row.userNo">{{ row.userNo }}</small></td>
            <td><div class="stacked-bar" aria-hidden="true">
              <i class="stacked-done" :style="{ width: width(row.completedCount) }" />
              <i class="stacked-open" :style="{ width: width(row.incompleteCount) }" />
            </div></td>
            <td>{{ row.completedCount }}</td><td>{{ row.incompleteCount }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </template>
  <p v-else class="overview-empty">所选期间暂无记录</p>
</template>

<style scoped src="./overview.css"></style>
<style scoped src="./workbench-progress.css"></style>
