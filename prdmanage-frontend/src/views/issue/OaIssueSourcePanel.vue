<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { oaSyncApi, reasonLabels, type OaSource } from '../../api/oaSync'
import type { IssueDetail } from '../../api/issue'
import { useSessionStore } from '../../stores/session'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { formatTime } from '../../utils/format'

const props = defineProps<{ issue: IssueDetail }>()
const emit = defineEmits<{ customerChanged: [OaSource['version']] }>()
const session = useSessionStore()
const source = ref<OaSource | null>()
const customerName = ref('')
const editing = ref(false)
const loading = ref(false)
const loadError = ref('')
const { pending, failure, submit } = useFormFeedback()
let active = true
const fields = {
  DANH: '单号', SHENQRQ: '申请日期', QICR: '起草人', SHENQR: '申请人', YUNWJC: '运维进场',
  YUJJCRQ: '要求完成日期', KEHMC: '客户名称', CHANPXH: '产品型号', YUJWCRQ: '预计完成日期',
  XIANGXMS: '需求／故障描述', XIANGMJB: '项目级别', WENTCLGCS: '指派问题处理工程师', YUNWCL: '运维能自行处理',
  XIUGDM: '修改代码或结构', RENWULX: '任务类型', DINGZHIDJLX: '定制对接类型', CHULIWENT02: '产品型号及版本',
  CHULIWENT03: '处理结果说明', SHIJWCRQ: '实际完成日期', LIUCZT: '归档状态', GUIDRQ: '归档日期',
}

function isCurrent(issueId: IssueDetail['id']) {
  return active && props.issue.id === issueId
}

async function load() {
  if (loading.value || pending.value) return
  const issueId = props.issue.id
  loading.value = true
  loadError.value = ''
  failure.value = ''
  try {
    const result = await oaSyncApi.source(issueId)
    if (!isCurrent(issueId)) return
    source.value = result
    editing.value = false
  } catch (e) {
    if (isCurrent(issueId)) loadError.value = describeError(e)
  } finally {
    if (isCurrent(issueId)) loading.value = false
  }
}

function updateSource(save: (id: IssueDetail['id'], current: OaSource) => Promise<OaSource>,
  afterSave?: (saved: OaSource) => void) {
  const issueId = props.issue.id
  const current = source.value
  if (loading.value || !current) return
  return submit(async () => {
    try {
      const saved = await save(issueId, current)
      if (!isCurrent(issueId)) return
      source.value = saved
      afterSave?.(saved)
    } catch (error) {
      if (isCurrent(issueId)) throw error
    }
  })
}

function acknowledge() {
  return updateSource((id, current) => oaSyncApi.acknowledge(id, current.contentHash))
}

function saveCustomer(name: string) {
  return updateSource((id, current) => oaSyncApi.customer(id, current.version, name), saved => {
    editing.value = false
    emit('customerChanged', saved.version)
  })
}

function editCustomer() {
  customerName.value = source.value?.customerName ?? ''
  editing.value = true
}
onBeforeUnmount(() => { active = false })
onMounted(load)
</script>
<template>
  <LoadFeedback :loading="loading" :failure="loadError" :empty="source === null" empty-text="暂无 OA 来源记录" @retry="load">
    <p v-if="failure" role="alert" class="inline-error">{{ failure }} <button type="button" class="text-button" @click="load">重新读取</button></p>
    <template v-if="source">
      <dl class="record-details">
        <dt>OA 单号</dt><dd class="mono">{{ source.danh }}</dd>
        <dt>同步时间</dt><dd>{{ formatTime(source.syncedAt) }}</dd>
        <dt>客户关联</dt><dd>{{ source.customerName || '未关联' }}</dd>
        <dt>待维护原因</dt><dd>{{ source.pendingReasons.map(reason => reasonLabels[reason]).join('、') || '无' }}</dd>
      </dl>
      <div class="actions">
        <button v-if="source.pendingReasons.includes('CONFLICT')" type="button" :disabled="pending" class="button" @click="acknowledge">核实来源差异</button>
        <button v-if="session.user?.systemAdmin && !editing && ['UNASSIGNED','IN_PROGRESS'].includes(issue.status)"
          type="button" class="button" :disabled="pending" @click="editCustomer">补正客户</button>
      </div>
      <form v-if="editing" class="actions customer" @submit.prevent="saveCustomer(customerName)">
        <label>客户名称 <input v-model="customerName" maxlength="768" /></label>
        <button type="submit" class="button primary" :disabled="pending || !customerName.trim()">保存客户</button>
        <button type="button" class="button" :disabled="pending" @click="saveCustomer('')">确认留空</button>
        <button type="button" class="button" :disabled="pending" @click="editing = false">取消</button>
      </form>
      <details v-for="(row, index) in source.rawRows" :key="index" :open="index === 0">
        <summary>OA 原始记录 {{ index + 1 }} / {{ source.rawRows.length }}</summary>
        <dl class="record-details source-fields">
          <template v-for="(label, key) in fields" :key="key">
            <dt>{{ label }}</dt><dd>{{ row[key] === null || row[key] === undefined || row[key] === '' ? '—' : row[key] }}</dd>
          </template>
        </dl>
      </details>
    </template>
  </LoadFeedback>
</template>
<style scoped>
.actions { margin-bottom: 12px; }
.actions, details { margin-top: 12px; }
summary { cursor: pointer; font-weight: 600; }
.source-fields { padding: 12px 0; grid-template-columns: minmax(110px, max-content) minmax(0, 1fr); }
dd { white-space: pre-wrap; overflow-wrap: anywhere; }
.customer { flex-wrap: wrap; }
</style>
