<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRouter, type LocationQueryRaw } from 'vue-router'
import { userApi, type PersonProfile, type WorkStats } from '../../api/system'
import type { EntityId } from '../../utils/decimalString'
import { describeError } from '../../composables/useFormFeedback'
import DetailsDrawer from './DetailsDrawer.vue'
import LoadFeedback from './LoadFeedback.vue'
import StatusLabel from './StatusLabel.vue'

const props = defineProps<{ userId: EntityId | null; from: string }>()
const open = defineModel<boolean>({ required: true })
const router = useRouter()
const profile = ref<PersonProfile>()
const loading = ref(false)
const failure = ref('')
let requestSequence = 0

const groups = [
  { key: 'issues', title: '需求与 Bug 工单数', path: '/issues' },
  { key: 'presales', title: '售前技术支持任务数', path: '/presales-supports' },
  { key: 'rdTasks', title: '研发任务数', path: '/tasks' },
] as const
type WorkGroup = typeof groups[number]

const metrics: { key: keyof WorkStats; label: string }[] = [
  { key: 'inProgress', label: '处理中' },
  { key: 'overdue', label: '逾期' },
  { key: 'superOverdue', label: '超级逾期' },
  { key: 'monthCompleted', label: '当月已完成' },
  { key: 'yearCompleted', label: '当年已完成' },
]

async function load() {
  const sequence = ++requestSequence
  const id = props.userId
  profile.value = undefined
  failure.value = ''
  loading.value = open.value && id !== null
  if (!open.value || id === null) return
  try {
    const result = await userApi.profile(id)
    if (requestSequence === sequence) profile.value = result
  } catch (error) {
    if (requestSequence === sequence) failure.value = describeError(error)
  } finally {
    if (requestSequence === sequence) loading.value = false
  }
}

function drilldown(group: WorkGroup, metric: keyof WorkStats, person: PersonProfile) {
  const query: LocationQueryRaw = { ownerId: person.id, ownerName: person.displayName, from: props.from }
  if (group.key === 'rdTasks') query.mine = 'false'
  if (group.key === 'issues') query.status = ''
  if (metric === 'inProgress') query.status = 'IN_PROGRESS'
  if (metric === 'overdue') query.overdue = 'true'
  if (metric === 'superOverdue') query.superOverdue = 'true'
  if (metric === 'monthCompleted' || metric === 'yearCompleted') {
    query.status = group.key === 'rdTasks' ? 'COMPLETED' : 'RESOLVED,CLOSED'
    query.completedFrom = metric === 'monthCompleted' ? person.monthStart : person.yearStart
    query.completedTo = person.businessDate
  }
  open.value = false
  void router.push({ path: group.path, query })
}

watch([open, () => props.userId], load, { immediate: true })
</script>

<template>
  <DetailsDrawer v-model="open" title="人员详情">
    <LoadFeedback :loading="loading" :failure="failure" @retry="load">
      <template v-if="profile">
        <dl class="record-details">
          <dt>姓名</dt><dd>{{ profile.displayName }}</dd>
          <dt>登录账号</dt><dd class="mono">{{ profile.userNo }}</dd>
          <dt>所属部门</dt><dd>{{ profile.departmentName || '—' }}</dd>
          <dt>职务</dt><dd>{{ profile.jobTitle || '—' }}</dd>
          <dt>联系电话</dt><dd>{{ profile.phone || '—' }}</dd>
          <dt>电子邮箱</dt><dd>{{ profile.email || '—' }}</dd>
          <dt>账号状态</dt><dd><StatusLabel :status="profile.status" /></dd>
        </dl>
        <section v-for="group in groups" :key="group.key" class="surface person-work">
          <h3>{{ group.title }}</h3>
          <dl class="person-metrics">
            <div v-for="metric in metrics" :key="metric.key">
              <dt>{{ metric.label }}<small v-if="metric.key === 'superOverdue'">（超 {{ profile.superOverdueDays }} 天）</small></dt>
              <dd>
                <button class="text-button mono" type="button"
                  :aria-label="group.title + ' · ' + metric.label + ' ' + profile[group.key][metric.key] + ' 条'"
                  @click="drilldown(group, metric.key, profile)">{{ profile[group.key][metric.key] }}</button>
              </dd>
            </div>
          </dl>
        </section>
      </template>
    </LoadFeedback>
  </DetailsDrawer>
</template>

<style scoped>
.person-work { padding: 12px 16px; margin-block-start: 12px; }
.person-work h3 { margin: 0 0 8px; font-size: 14px; }
.person-metrics { margin: 0; }
.person-metrics div { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
.person-metrics dd { margin: 0; }
.person-metrics button { min-width: 32px; min-height: 28px; text-align: end; }
.person-metrics small { color: var(--muted); }
</style>
