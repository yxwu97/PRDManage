<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { scheduleApi, type DailySchedule, type ScheduleDetail, type SchedulePage } from '../../api/oaSchedule'
import { supportLabels } from '../../api/supportTypes'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import ListPager from '../../components/common/ListPager.vue'
import { formatTime } from '../../utils/format'

const labels = {
  PENDING: '等待启动', RUNNING: '执行中', SUCCEEDED: '成功', SKIPPED: '已跳过',
  FAILED: '失败', PARTIAL_FAILED: '部分失败', PARTIAL: '部分成功', MISSED: '已错过',
}
const plan = ref<DailySchedule>()
const enabled = ref(false)
const time = ref('')
const history = ref<SchedulePage>()
const detail = ref<ScheduleDetail>()
const showHistory = ref(false)
const loading = ref(false)
const readError = ref('')
const outdated = ref(false)
const { failure, pending, submit } = useFormFeedback()
const { notify } = useNotice()
let request: AbortController | undefined
let timer: number | undefined
let disposed = false

function reset(value: DailySchedule) {
  plan.value = value
  enabled.value = value.enabled
  time.value = value.dailyTime ?? ''
  outdated.value = false
  failure.value = ''
}

async function read(reload = false, page = history.value?.pageNum ?? 1, size = history.value?.pageSize ?? 10,
                    selected = detail.value?.roundId) {
  request?.abort()
  const current = new AbortController()
  request = current
  const signal = current.signal
  loading.value = true
  readError.value = ''
  try {
    const latest = await scheduleApi.get(signal)
    if (signal.aborted) return
    if (reload || !plan.value) reset(latest)
    else if (latest.version === plan.value.version) plan.value = latest
    else outdated.value = true
    if (!showHistory.value) return
    const list = await scheduleApi.rounds(page, size, signal)
    if (signal.aborted) return
    history.value = list
    const id = list.items.find(row => row.roundId === selected)?.roundId ?? list.items[0]?.roundId
    if (detail.value?.roundId !== id) detail.value = undefined
    if (id) {
      const item = await scheduleApi.detail(id, signal)
      if (!signal.aborted) detail.value = item
    }
  } catch (error) {
    if (!signal.aborted) readError.value = describeError(error)
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

function save() {
  return submit(async () => {
    if (!plan.value || outdated.value) return
    request?.abort()
    loading.value = false
    const value = await scheduleApi.save({ version: plan.value.version, enabled: enabled.value, dailyTime: time.value || null })
    if (disposed) return
    reset(value)
    notify('每日同步计划已保存')
    if (showHistory.value) await read()
  })
}

function toggleHistory() {
  showHistory.value = !showHistory.value
  if (showHistory.value) void read(false, 1)
  else detail.value = undefined
}

onMounted(() => {
  void read(true)
  timer = window.setInterval(() => {
    if (!document.hidden && !loading.value && !pending.value && plan.value && !outdated.value && !readError.value
        && (plan.value.enabled || showHistory.value)) void read()
  }, 10000)
})
onBeforeUnmount(() => {
  disposed = true
  request?.abort()
  window.clearInterval(timer)
})
</script>

<template>
  <section class="surface edit-surface schedule" aria-label="每日定时同步">
    <header class="panel-heading">
      <h2>每日定时同步</h2>
      <button type="button" class="button" :disabled="pending || loading" :aria-expanded="showHistory"
        @click="toggleHistory">{{ showHistory ? '收起记录' : '执行记录' }}</button>
    </header>
    <p class="hint">按上海时间执行，仅同步已保存并启用的流程。施工申请按申请日期，其他类型按归档日期，仅取晚于各自起始日的单据。</p>
    <form v-if="plan" class="schedule-form" @submit.prevent="save">
      <label class="form-check"><input v-model="enabled" type="checkbox" :disabled="pending" />启用每日同步</label>
      <label class="schedule-time">执行时间
        <input v-model="time" type="time" step="60" :required="enabled" :disabled="pending" />
      </label>
      <button class="button primary" :disabled="pending || outdated" type="submit">保存计划</button>
      <button class="button" :disabled="pending || loading" type="button" @click="read(true)">重新读取计划</button>
    </form>
    <p v-if="readError" class="inline-error" role="alert">{{ readError }}
      <button type="button" class="button" :disabled="pending" @click="read()">重试</button>
    </p>
    <p v-if="failure || outdated" class="inline-error" role="alert">{{ outdated ? '计划已由其他人修改，请重新读取计划后确认。' : failure }}</p>
    <p v-if="plan && !outdated" class="summary">
      <span>下次执行　{{ plan.enabled ? formatTime(plan.nextDueAt) : '已关闭' }}</span>
      <span>最近执行　{{ plan.latestRound ? plan.latestRound.businessDate + ' · ' + labels[plan.latestRound.state] : '暂无记录' }}</span>
    </p>
    <div v-if="plan && !outdated" class="last-success">
      <p class="hint">最近完整同步成功时间（含手动和定时，上海时间）</p>
      <dl>
        <div v-for="entry in plan.lastSuccesses" :key="entry.workflowType">
          <dt>{{ supportLabels[entry.workflowType] }} · {{ entry.workflowType }}</dt>
          <dd>{{ entry.lastSuccessAt ? formatTime(entry.lastSuccessAt) : '暂无成功记录' }}</dd>
        </div>
      </dl>
    </div>
    <template v-if="showHistory && history">
      <div class="table-scroll">
        <table class="list-table">
          <thead><tr><th>计划时间</th><th>触发方式</th><th>实际开始</th><th>实际结束</th><th>结果</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="row in history.items" :key="row.roundId" :class="{ selected: detail?.roundId === row.roundId }">
              <td>{{ formatTime(row.plannedAt) }}</td><td>定时同步</td>
              <td>{{ formatTime(row.startedAt) }}</td><td>{{ formatTime(row.finishedAt) }}</td>
              <td>{{ labels[row.state] }}</td>
              <td><button type="button" class="button" :disabled="loading || pending"
                @click="read(false, history.pageNum, history.pageSize, row.roundId)">查看明细</button></td>
            </tr>
            <tr v-if="history.total === 0"><td colspan="6">暂无执行记录</td></tr>
          </tbody>
        </table>
      </div>
      <ListPager v-bind="{ total: history.total, pageNum: history.pageNum, pageSize: history.pageSize }" :disabled="loading || pending"
        @page="read(false, $event)" @size="read(false, 1, $event)" />
      <template v-if="detail">
        <h3>{{ detail.businessDate }} · 五类流程执行明细</h3>
        <div class="table-scroll">
          <table class="list-table">
            <thead><tr><th>流程类型</th><th>查询起始日</th><th>批次号</th><th>状态</th>
              <th>新增</th><th>更新</th><th>未变</th><th>失败</th><th>实际起止</th><th>最近成功（查询时）</th><th>说明</th></tr></thead>
            <tbody><tr v-for="item in detail.items" :key="item.workflowType">
              <td class="flow">{{ supportLabels[item.workflowType] }}<br>{{ item.workflowType }}</td>
              <td>{{ item.dateKind === 'APPLY' ? '申请' : '归档' }}<br>{{ item.startDate ?? '—' }}</td>
              <td>{{ item.runId ?? '—' }}</td><td>{{ labels[item.state] }}</td>
              <td>{{ item.createdCount ?? '—' }}</td><td>{{ item.updatedCount ?? '—' }}</td>
              <td>{{ item.unchangedCount ?? '—' }}</td><td>{{ item.failedCount ?? '—' }}</td>
              <td>{{ formatTime(item.startedAt) }}<br>{{ formatTime(item.finishedAt) }}</td>
              <td>{{ item.lastSuccessAt ? formatTime(item.lastSuccessAt) : '暂无成功记录' }}</td>
              <td class="reason">{{ item.reason ?? '—' }}</td>
            </tr></tbody>
          </table>
        </div>
      </template>
    </template>
  </section>
</template>

<style scoped>
.schedule { min-width: 0; }
.schedule-form, .summary, .schedule-time { display: flex; flex-wrap: wrap; gap: 12px 20px; align-items: center; }
.schedule-time { gap: 8px; }
.schedule-time input { width: 135px; }
.hint, .summary { color: var(--muted); line-height: 1.6; font-size: 14px; }
.schedule th, .schedule td { white-space: nowrap; }
.schedule .flow, .schedule .reason { width: 120px; max-width: 180px; min-width: 90px; white-space: normal; overflow-wrap: anywhere; }
.last-success dl { display: grid; grid-template-columns: repeat(auto-fit,minmax(min(175px,100%),1fr)); gap: 12px; margin: 8px 0; }
.last-success dt { font-size: 13px; color: var(--muted); }
.last-success dd { margin: 4px 0; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.schedule .selected { background: #eff6ff; }
</style>
