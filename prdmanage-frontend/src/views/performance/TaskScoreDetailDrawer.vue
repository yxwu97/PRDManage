<script setup lang="ts">
import { useScoreDetail } from './useScoreDetail'
import { performanceApi } from '../../api/performance'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import type { EntityId } from '../../utils/decimalString'
import { adjustmentBusinessLabel, adjustmentModuleLabels, formatAdjustmentScore } from '../performanceAdjustment/presentation'
import { taskStatuses } from '../rd/presentation'

import { useSessionStore } from '../../stores/session'

const session = useSessionStore()
const props = defineProps<{ userId: EntityId; month: string; from: string }>()
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ scopeChange: [] }>()
const { detail, loading, failure, load } = useScoreDetail(
  signal => performanceApi.taskScoreDetail(props.userId, props.month, signal),
  () => emit('scopeChange'),
)

</script>

<template>
  <DetailsDrawer v-model="open" title="考核得分明细">
    <LoadFeedback :loading="loading" :failure="failure" @retry="load">
      <template v-if="detail">
        <p class="muted score-context">{{ detail.displayName }} · {{ detail.month }}（统计截止 {{ detail.statEndDate }}）</p>
        <dl class="record-details score-decomposition">
          <dt>基础分</dt><dd>{{ detail.baseScore.toFixed(1) }}</dd>
          <dt>逾期扣分</dt>
          <dd>{{ detail.overdueDeduction ? '−' : '' }}{{ detail.overdueDeduction.toFixed(1) }}
            <small class="muted">本月累计逾期 {{ detail.overdueDays }} 天，每天扣 0.5 分</small></dd>
          <dt>考核得分</dt><dd><strong>{{ detail.score.toFixed(1) }}</strong><small class="muted">最低为 0 分</small></dd>
          <dt>绩效调整</dt><dd>{{ formatAdjustmentScore(detail.adjustmentScore) }}</dd>
          <dt>最终得分</dt>
          <dd><strong>{{ detail.finalScore.toFixed(1) }}</strong>
            <small class="muted">考核得分 + 绩效调整，最低 0.0 分，最高 {{ detail.maxFinalScore.toFixed(1) }} 分</small></dd>
        </dl>
        <section class="score-records">
          <h3>逐任务逾期扣分</h3>
          <p v-if="!detail.tasksVisible" class="muted">当前账号无研发任务查看权限</p>
          <p v-else-if="!detail.penalties.length" class="muted">暂无逾期扣分记录</p>
          <div v-else class="table-scroll">
            <table class="list-table performance-drawer-table task-penalty-table">
              <thead>
                <tr>
                  <th scope="col" class="table-title">任务</th><th scope="col" class="table-status">当前状态</th>
                  <th scope="col" class="table-date">预计完成日期</th><th scope="col" class="table-date">实际完成日期</th>
                  <th scope="col" class="table-days">逾期天数</th><th scope="col" class="table-deduction">扣分</th>
                  <th scope="col" class="table-note">扣分说明</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in detail.penalties" :key="item.id">
                  <td class="table-title">
                    <span v-if="session.user?.legacyLastMonth">{{ item.name }}</span><RouterLink v-else class="text-button" :to="{ name: 'task-detail', params: { id: item.id }, query: { from } }">
                      {{ item.name }}
                    </RouterLink>
                    <small class="muted">{{ item.taskNo }}</small>
                  </td>
                  <td class="task-status">
                    <BusinessStatus :status="item.status" :labels="taskStatuses" />
                    <BusinessStatus v-if="item.archived" :status="item.status" :labels="taskStatuses" archived />
                  </td>
                  <td class="table-date">{{ item.plannedEndDate ?? '—' }}</td>
                  <td class="table-date">{{ item.actualEndDate ?? '—' }}</td>
                  <td class="table-days">{{ item.overdueDays }}</td>
                  <td class="table-deduction">{{ item.deduction.toFixed(1) }}</td>
                  <td class="table-note">{{ item.deductionNote }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section class="score-records">
          <h3>当月绩效调整记录</h3>
          <p class="muted">本维度计入当月研发项目绩效调整。</p>
          <p v-if="detail.adjustmentCount === 0" class="muted">暂无绩效调整记录</p>
          <p v-else-if="!detail.adjustmentsVisible" class="muted">
            当月共有 {{ detail.adjustmentCount }} 笔绩效调整已计入汇总，当前账号无该人员绩效调整明细查看权限
          </p>
          <div v-else class="table-scroll">
            <table class="list-table performance-drawer-table task-adjustment-table">
              <thead>
                <tr>
                  <th scope="col" class="table-module">考核模块</th>
                  <th scope="col" class="table-title">业务名称</th>
                  <th scope="col" class="table-score">调整分值</th>
                  <th scope="col" class="table-note">调整说明</th>
                  <th scope="col" class="table-person">调整人</th>
                  <th scope="col" class="table-date">调整日期</th>
                  <th scope="col" class="table-action">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in detail.adjustments" :key="item.id">
                  <td>{{ adjustmentModuleLabels[item.moduleType] }}</td>
                  <td class="table-title">{{ adjustmentBusinessLabel(item) }}</td>
                  <td class="table-score">{{ formatAdjustmentScore(item.adjustmentScore) }}</td>
                  <td class="table-note">{{ item.description }}</td>
                  <td class="table-person">{{ item.adjustedByName }}</td>
                  <td class="table-date">{{ item.adjustedOn }}</td>
                  <td class="table-action">
                    <RouterLink class="text-button"
                      :to="{ name: 'performance-adjustment-detail', params: { id: item.id }, query: { from } }">详情</RouterLink>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </template>
    </LoadFeedback>
  </DetailsDrawer>
</template>

<style scoped>
.score-context { margin-top: 0; overflow-wrap: anywhere; }
.score-decomposition dd { font-variant-numeric: tabular-nums; }
.score-decomposition small { display: block; margin-top: 3px; }
.score-records { margin-top: 18px; }
.score-records h3 { margin: 0 0 10px; font-size: 14px; }
.performance-drawer-table.task-penalty-table { min-width: 860px; }
.performance-drawer-table.task-adjustment-table { min-width: 840px; }
.task-status :deep(.status-label) { display: flex; }
.task-status :deep(.status-label + .status-label) { margin-top: 4px; }
</style>

<style scoped src="./performance-drawer-table.css"></style>
