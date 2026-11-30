<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { presalesOaSyncApi, presalesReasonLabels, type PresalesOaSource } from '../../api/oaSync'
import type { EntityId, EntityVersion } from '../../utils/decimalString'
import { formatTime } from '../../utils/format'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useSessionStore } from '../../stores/session'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import FormField from '../../components/common/FormField.vue'

const props = defineProps<{ supportId: EntityId }>()
const emit = defineEmits<{ customerChanged: [EntityVersion] }>()
const session = useSessionStore()
const source = ref<PresalesOaSource | null>()
const customerName = ref('')
const editing = ref(false)
const loading = ref(false)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
let active = true
const labels = {
  DANH: '单号', SHENQRQ: '申请日期', QICR: '起草人', SHENQR: '申请人', KEHMC: '客户名称',
  RENWCLR: '任务处理人', KEFXQMS: '客服需求描述', YIJIAN_RWFZR: '任务负责人意见', BAOGAO1: '报告',
  LIUCZT: '归档状态', GUIDRQ: '归档日期',
}

async function load() {
  if (loading.value || pending.value) return
  loading.value = true
  loadError.value = ''
  failure.value = ''
  fields.value = {}
  try {
    const data = await presalesOaSyncApi.source(props.supportId)
    if (active) {
      source.value = data
      editing.value = false
    }
  } catch (error) {
    if (active) loadError.value = describeError(error)
  } finally {
    if (active) loading.value = false
  }
}

function updateSource(save: (current: PresalesOaSource) => Promise<PresalesOaSource>, correctCustomer = false) {
  const current = source.value
  if (loading.value || !current) return
  return submit(async () => {
    const saved = await save(current)
    if (!active) return
    source.value = saved
    if (correctCustomer) {
      editing.value = false
      emit('customerChanged', saved.version)
    }
  })
}

function acknowledge() {
  return updateSource(current => presalesOaSyncApi.acknowledge(props.supportId, current.contentHash))
}

function saveCustomer(name: string) {
  return updateSource(current => presalesOaSyncApi.customer(props.supportId, current.version, name), true)
}

function editCustomer() {
  customerName.value = source.value?.customerName ?? ''
  failure.value = ''
  fields.value = {}
  editing.value = true
}

function rawValue(value: unknown) {
  return value === null || value === undefined || value === '' ? '—' : value
}

onMounted(load)
onBeforeUnmount(() => { active = false })
</script>

<template>
  <LoadFeedback :loading="loading" :failure="loadError" :empty="source === null" empty-text="暂无 OA 来源记录" @retry="load">
    <p v-if="failure" role="alert" class="inline-error">{{ failure }}
      <button type="button" class="text-button" :disabled="pending" @click="load">重新读取</button>
    </p>
    <template v-if="source">
      <dl class="record-details">
        <dt>OA 单号</dt><dd class="mono">{{ source.danh }}</dd>
        <dt>同步时间</dt><dd>{{ formatTime(source.syncedAt) }}</dd>
        <dt>客户关联</dt><dd>{{ source.customerName || '未关联' }}</dd>
        <dt>待维护原因</dt><dd>{{ source.pendingReasons.map(reason => presalesReasonLabels[reason]).join('、') || '无' }}</dd>
      </dl>
      <div v-if="source.pendingReasons.includes('CONFLICT') || (session.user?.systemAdmin && !editing)" class="actions">
        <button v-if="source.pendingReasons.includes('CONFLICT')" type="button" :disabled="pending"
          class="button" @click="acknowledge">核实来源差异</button>
        <button v-if="session.user?.systemAdmin && !editing" type="button" class="button"
          :disabled="pending" @click="editCustomer">补正客户</button>
      </div>
      <form v-if="editing" class="customer" @submit.prevent="saveCustomer(customerName)">
        <FormField label="客户名称" :error="fields.customerName" v-slot="{ id }">
          <input :id="id" v-model="customerName" maxlength="768" :disabled="pending" />
        </FormField>
        <div class="actions">
          <button type="submit" class="button primary" :disabled="pending || !customerName.trim()">保存客户</button>
          <button type="button" class="button" :disabled="pending" @click="saveCustomer('')">确认留空</button>
          <button type="button" class="button" :disabled="pending" @click="editing = false">取消</button>
        </div>
      </form>
      <details v-for="(row, index) in source.rawRows" :key="index" :open="index === 0">
        <summary>OA 原始记录 {{ index + 1 }} / {{ source.rawRows.length }}</summary>
        <dl class="record-details source-fields">
          <template v-for="(label, key) in labels" :key="key">
            <dt>{{ label }}</dt><dd>{{ rawValue(row[key]) }}</dd>
          </template>
        </dl>
      </details>
    </template>
  </LoadFeedback>
</template>

<style scoped>
.actions, details, .customer { margin-top: 12px; }
.actions { flex-wrap: wrap; }
summary { cursor: pointer; font-weight: 600; }
.source-fields { padding: 12px 0; grid-template-columns: minmax(110px, max-content) minmax(0, 1fr); }
</style>
