<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { overviewApi, type Todo, type Workbench } from '../../api/overview'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useSessionStore } from '../../stores/session'
import WorkbenchIssuePanel from './WorkbenchIssuePanel.vue'
import WorkbenchPresalesPanel from './WorkbenchPresalesPanel.vue'
import WorkbenchRdPanel from './WorkbenchRdPanel.vue'
import { dutyLabels, sourceLabels, todoLink } from './navigation'

const session = useSessionStore()
const { state, changeSize } = useListState('workbench', { source: 'ALL', duty: 'ALL', due: 'ALL' })
const data = ref<Workbench>()
const failure = ref('')
const loading = ref(false)
const panelRefresh = ref(0)
let generation = 0

async function load() {
  const request = ++generation
  failure.value = ''
  loading.value = true
  try {
    const result = await overviewApi.workbench({ ...state.filters, pageNum: state.pageNum, pageSize: state.pageSize })
    if (request !== generation) return
    const last = Math.max(1, Math.ceil(result.todos.total / state.pageSize))
    if (state.pageNum > last) state.pageNum = last
    else data.value = result
  } catch (error) {
    if (request === generation) failure.value = describeError(error)
  } finally {
    if (request === generation) loading.value = false
  }
}
watch(() => [state.filters, state.pageNum, state.pageSize], load, { immediate: true, deep: true })

function refresh() {
  void load()
  panelRefresh.value++
}

const cards = computed(() => [
  { label: '全部', duty: 'ALL', due: 'ALL', count: data.value?.counts.all },
  { label: dutyLabels.HANDLE, duty: 'HANDLE', due: 'ALL', count: data.value?.counts.handle },
  { label: dutyLabels.REVIEW, duty: 'REVIEW', due: 'ALL', count: data.value?.counts.review },
  { label: dutyLabels.VERIFY_CLOSE, duty: 'VERIFY_CLOSE', due: 'ALL', count: data.value?.counts.verifyClose },
  { label: '逾期及临期', duty: 'ALL', due: 'OVERDUE_OR_DUE_7', count: data.value?.reminders.total },
])

function filter(name: 'source' | 'duty' | 'due', value: string) {
  state.filters[name] = value
  state.pageNum = 1
}
function selectCard(card: { duty: string; due: string }) {
  state.filters.duty = card.duty
  state.filters.due = card.due
  state.pageNum = 1
}
function dueText(row: Todo) {
  if (row.overdueDays) return '逾期 ' + row.overdueDays + ' 天'
  return row.dueDate === data.value?.businessDate ? '今日到期' : row.dueDate ? row.dueDate + ' 到期' : '—'
}
</script>

<template>
  <div class="actions page-actions">
    <span v-if="data" class="overview-date">{{ data.businessDate }}</span>
    <button type="button" class="button" @click="refresh">刷新</button>
  </div>
  <section class="overview-cards" aria-label="待办筛选">
    <button v-for="card in cards" :key="card.label" class="surface overview-card" type="button"
      :aria-pressed="card.duty === state.filters.duty && card.due === state.filters.due" @click="selectCard(card)">
      <span>{{ card.label }}</span><strong>{{ card.count ?? '—' }}</strong>
    </button>
  </section>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <div v-if="data" class="workbench-grid">
      <section class="surface overview-panel">
        <header class="overview-panel-header"><h2>我的待办</h2>
          <div class="actions">
            <label for="work-source">来源</label>
            <select id="work-source" :value="state.filters.source" @change="filter('source', ($event.target as HTMLSelectElement).value)">
              <option value="ALL">全部来源</option>
              <option v-for="source in data.enabledSources" :key="source" :value="source">
                {{ sourceLabels[source as keyof typeof sourceLabels] }}
              </option>
            </select>
            <label for="work-due">到期</label>
            <select id="work-due" :value="state.filters.due" @change="filter('due', ($event.target as HTMLSelectElement).value)">
              <option value="ALL">所有日期</option><option value="OVERDUE">逾期</option>
              <option value="DUE_7">未来七天</option><option value="OVERDUE_OR_DUE_7">逾期及临期</option>
            </select>
          </div>
        </header>
        <div class="overview-table-scroll">
          <table v-if="data.todos.items.length" class="overview-table todo-table">
            <thead><tr><th class="table-title">待办 / 所属项目</th><th>来源</th><th>我的职责</th><th>到期日</th><th>操作</th></tr></thead>
            <tbody>
              <tr v-for="row in data.todos.items" :key="row.targetType + row.targetId">
                <td class="table-title"><RouterLink :to="{ path: todoLink(row), query: { from: $route.fullPath } }">{{ row.title }}</RouterLink>
                  <small>{{ row.code }}<template v-if="row.projectName"> · {{ row.projectName }}</template></small></td>
                <td>{{ sourceLabels[row.source] }}</td><td>{{ row.duties.map(duty => dutyLabels[duty]).join('、') }}</td>
                <td :class="{ late: row.deadlineState === 'OVERDUE' }">{{ row.dueDate ?? '—' }}
                  <small v-if="row.deadlineState === 'OVERDUE' || row.deadlineState === 'DUE_7'">{{ dueText(row) }}</small>
                </td>
                <td><RouterLink :to="{ path: todoLink(row), query: { from: $route.fullPath } }">
                  {{ row.duties.includes('VERIFY_CLOSE') ? '去验证' : '查看详情' }}
                </RouterLink></td>
              </tr>
            </tbody>
          </table>
          <p v-else class="overview-empty">暂无匹配待办</p>
        </div>
        <ListPager :total="data.todos.total" :page-num="state.pageNum" :page-size="state.pageSize"
          @page="state.pageNum = $event" @size="changeSize" />
      </section>
      <aside class="surface overview-panel">
        <header class="overview-panel-header"><h2>临期提醒</h2><span>{{ data.reminders.total }} 项</span></header>
        <ul v-if="data.reminders.items.length" class="reminder-list">
          <li v-for="row in data.reminders.items" :key="row.targetType + row.targetId">
            <RouterLink :to="{ path: todoLink(row), query: { from: $route.fullPath } }">{{ row.title }}</RouterLink>
            <span :class="{ late: row.deadlineState === 'OVERDUE' }">{{ dueText(row) }}</span>
          </li>
        </ul>
        <p v-else class="overview-empty">暂无逾期或临期事项</p>
      </aside>
    </div>
  </LoadFeedback>
  <WorkbenchIssuePanel v-if="session.can('ISSUE', 'VIEW')" :refresh-key="panelRefresh" />
  <WorkbenchPresalesPanel v-if="session.can('PRESALES_SUPPORT', 'VIEW')" :refresh-key="panelRefresh" />
  <WorkbenchRdPanel v-if="session.can('RD_PROJECT', 'VIEW') && session.can('RD_TASK', 'VIEW')" :refresh-key="panelRefresh" />
</template>

<style scoped src="./overview.css"></style>
<style scoped>
.workbench-grid { display: grid; gap: 16px; grid-template-columns: minmax(0, 1fr) minmax(230px, 24%); align-items: start; }
.todo-table td:nth-last-child(-n + 2) { white-space: nowrap; }
.reminder-list { list-style: none; padding: 0 16px; margin: 0; }
.reminder-list li { display: grid; gap: 4px; padding: 12px 0; }
.reminder-list li + li { border-top: 1px solid var(--border); }
.reminder-list a { overflow-wrap: anywhere; }
@media(max-width: 1050px) { .workbench-grid { grid-template-columns: minmax(0, 1fr); } }
</style>
