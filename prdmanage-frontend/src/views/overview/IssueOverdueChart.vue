<script setup lang="ts">
import { computed } from 'vue'
import type { IssueDailySeries } from '../../api/overview'
import TrendLineChart from './TrendLineChart.vue'

const props = withDefaults(defineProps<{
  dailySeries: IssueDailySeries[]
  ownerLabels: Map<string, string>
  missingEndDateCount: number
  caption?: string
  missingEndDateDescription?: string
}>(), { caption: '近 30 天逾期工单', missingEndDateDescription: '已关闭工单缺少结束日期' })
const labels = computed(() => (props.dailySeries[0]?.points ?? []).map(point => ({
  label: point.date,
  axisLabel: point.date.slice(5),
})))
const series = computed(() => props.dailySeries.map(line => ({
  key: line.key,
  label: props.ownerLabels.get(line.key) ?? line.label,
  values: line.points.map(point => point.overdue),
})))
</script>

<template>
  <section class="trend-chart issue-overdue-chart" :aria-label="caption">
    <h3>{{ caption }}</h3>
    <p class="trend-note">当日仍逾期 · 单位为条</p>
    <p v-if="missingEndDateCount" class="trend-note">
      另有 {{ missingEndDateCount }} 条{{ missingEndDateDescription }}，未计入回算。
    </p>
    <TrendLineChart :caption="caption" :labels="labels" :series="series" unit="条" show-latest />
  </section>
</template>

<style scoped src="./overview.css"></style>
