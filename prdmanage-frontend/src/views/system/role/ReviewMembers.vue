<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import {
  monthlyReview, isReviewConflict, roleNames, type ReviewRole, type RoleCode, type ReviewMember, type RoleHistoryRow,
} from '../../../api/monthlyReview'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import ListPager from '../../../components/common/ListPager.vue'
import { describeError } from '../../../composables/useFormFeedback'
import { useNotice } from '../../../composables/useNotice'
import { requestIdForPayload } from '../../collaboration/presentation'
import { formatTime } from '../../../utils/format'
import { ApiError } from '../../../utils/http'

const props = defineProps<{ userId?: string; personName?: string; role?: ReviewRole }>()
const { notify } = useNotice()
const rows = ref<ReviewMember[]>([])
const loading = ref(false)
const saving = ref(false)
const failure = ref('')
const saveError = ref('')
const conflict = ref(false)
const page = ref(1)
const size = ref(20)
const total = ref(0)
const q = ref('')
const appliedQuery = ref('')
const filter = ref<RoleCode | 'UNASSIGNED' | ''>(props.role?.code ?? '')
const draft = ref<Record<string, RoleCode | null>>({})
const label = (code: RoleCode | null) => code ? roleNames[code] : '未分配'
const initial = (row: ReviewMember) => row.mode === 'PRESET' ? row.nextRoleCode : row.roleCode
const changes = computed(() => rows.value.filter(r => draft.value[r.userId] !== initial(r))
  .map(r => ({ userId: r.userId, roleCode: draft.value[r.userId], version: r.version })))
const locked = computed(() => saving.value || loading.value || changes.value.length > 0)
const requestId = requestIdForPayload()
let sequence = 0
const person = ref<ReviewMember>()
const history = ref<RoleHistoryRow[]>([])
const historyPage = ref(1)
const historySize = ref(10)
const historyTotal = ref(0)
const historyMonth = ref('')
const historyLoading = ref(false)
const historyFailure = ref('')
let historySequence = 0

function closeHistory() {
  historySequence++
  person.value = undefined
  history.value = []
  historyTotal.value = 0
  historyMonth.value = ''
  historyPage.value = 1
}

async function historyFor(row: ReviewMember, number = 1) {
  if (row.userId !== person.value?.userId) closeHistory()
  person.value = row
  historyPage.value = number
  historyLoading.value = true
  historyFailure.value = ''
  const current = ++historySequence
  try {
    const result = await monthlyReview.roleHistory({
      userId: row.userId, month: historyMonth.value || undefined, pageNum: number, pageSize: historySize.value,
    })
    if (current !== historySequence) return
    history.value = result.items
    historyTotal.value = result.total
  } catch (e) {
    if (current === historySequence) historyFailure.value = describeError(e)
  } finally {
    if (current === historySequence) historyLoading.value = false
  }
}

async function load() {
  const check = ++sequence
  closeHistory()
  loading.value = true
  conflict.value = false
  failure.value = saveError.value = ''
  rows.value = []
  draft.value = {}
  try {
    const data = await monthlyReview.members({ userId: props.userId, roleCode: filter.value || undefined,
      q: appliedQuery.value || undefined, pageNum: page.value, pageSize: size.value })
    if (check !== sequence) return
    total.value = data.total
    const lastPage = Math.max(1, Math.ceil(data.total / size.value))
    if (page.value > lastPage) {
      page.value = lastPage
      return
    }
    rows.value = data.items
    draft.value = Object.fromEntries(data.items.map(m => [m.userId, initial(m)]))
  } catch (e) {
    if (check === sequence) failure.value = describeError(e)
  } finally {
    if (check === sequence) loading.value = false
  }
}

watch([page, size, () => props.userId], load, { immediate: true })
onBeforeUnmount(() => { sequence++; closeHistory() })
function search() {
  if (locked.value) return
  appliedQuery.value = q.value.trim()
  if (page.value === 1) void load()
  else page.value = 1
}

async function save() {
  if (saving.value || !changes.value.length || conflict.value) return
  const { mode, effectiveMonth, cutoverVersion } = rows.value[0]
  if (mode === 'READ_ONLY') return
  const check = sequence
  saving.value = true
  saveError.value = ''
  try {
    const data = { changes: changes.value, editContext: { mode, effectiveMonth, cutoverVersion } }
    const saved = await monthlyReview.assign({ ...data, requestId: requestId(data) })
    if (check !== sequence) return
    const updated = saved.some(row => data.changes.some(c => row.userId === c.userId && c.version !== row.version))
    if (!updated) notify('绩效角色未变化')
    else if (mode === 'PRESET') notify(effectiveMonth ? '已预置，计划于 ' + effectiveMonth + ' 生效' : '已暂存，待确认启用月份')
    else notify('本月已生效，成绩正在核对')
    await load()
  } catch (e) {
    if (check !== sequence) return
    if (e instanceof ApiError && (!e.status || e.status === 408 || e.status >= 500 || e.details.errorCode === 'INVALID_RESPONSE')) {
      notify('提交结果未确认，请核对刷新后的角色和变更记录')
      await load()
      return
    }
    conflict.value = isReviewConflict(e)
    saveError.value = conflict.value ? '分配或生效月份已变更，请刷新后重新选择。' : describeError(e)
  } finally { saving.value = false }
}
</script>
<template>
  <section class="surface table-surface review-members">
    <header class="table-heading">
      <h2>{{ role ? role.name + ' · ' + role.code : '绩效角色 · ' + personName }}</h2>
      <form v-if="role" class="actions" @submit.prevent="search">
        <select v-model="filter" aria-label="成员范围" :disabled="locked" @change="search">
          <option :value="role.code">本角色成员</option><option value="">全部人员</option><option value="UNASSIGNED">未分配</option>
        </select>
        <input v-model="q" type="search" aria-label="姓名或编号" placeholder="姓名或编号" :disabled="locked" maxlength="120" />
        <button class="button" :disabled="locked">查询</button>
      </form>
    </header>
    <p class="muted">每人限选一个绩效角色，选择未分配可撤销。正式启用后，变更当月生效并自动核算整月成绩，已有未来安排保留。</p>
    <p v-if="!role" class="muted">组长可办理同类组员的绩效调整。绩效角色与普通权限角色分别保存。</p>
    <LoadFeedback :loading="loading" :failure="failure" :empty="!rows.length" @retry="load">
      <div class="table-scroll">
        <table class="list-table">
          <thead><tr><th class="table-name">人员</th><th>当月角色</th><th>设置角色</th><th>生效月份</th>
            <th>已有未来安排</th><th>操作</th></tr></thead>
          <tbody><tr v-for="row in rows" :key="row.userId">
            <td class="table-name">{{ row.displayName }}</td>
            <td>{{ label(row.roleCode) }}</td>
            <td><select v-model="draft[row.userId]" :aria-label="row.displayName + ' 绩效角色'"
              :disabled="saving || conflict || row.mode === 'READ_ONLY'">
              <option :value="null">未分配</option><option v-for="(name, code) in roleNames" :key="code" :value="code">{{ name }}</option>
            </select></td>
            <td>{{ row.effectiveMonth ?? '启用月待确认' }}{{ row.mode === 'PRESET' ? '（预置）' : '' }}</td>
            <td>{{ row.futureMonth ? row.futureMonth + ' · ' + (row.futureRoleCode ? label(row.futureRoleCode) : '撤销') : '—' }}</td>
            <td><button type="button" class="text-button" :aria-expanded="person?.userId === row.userId"
              @click="person?.userId === row.userId ? closeHistory() : historyFor(row)">{{ person?.userId === row.userId ? '收起记录' : '变更记录' }}</button></td>
          </tr></tbody>
        </table>
      </div>
      <p v-if="saveError" role="alert" class="inline-error">{{ saveError }}</p>
      <footer class="form-actions">
        <button class="button" type="button" :disabled="saving" @click="load">放弃修改并刷新</button>
        <button class="button primary" type="button" :disabled="saving || conflict || !changes.length" @click="save">保存绩效角色</button>
      </footer>
    </LoadFeedback>
    <ListPager v-if="role" :total="total" :page-num="page" :page-size="size" :disabled="locked"
      @page="page=$event" @size="size=$event; page=1" />
    <section v-if="person" class="review-history">
      <header class="table-heading">
        <h2>{{ person.displayName }} · 绩效角色变更</h2>
        <label>生效月份 <input v-model="historyMonth" type="month" @change="historyFor(person)" /></label>
      </header>
      <LoadFeedback :loading="historyLoading" :failure="historyFailure" :empty="!history.length"
        empty-text="暂无变更记录" @retry="historyFor(person, historyPage)">
        <div class="table-scroll">
          <table class="list-table">
            <thead><tr><th>操作时间</th><th>变更前</th><th>变更后</th><th>生效月份</th><th class="table-name">经办人</th></tr></thead>
            <tbody><tr v-for="item in history" :key="item.changeId">
              <td>{{ formatTime(item.changedAt) }}</td><td>{{ label(item.beforeRoleCode) }}</td>
              <td>{{ label(item.afterRoleCode) }}</td>
              <td>{{ item.effectiveMonth ?? '待启用' }}{{ item.isPreset ? '（预置）' : '' }}</td>
              <td class="table-name">{{ item.actorName }}</td>
            </tr></tbody>
          </table>
        </div>
      </LoadFeedback>
      <ListPager :total="historyTotal" :page-num="historyPage" :page-size="historySize" :disabled="historyLoading"
        @page="historyFor(person, $event)" @size="historySize=$event; historyFor(person)" />
    </section>
  </section>
</template>
<style scoped>
.table-surface, .review-history { margin-top: 16px; }
.table-name, h2, .text-button { max-width: 240px; overflow-wrap: anywhere; white-space: normal; }
.text-button { max-width: 100%; }
</style>
