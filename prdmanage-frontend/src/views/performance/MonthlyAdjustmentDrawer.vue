<script setup lang="ts">
import { useSessionStore } from '../../stores/session'
import { nextTick, onScopeDispose, ref, shallowRef, useTemplateRef } from 'vue'
import { performanceApi, type AdjustmentDimension, type MonthlyAdjustments } from '../../api/performance'
import { performanceAdjustmentApi, type AdjustmentDetail } from '../../api/performanceAdjustment'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import type { EntityId } from '../../utils/decimalString'
import { ApiError } from '../../utils/http'
import { useArchivePolling } from './useArchivePolling'
import { readArchiveStatus } from '../performanceAdjustment/archiveAccess'
import AdjustmentRecordFields from '../performanceAdjustment/AdjustmentRecordFields.vue'
import {
  adjustmentBusinessLabel, adjustmentModuleLabels, compactAdjustmentMonth, formatAdjustmentScore,
} from '../performanceAdjustment/presentation'

const session = useSessionStore()
const props = defineProps<{ userId: EntityId; month: string; dimension: AdjustmentDimension }>()
const open = defineModel<boolean>({ required: true })
const summary = shallowRef<MonthlyAdjustments>()
const detail = shallowRef<AdjustmentDetail>()
const selectedId = ref<EntityId>()
const loading = ref(true)
const failure = ref('')
const unavailable = ref(false)
const backButton = useTemplateRef('back-button')
const recordsTable = useTemplateRef('records-table')
const emit = defineEmits<{ scopeChange: [] }>()
const archived = !!session.user?.legacyLastMonth
let accessStamp: string | undefined
let checking: AbortController | undefined
let detailRequest: AbortController | undefined
let requestSequence = 0

function clearRecords() {
  requestSequence++
  detailRequest?.abort()
  summary.value = undefined
  detail.value = undefined
  selectedId.value = undefined
  accessStamp = undefined
  unavailable.value = false
}

function startRequest() {
  loading.value = true
  failure.value = ''
  unavailable.value = false
  return ++requestSequence
}

async function load(polling = false) {
  checking?.abort()
  const check = checking = new AbortController()
  if (!polling) {
    clearRecords()
    startRequest()
  }
  try {
    // The historical assessment and its adjustment archive have independent scopes.
    const [result, archive] = await Promise.all([
      performanceApi.monthlyAdjustments(props.userId, props.month, props.dimension, check.signal),
      archived ? readArchiveStatus(props.month, check.signal) : undefined,
    ])
    if (check.signal.aborted) return
    if (archive?.accessStamp === 'NO_LEGACY') throw new Error('当前无权查看历史调整。')
    if (polling && accessStamp === archive?.accessStamp && JSON.stringify(summary.value) === JSON.stringify(result)) return
    clearRecords()
    if (polling) emit('scopeChange')
    accessStamp = archive?.accessStamp
    summary.value = result
    failure.value = ''
    loading.value = false
    const first = result.items[0]
    if (result.adjustmentsVisible && result.items.length === 1 && first) void selectRecord(first.id)
  } catch (error) {
    if (check.signal.aborted) return
    clearRecords()
    if (archived) emit('scopeChange')
    loading.value = false
    failure.value = describeError(error)
  } finally {
    if (checking === check) checking = undefined
  }
}

function matchesContext(record: AdjustmentDetail) {
  const dimension = record.moduleType === 'RD_PROJECT' ? 'TASK' : 'ISSUE'
  return record.userId === props.userId && record.assessmentMonth === compactAdjustmentMonth(props.month)
    && dimension === props.dimension
}

async function selectRecord(id: EntityId) {
  selectedId.value = id
  detail.value = undefined
  const request = startRequest()
  void nextTick(() => {
    if (request === requestSequence) backButton.value?.focus()
  })
  try {
    detailRequest?.abort()
    detailRequest = new AbortController()
    const result = await performanceAdjustmentApi.get(id, detailRequest.signal)
    if (request !== requestSequence) return
    if (matchesContext(result)) detail.value = result
    else unavailable.value = true
  } catch (error) {
    if (request !== requestSequence) return
    if (error instanceof ApiError && (error.status === 403 || error.status === 404)) {
      if (archived) {
        clearRecords()
        emit('scopeChange')
        loading.value = false
      }
      unavailable.value = true
    }
    else failure.value = describeError(error)
  } finally {
    if (request === requestSequence) loading.value = false
  }
}

function returnToList() {
  const id = selectedId.value
  requestSequence++
  selectedId.value = undefined
  detail.value = undefined
  loading.value = false
  failure.value = ''
  unavailable.value = false
  void nextTick(() => recordsTable.value?.querySelector<HTMLButtonElement>(`[data-adjustment-id="${id}"]`)?.focus())
}

function retry() {
  return selectedId.value ? selectRecord(selectedId.value) : load()
}

useArchivePolling(archived, () => !!checking, load)
onScopeDispose(() => {
  checking?.abort()
  clearRecords()
})
</script>

<template>
  <DetailsDrawer v-model="open" :title="session.user?.legacyLastMonth ? '绩效调整 · 历史只读' : '绩效调整'">
    <p v-if="summary && !detail" class="muted adjustment-context">
      {{ summary.displayName }} · {{ summary.month }} · 合计 {{ formatAdjustmentScore(summary.adjustmentScore) }} 分
    </p>
    <button v-if="selectedId && summary && summary.items.length > 1" ref="back-button"
      class="button adjustment-back" type="button" @click="returnToList">返回调整列表</button>
    <LoadFeedback :loading="loading" :failure="failure" @retry="retry">
      <div v-if="unavailable" class="load-feedback">
        <p role="status">这笔调整已变更或当前账号无权查看。请刷新当月记录。</p>
        <button class="button" type="button" @click="load()">刷新记录</button>
      </div>
      <AdjustmentRecordFields v-else-if="detail" :row="detail" />
      <template v-else-if="summary">
        <p v-if="summary.adjustmentCount === 0" class="muted">暂无绩效调整记录</p>
        <p v-else-if="!summary.adjustmentsVisible" class="muted">
          当月共有 {{ summary.adjustmentCount }} 笔绩效调整，当前账号无该人员的绩效调整明细查看权限。
        </p>
        <div v-else class="table-scroll">
          <table ref="records-table" class="list-table performance-drawer-table">
            <thead>
              <tr>
                <th scope="col" class="table-module">考核模块</th>
                <th scope="col" class="table-title">业务名称</th>
                <th scope="col" class="table-score">调整分值</th>
                <th scope="col" class="table-person">调整人</th>
                <th scope="col" class="table-date">调整日期</th>
                <th scope="col" class="table-action">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in summary.items" :key="item.id">
                <td>{{ adjustmentModuleLabels[item.moduleType] }}</td>
                <td class="table-title">
                  {{ adjustmentBusinessLabel(item) }}
                  <small v-if="item.businessNo && item.businessReadable" class="muted">{{ item.businessNo }}</small>
                </td>
                <td class="table-score">{{ formatAdjustmentScore(item.adjustmentScore) }}</td>
                <td class="table-person">{{ item.adjustedByName }}</td>
                <td class="table-date">{{ item.adjustedOn }}</td>
                <td class="table-action"><button class="text-button" type="button" :data-adjustment-id="item.id"
                  :aria-label="`${adjustmentModuleLabels[item.moduleType]} ${adjustmentBusinessLabel(item)} ${formatAdjustmentScore(item.adjustmentScore)} 分详情`"
                  @click="selectRecord(item.id)">详情</button></td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </LoadFeedback>
  </DetailsDrawer>
</template>

<style scoped>
.adjustment-context { margin-top: 0; overflow-wrap: anywhere; }
.adjustment-back { margin-bottom: 16px; }
</style>

<style scoped src="./performance-drawer-table.css"></style>
