<script setup lang="ts">
import { computed, ref } from 'vue'
import type { IssueMonthly } from '../../api/overview'
import TrendLineChart from './TrendLineChart.vue'

const props = withDefaults(defineProps<{
  points: IssueMonthly[]
  showEmpty?: boolean
  caption?: string
  modeLabel?: string
  emptyText?: string
}>(), { caption: '近 12 个月工单数', modeLabel: '工单同比方式', emptyText: '暂无工单同比数据' })
const cumulative = ref(false)
const empty = computed(() => props.showEmpty && !props.points.some(point => point.count || point.previousCount))
const labels = computed(() => props.points.map(point => ({ label: point.month, axisLabel: point.month })))
const series = computed(() => [
  {
    key: 'CURRENT',
    label: cumulative.value ? '本期累计' : '本期',
    values: seriesValues('count'),
    details: props.points.map(point => '截至 ' + point.throughDate),
  },
  {
    key: 'PREVIOUS',
    label: cumulative.value ? '去年同期累计' : '去年同期',
    values: seriesValues('previousCount'),
    details: props.points.map(point => '截至 ' + point.previousThroughDate),
  },
])

function seriesValues(key: 'count' | 'previousCount') {
  if (!cumulative.value) return props.points.map(point => point[key])
  let total = 0
  return props.points.map(point => {
    total += point[key]
    return total
  })
}
</script>

<template>
  <section class="trend-chart issue-monthly-chart" :aria-label="caption">
    <header class="trend-chart-heading">
      <h3>{{ caption }}</h3>
      <div class="actions trend-modes" role="group" :aria-label="modeLabel">
        <button type="button" class="button" :aria-pressed="!cumulative" @click="cumulative = false">每月对比</button>
        <button type="button" class="button" :aria-pressed="cumulative" @click="cumulative = true">累计对比</button>
      </div>
    </header>
    <p v-if="empty" class="overview-empty">{{ emptyText }}</p>
    <template v-else>
      <p class="trend-note"><template v-if="cumulative">从窗口首月起累计 · </template>单位为条 · 当月截至今日</p>
      <TrendLineChart :caption="caption" :labels="labels" :series="series" unit="条" />
    </template>
  </section>
</template>

<style scoped src="./overview.css"></style>
