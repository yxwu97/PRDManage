<script setup lang="ts">
import { useScoreDetail } from './useScoreDetail'
import { performanceApi, type PerformancePenalty, type ScoreAdjustmentItem, type ScoreDetail } from '../../api/performance'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useSessionStore } from '../../stores/session'
import { issueStatuses } from '../issue/presentation'
import { adjustmentModuleLabels, formatAdjustmentScore } from '../performanceAdjustment/presentation'

const props = defineProps<{ person: { userId: string }; month: string; from: string }>()
const open = defineModel<boolean>({ required: true })
const session = useSessionStore()
const emit = defineEmits<{ scopeChange: [] }>()
const { detail, loading, failure, load } = useScoreDetail(
  signal => performanceApi.scoreDetail(props.person.userId, props.month, signal),
  () => emit('scopeChange'),
)

function businessLabel(item: ScoreAdjustmentItem) {
  if (item.moduleType === 'OTHER') return '—'
  if (item.businessReadable && item.businessName) return item.businessName
  return item.businessNo || '关联业务无权查看'
}

function canAdjust(score: ScoreDetail, item: PerformancePenalty) {
  return !session.user?.legacyLastMonth && score.adjustmentScopeAllowed && session.can('PERFORMANCE_ADJUSTMENT', item.adjustmentId ? 'EDIT' : 'CREATE')
}

function adjustmentForm(score: ScoreDetail, item: PerformancePenalty) {
  const context = { step: '4', from: props.from }
  return item.adjustmentId
    ? { name: 'performance-adjustment-edit', params: { id: item.adjustmentId }, query: context }
    : { name: 'performance-adjustment-new', query: {
      ...context, month: score.month, moduleType: 'ISSUE', userId: score.userId, businessId: item.id,
    } }
}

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
            <small class="muted">按当月 1 号起算逐单累计，每逾期一天扣 0.5 分</small></dd>
          <dt>无逾期奖励</dt>
          <dd>+{{ detail.noOverdueBonus.toFixed(1) }}
            <small class="muted">当月至少完成一单，且无逾期时加 5 分</small></dd>
          <dt>申请超量加分</dt>
          <dd>+{{ detail.applicationBonus.toFixed(1) }}
            <small class="muted">超过 30 单后每满 5 单加 1 分，最多加 5 分</small></dd>
          <dt>考核得分</dt><dd><strong>{{ detail.score.toFixed(1) }}</strong><small class="muted">最低为 0 分</small></dd>
          <dt>绩效调整</dt><dd>{{ formatAdjustmentScore(detail.adjustmentScore) }}</dd>
          <dt>最终得分</dt>
          <dd><strong>{{ detail.finalScore.toFixed(1) }}</strong>
            <small class="muted">原始分 + 绩效调整，最低 0.0 分，最高 {{ detail.maxFinalScore.toFixed(1) }} 分</small></dd>
        </dl>
        <section class="score-records">
          <h3>逐单逾期扣分</h3>
          <p v-if="!detail.penalties.length" class="muted">暂无逾期扣分记录</p>
          <div v-else class="table-scroll">
            <table class="list-table performance-drawer-table score-penalty-table">
              <thead>
                <tr>
                  <th scope="col" class="table-title">工单</th><th scope="col" class="table-status">状态</th>
                  <th scope="col" class="table-date">预计完成日期</th><th scope="col" class="table-date">实际完成日期</th>
                  <th scope="col" class="table-days">逾期天数</th><th scope="col" class="table-deduction">扣分</th>
                  <th scope="col" class="table-score">绩效调整</th><th scope="col" class="table-note">扣分说明</th>
                  <th scope="col" class="table-action">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in detail.penalties" :key="item.id">
                  <td class="table-title">
                    <span v-if="session.user?.legacyLastMonth">{{ item.title }}</span><RouterLink v-else class="text-button" :to="{ name: 'issue-detail', params: { id: item.id }, query: { from } }">{{ item.title }}</RouterLink>
                    <small class="muted">{{ item.issueNo }}</small>
                  </td>
                  <td><BusinessStatus :status="item.status" :labels="issueStatuses" /></td>
                  <td class="table-date">{{ item.expectedCompletionDate ?? '—' }}</td>
                  <td class="table-date">{{ item.actualCompletionDate ?? '—' }}</td>
                  <td class="table-days">{{ item.overdueDays }}</td>
                  <td class="table-deduction">{{ item.deduction.toFixed(1) }}</td>
                  <td class="table-score">
                    <RouterLink v-if="item.adjustmentScore !== null && detail.adjustmentsVisible && item.adjustmentId"
                      class="text-button" :to="{ name: 'performance-adjustment-detail', params: { id: item.adjustmentId }, query: { from } }">
                      {{ formatAdjustmentScore(item.adjustmentScore) }}
                    </RouterLink>
                    <template v-else>{{ item.adjustmentScore === null ? '—' : formatAdjustmentScore(item.adjustmentScore) }}</template>
                  </td>
                  <td class="table-note">{{ item.deductionNote }}</td>
                  <td class="table-action">
                    <RouterLink v-if="canAdjust(detail, item)" class="text-button" :to="adjustmentForm(detail, item)">绩效调整</RouterLink>
                    <template v-else>—</template>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section class="score-records">
          <h3>当月绩效调整记录</h3>
          <p class="muted">本维度计入需求与 BUG、售前技术支持及其他调整。研发项目调整计入研发任务考核。</p>
          <p v-if="detail.adjustmentCount === 0" class="muted">暂无绩效调整记录</p>
          <p v-else-if="!detail.adjustmentsVisible" class="muted">
            当月共有 {{ detail.adjustmentCount }} 笔绩效调整已计入汇总，当前账号无该人员绩效调整明细查看权限
          </p>
          <div v-else class="table-scroll">
            <table class="list-table performance-drawer-table score-adjustment-table">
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
                  <td class="table-title">{{ businessLabel(item) }}</td>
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
.performance-drawer-table.score-penalty-table { min-width: 1000px; }
.score-penalty-table th.table-action { width: 88px; }
.performance-drawer-table.score-adjustment-table { min-width: 840px; }
</style>

<style scoped src="./performance-drawer-table.css"></style>
