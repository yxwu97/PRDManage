<script setup lang="ts">
import type { AdjustmentValue, ReviewAdjustmentDetail } from '../../api/monthlyReview'
import { difference, points, valueLabel } from './adjustments'

withDefaults(defineProps<{
  before: AdjustmentValue | null
  after: AdjustmentValue | null
  scoreDelta?: number | null
  totalDelta?: number | null
  scoringMode?: ReviewAdjustmentDetail['scoringMode']
  showTotals?: boolean
  fromRevision?: ReviewAdjustmentDetail['fromRevision']
  toRevision?: ReviewAdjustmentDetail['toRevision']
  origin?: ReviewAdjustmentDetail['origin']
}>(), { showTotals: true })
</script>
<template>
  <div v-if="before && after" class="impact">
    <strong v-if="fromRevision && toRevision" class="change-heading">
      最近一次调整 · 月表版本 {{ fromRevision }} → {{ toRevision }}
      <span v-if="origin"> · {{ origin === 'SHEET' ? '月表整组' : '绩效调整清单' }}</span>
    </strong>
    <p>本条调整　{{ valueLabel(before) }} → {{ valueLabel(after) }}</p>
    <p v-if="(before.scoringMode ?? after.scoringMode ?? scoringMode) === 'RECORD_ONLY'">仅登记，不计分。单项与月度总分不变。</p>
    <template v-else-if="showTotals !== false">
      <p v-if="before.score != null && after.score != null">
        单项得分　{{ before.score }} → {{ after.score }}（{{ difference(before.score, after.score) }}）
      </p>
      <p v-else-if="scoreDelta != null">单项变化　{{ points(scoreDelta) }}</p>
      <p v-if="before.total != null && after.total != null">
        月度总分　{{ before.total }} → {{ after.total }}（{{ difference(before.total, after.total) }}）
      </p>
      <p v-else-if="totalDelta != null">总分变化　{{ points(totalDelta) }}</p>
      <p v-if="after.baselineScore != null && after.score != null">
        单项变化　规则或事实更新 {{ difference(before.score, after.baselineScore) }}，整组事项 {{ difference(after.baselineScore, after.score) }}
      </p>
      <p v-if="after.baselineTotal != null && after.total != null">
        总分变化　规则或事实更新 {{ difference(before.total, after.baselineTotal) }}，整组事项 {{ difference(after.baselineTotal, after.total) }}
      </p>
    </template>
  </div>
</template>
<style scoped>
.impact { display: grid; gap: 6px; font-variant-numeric: tabular-nums; }
.impact p { margin: 0; }
.change-heading { padding-top: 12px; border-top: 1px solid var(--border); overflow-wrap: anywhere; }
</style>
