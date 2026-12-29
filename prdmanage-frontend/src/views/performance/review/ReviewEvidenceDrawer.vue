<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { monthlyReview, isReviewConflict, type ReviewEvent, type ReviewLine, type ReviewSheet, type ReviewEvidence } from '../../../api/monthlyReview'
import { describeError } from '../../../composables/useFormFeedback'
import ModalPanel from '../../../components/common/ModalPanel.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import ListPager from '../../../components/common/ListPager.vue'
import ReviewEventForm from './ReviewEventForm.vue'
import { eventKinds, noEventsText } from './reviewEvents'
import { checkReviewDenial, samePublication } from './reviewRefresh'

const trigger = document.activeElement
let request: AbortController | undefined
onUnmounted(() => {
  request?.abort()
  if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
})
const props = defineProps<{ month: string; sheet: ReviewSheet; line: ReviewLine; revision: string; statusText: string; editable: boolean; invalidated?: boolean }>()
const emit = defineEmits<{
  publication: [ReviewEvidence]; close: []; refresh: []; editing: [boolean]; saved: [revision: string]; history: [changeId: string]
}>()
const auto = ['SUPPORT','RD'].includes(props.line.indicator)
const evidence = ref<ReviewEvidence>()
const revised = props.sheet.ruleVersion === '3'
const leaderTask = revised && auto && props.sheet.roleCode?.endsWith('_LEAD')
const average = computed(() => leaderTask && evidence.value?.visibility === 'FULL' ? evidence.value.average : undefined)
const personalSum = computed(() => {
  const group = average.value
  if (!group?.count || group.participants.length !== group.count || group.participants.some(row => row.personalScore == null)) return null
  return group.participants.reduce((sum, row) => sum + Number(row.personalScore), 0)
})
const hasHistory = computed(() => evidence.value?.page.items.some(item => item.changeId))
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const saving = ref(false)
const failure = ref('')
const conflict = ref(false)
const editing = ref<ReviewEvent[]>()
watch(editing, value => emit('editing', !!value), { flush: 'sync' })
const kinds = eventKinds[props.line.indicator] ?? {}
async function load() {
  request?.abort()
  const { signal } = request = new AbortController()
  evidence.value = undefined
  loading.value = true
  failure.value = ''
  try {
    const result = await monthlyReview.evidence(props.month, props.sheet.userId, props.line.indicator, props.revision,
      page.value, size.value, props.sheet.periodVersion, signal)
    if (signal.aborted) return
    if (!samePublication(result, props.sheet)) {
      failure.value = '月表已更新，请刷新后重新查看依据。'
      conflict.value = true
      return
    }
    evidence.value = result
    emit('publication', result)
  } catch (e) {
    if (!signal.aborted) { checkReviewDenial(e); failure.value = describeError(e); conflict.value = isReviewConflict(e) }
  } finally { if (!signal.aborted) loading.value = false }
}
watch([page,size], load, { immediate: true })

function emptyMessage() {
  if (evidence.value?.visibility !== 'FULL') return '无可见记录'
  if (evidence.value.confirmedZero) return '已核实为零次'
  if (auto) {
    if (leaderTask) return '本人本项没有任务明细'
    if (props.line.reason || evidence.value.score == null) return '暂无可计分的任务明细'
    return props.line.indicator === 'SUPPORT' ? '本次没有可计分的技术支持任务' : '已核实为零单'
  }
  return noEventsText(props.line.indicator, evidence.value.score, evidence.value.confirmedZero)
}

async function edit() {
  if (!props.editable || loading.value || props.invalidated) return
  const { signal } = request = new AbortController()
  loading.value = true
  try {
    const group = await monthlyReview.eventGroup(props.month, props.sheet.userId, props.line.indicator,
      props.revision, props.sheet.periodVersion, signal)
    if (signal.aborted || props.invalidated) return
    if (evidence.value?.confirmedZero !== group.confirmedZero || evidence.value?.page.total !== group.events.length) {
      throw new Error('事件范围变化，请刷新后重新核对。')
    }
    editing.value = group.events
  } catch (e) {
    if (!signal.aborted) { checkReviewDenial(e); failure.value = describeError(e); conflict.value = isReviewConflict(e) }
  } finally { if (!signal.aborted) loading.value = false }
}
</script>
<template>
  <ModalPanel class="evidence" drawer :dismissible="!saving" :model-value="true" :title="line.name + ' · 计分依据'" @update:model-value="emit('close')">
    <LoadFeedback :loading="loading" :failure="failure" @retry="conflict ? emit('refresh') : load()">
      <template v-if="evidence">
        <p class="muted published-revision" role="status">{{ month }} · 月表版本 {{ revision }} · {{ statusText }}</p>
        <p v-if="invalidated" role="alert">月表已更新，请放弃旧版输入并刷新核对。
          <button class="text-button" type="button" :disabled="saving" @click="emit('refresh')">刷新月表</button>
        </p>
        <p v-if="line.reason">{{ line.reason }}</p>
        <p v-if="evidence.visibility === 'LIMITED'">部分依据受限，仅展示可见记录。不能按局部数据重算。</p>
        <template v-else-if="leaderTask">
          <p>本人基础分 {{ evidence.base ?? '—' }} · 本人加分 {{ evidence.bonus ?? '—' }} · 本人实扣 {{ evidence.deduction ?? '—' }} · 个人分 {{ average?.personalScore ?? '—' }}</p>
          <p v-if="average">个人分合计 {{ personalSum ?? '待核' }} ÷ {{ average.count }} 人，向下取整后组长得分 <strong>{{ evidence.score ?? '待核' }}</strong></p>
          <p v-else>组长得分 {{ evidence.score ?? '待核' }}，参与人员明细受限。</p>
          <details v-if="average" class="participants">
            <summary>查看参与平均的 {{ average.count }} 人及个人分</summary>
            <ul>
              <li v-for="person in average.participants" :key="person.userId">
                <span>{{ person.displayName }}{{ person.userId === sheet.userId ? '（本人）' : '' }}</span>
                <strong>{{ person.personalScore ?? '待核' }}</strong>
              </li>
            </ul>
          </details>
          <h3>本人任务明细</h3>
        </template>
        <p v-else-if="revised && line.indicator === 'PROPOSAL'">提案认定合计 {{ evidence.bonus ?? '—' }} 分，本月提案实得 {{ evidence.score ?? '待核' }} 分，最高 5 分。下方各笔保留原始认定分。</p>
        <p v-else-if="revised && auto">基础分 {{ evidence.base ?? '—' }} · 加分 {{ evidence.bonus ?? '—' }} · 实扣 {{ evidence.deduction ?? '—' }} · 限分后向下取整 {{ evidence.score ?? '待核' }}</p>
        <p v-else>基础分 {{ evidence.base ?? '—' }} · 加分 {{ evidence.bonus ?? '—' }} · 扣分 {{ evidence.deduction ?? '—' }} ·
          {{ line.indicator === 'PROPOSAL' ? '提案得分' : '封顶保底后' }} {{ evidence.score ?? '待核' }}</p>
        <ReviewEventForm v-if="editing" :invalidated="invalidated" :month="month" :sheet="sheet" :revision="revision" :line="line"
          :initial="editing" :zero="evidence.confirmedZero" @cancel="editing=undefined" @busy="saving=$event"
          @saved="emit('saved', $event)" @refresh="emit('refresh')" />
        <template v-else>
          <button v-if="!auto && editable && evidence.visibility === 'FULL'" type="button" class="button" @click="edit">编辑事件</button>
          <p v-if="!evidence.page.total" class="muted">{{ emptyMessage() }}</p>
          <div v-else class="table-scroll" tabindex="0" aria-label="依据明细">
            <table class="list-table">
              <thead>
                <tr v-if="auto"><th>来源及单号</th><th>标题</th><th>节点</th><th>计划日期</th><th>完成日期及来源</th><th>逾期区间</th>
                  <th>本月天数</th><th>原扣</th><th>核定</th><th>实际扣分</th><th>说明与限制</th><th>核对结果</th>
                  <th v-if="hasHistory">复核</th></tr>
                <tr v-else><th>事件类型</th><th>次数</th><th>认定分值</th><th>提供部门</th><th>依据编号</th><th>说明</th>
                  <th v-if="hasHistory">复核</th></tr>
              </thead>
              <tbody><tr v-for="item in evidence.page.items" :key="item.eventKey ?? item.sourceType + ':' + item.sourceKey">
                <template v-if="auto">
                  <td>{{ item.sourceType }} {{ item.businessNo || '未提供编号' }}</td><td>{{ item.label || '来源未提供标题' }}</td><td>{{ item.nodeName || '—' }}</td>
                  <td>{{ item.plannedOn || '—' }}</td><td>{{ item.completedOn || '—' }} {{ item.completionField }}</td>
                  <td>{{ item.plannedOn && item.overdueStart ? item.overdueStart + ' 至 ' + item.overdueEnd
                    : !item.plannedOn && item.state === 'INCLUDED' ? (revised ? '缺计划日期，不判延期' : '不判延期') : '—' }}</td>
                  <td>{{ item.overdueDays ?? '—' }}</td><td>{{ item.originalDeduction ?? '—' }}</td>
                  <td>{{ item.fixedDeduction ?? '—' }}</td><td>{{ item.effectiveDeduction ?? item.deduction ?? '—' }}</td>
                  <td>{{ [item.description, item.limitReason].filter(Boolean).join(' · ') || '—' }}</td>
                  <td>{{ item.state === 'PENDING' && line.indicator === 'SUPPORT' && line.score != null ? '未计分 · ' : '' }}{{ item.reason || (item.state === 'INCLUDED' ? '纳入' : item.state === 'EXCLUDED' ? '排除' : '待核') }}</td>
                </template>
                <template v-else><td>{{ kinds[item.kind!] ?? item.kind }}</td><td>{{ item.quantity }}</td><td>{{ item.recognizedPoints ?? '—' }}</td>
                  <td>{{ item.provider }}</td><td>{{ item.evidenceRef }}</td><td>{{ item.description || '—' }}</td></template>
                <td v-if="hasHistory">
                  <button v-if="item.changeId" type="button" class="text-button" @click="emit('history', item.changeId)">调整历史</button>
                  <template v-else>—</template>
                </td>
              </tr></tbody>
            </table>
          </div>
          <ListPager :total="evidence.page.total" :page-num="page" :page-size="size" @page="page=$event" @size="size=$event;page=1" />
        </template>
      </template>
    </LoadFeedback>
  </ModalPanel>
</template>
<style scoped>
.evidence { width: min(1080px, 95vw); }
.evidence :deep(.panel-heading h2) { max-width: 90%; white-space: normal; overflow-wrap: anywhere; }
.participants { margin: 12px 0; }
.participants summary { cursor: pointer; color: var(--primary); }
.participants ul { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(210px, 100%), 1fr)); gap: 6px 16px; max-height: 240px; overflow-y: auto; padding: 0; }
.participants li { display: flex; gap: 10px; justify-content: space-between; padding: 6px; border-bottom: 1px solid var(--border); }
.participants span { max-width: 180px; white-space: normal; overflow-wrap: anywhere; }
.participants strong { flex: none; font-variant-numeric: tabular-nums; }
th, td { max-width: 180px; white-space: normal; overflow-wrap: anywhere; }
td:nth-child(2) { width: 150px; }
</style>
