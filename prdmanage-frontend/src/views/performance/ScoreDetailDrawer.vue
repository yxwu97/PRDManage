<script setup lang="ts">
import { onMounted, ref, shallowRef } from 'vue'
import { performanceApi, type PerformanceRow, type ScoreDetail } from '../../api/performance'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { issueStatuses } from '../issue/presentation'

const props = defineProps<{ person: PerformanceRow; month: string; from: string }>()
const open = defineModel<boolean>({ required: true })
const detail = shallowRef<ScoreDetail>()
const loading = ref(false)
const failure = ref('')

async function load() {
  loading.value = true
  failure.value = ''
  try {
    detail.value = await performanceApi.scoreDetail(props.person.userId, props.month)
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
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
            <small class="muted">逐单累计，每逾期一天扣 0.5 分</small></dd>
          <dt>无逾期奖励</dt>
          <dd>+{{ detail.noOverdueBonus.toFixed(1) }}
            <small class="muted">当月至少完成一单，且无逾期时加 5 分</small></dd>
          <dt>申请超量加分</dt>
          <dd>+{{ detail.applicationBonus.toFixed(1) }}
            <small class="muted">超过 30 单后每满 5 单加 1 分，最多加 5 分</small></dd>
          <dt>考核得分</dt><dd><strong>{{ detail.score.toFixed(1) }}</strong><small class="muted">最低为 0 分</small></dd>
        </dl>
        <section class="score-penalties">
          <h3>逐单逾期扣分</h3>
          <p v-if="!detail.penalties.length" class="muted">暂无逾期扣分记录</p>
          <div v-else class="table-scroll">
            <table class="list-table performance-drawer-table">
              <thead>
                <tr>
                  <th scope="col" class="table-title">工单</th><th scope="col" class="table-status">状态</th>
                  <th scope="col" class="table-date">预计完成日期</th><th scope="col" class="table-date">有效关闭日期</th>
                  <th scope="col" class="table-days">逾期天数</th><th scope="col" class="table-deduction">扣分</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in detail.penalties" :key="item.id">
                  <td class="table-title">
                    <RouterLink class="text-button" :to="{ name: 'issue-detail', params: { id: item.id }, query: { from } }">{{ item.title }}</RouterLink>
                    <small class="muted">{{ item.issueNo }}</small>
                  </td>
                  <td><BusinessStatus :status="item.status" :labels="issueStatuses" /></td>
                  <td class="table-date">{{ item.expectedCompletionDate ?? '—' }}</td>
                  <td class="table-date">{{ item.effectiveCloseDate ?? '—' }}</td>
                  <td class="table-days">{{ item.overdueDays }}</td>
                  <td class="table-deduction">{{ item.deduction.toFixed(1) }}</td>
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
.score-penalties { margin-top: 18px; }
.score-penalties h3 { margin: 0 0 10px; font-size: 14px; }
</style>

<style scoped src="./performance-drawer-table.css"></style>
