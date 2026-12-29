<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { supportType } from '../../api/supportTypes'
import { supportSyncFor, presalesReasonLabels, type PresalesOaSource } from '../../api/oaSync'
import type { EntityId } from '../../utils/decimalString'
import { formatTime } from '../../utils/format'
import { describeError } from '../../composables/useFormFeedback'
import LoadFeedback from '../../components/common/LoadFeedback.vue'

const workflow = supportType(useRoute().query.workflowType)
const presalesOaSyncApi = supportSyncFor(workflow)
const props = defineProps<{ supportId: EntityId }>()
const source = ref<PresalesOaSource | null>()
const loading = ref(false)
const loadError = ref('')
let active = true
const labels: Record<string, string> = {
  DANH: '单号', YUJWCRQ: '预计完成日期', SHENQRQ: '申请日期', QICR: '起草人', SHENQR: '申请人', KEHMC: '客户名称',
  RENWCLR: '任务处理人', KEFXQMS: '客服需求描述', YIJIAN_RWFZR: '任务负责人意见', BAOGAO1: '报告',
  LIUCZT: '归档状态', GUIDRQ: '归档日期', NODENAME: '当前处理节点', TJRQ05: '05 节点提交时间', TJRQ05D: '05D 节点提交时间',
  RENWUMC: '任务名称', ZERENREN: '责任人', RENWUMS: '任务描述', JIHUAWCRQ: '计划完成日期', SHIJIWCSJ: '实际完成时间',
  RENWUWCQK: '任务完成情况', WANCHENGZT: '任务完成状态', TJRQ02: '02 节点提交时间', GUIDZT: '归档状态',
  KEHUMC: '客户', JINCHANGQR: '实施进场需确认', RUANJSSNR: '软件实施内容描述', JIHRJDZRQ: '计划软件定制需求交付日期',
  RUANJFZR: '软件负责人', CHULSM: '处理说明', TIJSJ: '06 软件处理节点提交时间',
  YONGHMC: '用户名称', KEHXQMS: '客服需求描述', GONGCSCL: '工程师处理', YJ: '意见', FUWRY: '服务人员', WEIHZJ1: '维护总结',
}

async function load() {
  if (loading.value) return
  loading.value = true
  loadError.value = ''
  try {
    const data = await presalesOaSyncApi.source(props.supportId)
    if (active) {
      source.value = data
    }
  } catch (error) {
    if (active) loadError.value = describeError(error)
  } finally {
    if (active) loading.value = false
  }
}

const dateReasons = {
  UNVERIFIED: '尚无可信 OA 预计完成日期，请等待同步',
  VALUE: '采用 OA 预计完成日期',
  CARRIED: '本次未提供，沿用上次有效日期',
  MISSING: 'OA 未提供预计完成日期',
  CLEARED: 'OA 已清空预计完成日期',
  INVALID: 'OA 日期无效或存在冲突',
}

function rawValue(value: unknown) {
  return value === null || value === undefined || value === '' ? '—' : value
}

onMounted(load)
onBeforeUnmount(() => { active = false })
</script>

<template>
  <LoadFeedback :loading="loading" :failure="loadError" :empty="source === null" empty-text="暂无 OA 来源记录" @retry="load">
    <template v-if="source">
      <dl class="record-details">
        <dt>OA 单号</dt><dd class="mono">{{ source.danh }}</dd>
        <dt>同步时间</dt><dd>{{ formatTime(source.syncedAt) }}</dd>
        <dt>客户关联</dt><dd>{{ source.customerName || '未关联' }}</dd>
        <dt>待维护原因</dt><dd>{{ source.pendingReasons.map(reason => presalesReasonLabels[reason]).join('、') || '无' }}</dd>
        <template v-if="source.expectedState">
          <dt>预计完成日期</dt><dd>{{ source.expectedDate || '—' }}</dd>
          <dt>日期依据</dt><dd>{{ dateReasons[source.expectedState] }}<span v-if="source.expectedState === 'INVALID'">{{ source.expectedDate ? '，沿用上次有效日期' : '，暂无可信日期' }}</span></dd>
        </template>
      </dl>
      <p v-if="source.expectedState">原始记录显示最近收到的内容，预计完成日期以成功批次为准。</p>
      <details v-for="(row, index) in source.rawRows" :key="index" :open="index === 0">
        <summary>OA 原始记录 {{ index + 1 }} / {{ source.rawRows.length }}</summary>
        <dl class="record-details source-fields">
          <template v-for="(value, key) in row" :key="key">
            <dt>{{ labels[key.toUpperCase()] || key }}</dt><dd>{{ rawValue(value) }}</dd>
          </template>
        </dl>
      </details>
    </template>
  </LoadFeedback>
</template>

<style scoped>
details { margin-top: 12px; }
summary { cursor: pointer; font-weight: 600; }
.source-fields { padding: 12px 0; grid-template-columns: minmax(110px, max-content) minmax(0, 1fr); }
</style>
