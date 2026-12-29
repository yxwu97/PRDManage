<script setup lang="ts">
import { computed, onMounted, onScopeDispose, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { performanceAdjustmentApi, type AdjustmentDetail } from '../../api/performanceAdjustment'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import { isDecimalString } from '../../utils/decimalString'
import RecordHeading from '../../components/common/RecordHeading.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useListDrillBack } from '../../composables/useListReturn'
import { usePageReady } from '../../composables/usePageReturn'
import { usePageReturnStore } from '../../stores/pageReturn'
import { useSessionStore } from '../../stores/session'
import IssueOverviewDrawer from '../issue/IssueOverviewDrawer.vue'
import PresalesOverviewDrawer from '../presales/PresalesOverviewDrawer.vue'
import RdProjectDrawer from '../rd/RdProjectDrawer.vue'
import { objectBackLabel } from '../rd/presentation'
import { useReviewRefresh } from '../performance/review/reviewRefresh'
import { readArchiveStatus } from './archiveAccess'
import AdjustmentRecordFields from './AdjustmentRecordFields.vue'
import {
  adjustmentListPath, adjustmentMonthInput, formatAdjustmentScore, useAdjustmentDrawers, useAdjustmentRemoval,
} from './presentation'

const route = useRoute()
const router = useRouter()
const pageReturn = usePageReturnStore()
const session = useSessionStore()
const id = route.params.id as string
const source = useListDrillBack()
const from = computed(() => source.value || adjustmentListPath)
const canComment = computed(() => session.can('COMMENT', 'VIEW'))
const showComments = computed(() => canComment.value && route.query.tab === 'comments')
const anchor = isDecimalString(route.query.commentId) ? route.query.commentId : undefined
const row = ref<AdjustmentDetail>()
const writable = ref(false)
const loading = ref(true)
const failure = ref('')
const { ids, open, showPerson, showBusiness } = useAdjustmentDrawers()
const { row: deleting, open: deleteOpen, pending: deletingBusy, failure: deleteFailure,
  ask: askToDelete, confirm: confirmDelete } = useAdjustmentRemoval(async () => {
  await pageReturn.returnTo(router, from.value)
})
let active = true
let request: AbortController | undefined
const archiveMonth = ref('')
usePageReady(loading)

function clearDetail() {
  request?.abort()
  row.value = deleting.value = undefined
  loading.value = writable.value = deleteOpen.value = false
  failure.value = deleteFailure.value = ''
  for (const key of Object.keys(open) as (keyof typeof open)[]) {
    open[key] = false
    ids[key] = null
  }
}

async function refreshEntry() {
  await session.verify(true)
  if (!active || session.can('PERFORMANCE_ADJUSTMENT', 'VIEW')) return
  await router.replace({ name: session.user ? 'forbidden' : 'login' })
}

const access = useReviewRefresh(() => archiveMonth.value, {
  async read(month, signal) {
    const next = await readArchiveStatus(month, signal)
    if (next.accessStamp === 'NO_LEGACY') throw new Error('当前无权查看历史调整。')
    return next
  },
  clear: clearDetail,
  changed: () => { void load() },
  reauthorize: () => load(true),
})
watch(access.failure, error => {
  if (error) void refreshEntry().catch(() => { /* Keep hidden until the next check. */ })
})

async function load(reauthorized = false) {
  clearDetail()
  const { signal } = request = new AbortController()
  loading.value = true
  try {
    if (reauthorized) await refreshEntry()
    if (signal.aborted) return
    if (!archiveMonth.value) {
      const [result, context] = await Promise.all([performanceAdjustmentApi.get(id, signal), performanceAdjustmentApi.context(signal)])
      if (signal.aborted) return
      if (context.cutoverState !== 'ACTIVE') {
        row.value = result
        writable.value = context.cutoverState === 'DISABLED'
        return
      }
      // The direct link has no month. Never display a response from before the first scope check.
      archiveMonth.value = adjustmentMonthInput(result.assessmentMonth)
    }
    if (!reauthorized && !await access.verify()) return
    if (signal.aborted) return
    const detail = await performanceAdjustmentApi.get(id, signal)
    if (!signal.aborted) row.value = detail
  } catch (error) {
    if (!signal.aborted) failure.value = describeError(error)
  } finally {
    if (!signal.aborted) loading.value = false
  }
}

onMounted(() => load())
onScopeDispose(() => {
  active = false
  request?.abort()
})
</script>

<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回绩效调整') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="access.failure.value || failure" @retry="load()">
    <template v-if="row">
      <RecordHeading :title="row.assessmentMonth + ' · ' + row.userName" :number="row.id">
        <template #actions>
          <RouterLink v-if="writable && session.can('PERFORMANCE_ADJUSTMENT', 'EDIT')" class="button primary"
            :to="{ name: 'performance-adjustment-edit', params: { id }, query: { from: route.fullPath } }">编辑</RouterLink>
          <button v-if="writable && session.can('PERFORMANCE_ADJUSTMENT', 'DELETE')" class="button danger-button" type="button"
            @click="askToDelete(row)">删除</button>
        </template>
      </RecordHeading>
      <nav v-if="canComment" class="actions detail-tabs" aria-label="绩效调整详情页签">
        <RouterLink class="button" :class="{ active: !showComments }"
          :to="{ path: route.path, query: { from } }">调整信息</RouterLink>
        <RouterLink class="button" :class="{ active: showComments }"
          :to="{ path: route.path, query: { from, tab: 'comments' } }">评论</RouterLink>
      </nav>
      <p v-if="!writable" class="muted">历史只读，暂不开放修改</p>
      <CommentPanel v-if="showComments" :read-only="!writable" target="PERFORMANCE_ADJUSTMENT" :target-id="id" :anchor-id="anchor" />
      <section v-else class="surface adjustment-details">
        <AdjustmentRecordFields :row="row" interactive @person="showPerson" @business="showBusiness" />
      </section>
    </template>
  </LoadFeedback>
  <template v-if="row">
    <PersonDetailDrawer v-model="open.person" :user-id="ids.person" :from="route.fullPath" />
    <IssueOverviewDrawer v-model="open.ISSUE" :issue-id="ids.ISSUE" :from="route.fullPath" />
    <PresalesOverviewDrawer v-model="open.PRESALES_SUPPORT" :support-id="ids.PRESALES_SUPPORT" :from="route.fullPath" />
    <RdProjectDrawer v-model="open.RD_PROJECT" :project-id="ids.RD_PROJECT" :from="route.fullPath" readonly />
  </template>
  <ModalPanel v-if="row" v-model="deleteOpen" title="删除绩效调整" :dismissible="!deletingBusy">
    <p>确认删除 {{ row.userName }} 的 {{ row.assessmentMonth }} 绩效调整（{{ formatAdjustmentScore(row.adjustmentScore) }} 分）？</p>
    <p v-if="deleteFailure" class="inline-error" role="alert">{{ deleteFailure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="deletingBusy" @click="deleteOpen = false">取消</button>
      <button class="button primary" type="button" :disabled="deletingBusy" @click="confirmDelete">确认删除</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.adjustment-details { padding: 20px; }
.danger-button { color: var(--danger); }
</style>
