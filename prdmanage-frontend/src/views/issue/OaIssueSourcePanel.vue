<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { issueSyncFor, reasonLabels, type OaSource } from '../../api/oaSync'
import type { IssueDetail } from '../../api/issue'
import { describeError } from '../../composables/useFormFeedback'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { formatTime } from '../../utils/format'

import { useRoute } from 'vue-router'
const operations = useRoute().query.workflowType === 'BSCM04'
const oaSyncApi = issueSyncFor(operations)

const props = defineProps<{ issue: IssueDetail }>()
const source = ref<OaSource | null>()
const loading = ref(false)
const loadError = ref('')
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
  if (loading.value) return
  const issueId = props.issue.id
  loading.value = true
  loadError.value = ''
  try {
    const result = await oaSyncApi.source(issueId)
    if (!isCurrent(issueId)) return
    source.value = result
  } catch (e) {
    if (isCurrent(issueId)) loadError.value = describeError(e)
  } finally {
    if (isCurrent(issueId)) loading.value = false
  }
}

onBeforeUnmount(() => { active = false })
onMounted(load)
</script>
<template>
  <LoadFeedback :loading="loading" :failure="loadError" :empty="source === null" empty-text="暂无 OA 来源记录" @retry="load">
    <template v-if="source">
      <dl class="record-details">
        <dt>OA 单号</dt><dd class="mono">{{ source.danh }}</dd>
        <dt>同步时间</dt><dd>{{ formatTime(source.syncedAt) }}</dd>
        <dt>客户关联</dt><dd>{{ source.customerName || '未关联' }}</dd>
        <dt>待维护原因</dt><dd>{{ source.pendingReasons.map(reason => reasonLabels[reason]).join('、') || '无' }}</dd>
      </dl>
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
