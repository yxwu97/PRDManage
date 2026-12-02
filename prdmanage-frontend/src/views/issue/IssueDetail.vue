<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { issueApi, type IssueDetail } from '../../api/issue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import RichTextDisplay from '../../components/editor/RichTextDisplay.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { formatTime } from '../../utils/format'
import { isDecimalString } from '../../utils/decimalString'
import IssueActions from './IssueActions.vue'
import OaIssueSourcePanel from './OaIssueSourcePanel.vue'
import IssueInfo from './IssueInfo.vue'
import { objectBackLabel, returnPath, roleLabels } from '../rd/presentation'
import { issueStatuses, issueTransitionActions } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const from = returnPath(route.query.from, '/issues')
const canComment = computed(() => session.can('COMMENT', 'VIEW'))
const canReadDocuments = computed(() => session.can('DOCUMENT', 'VIEW'))
const showComments = computed(() => canComment.value && route.query.tab === 'comments')
const showDocuments = computed(() => canReadDocuments.value && route.query.tab === 'documents')
const anchor = isDecimalString(route.query.commentId) ? route.query.commentId : undefined
const issue = ref<IssueDetail>()
const loading = ref(false)
const failure = ref('')
const sourceOpen = ref(false)
const { notify } = useNotice()
let sourceRequest = 0
watch(sourceOpen, () => { sourceRequest++ }, { flush: 'sync' })
onBeforeUnmount(() => { sourceRequest++ })

async function load() {
  loading.value = true
  failure.value = ''
  try {
    issue.value = await issueApi.get(id)
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    loading.value = false
  }
}

async function refreshIssue(version: IssueDetail['version']) {
  if (!sourceOpen.value || route.params.id !== id || !issue.value) return
  const request = ++sourceRequest
  issue.value = { ...issue.value, version }
  const current = issue.value
  try {
    const updated = await issueApi.get(id)
    if (sourceIsCurrent(request) && issue.value === current) issue.value = updated
  } catch (error) {
    if (sourceIsCurrent(request)) notify('工单详情刷新失败。' + describeError(error))
  }
}

function sourceIsCurrent(request: number) {
  return request === sourceRequest && sourceOpen.value && route.params.id === id
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, from.startsWith('/issues') ? '返回工单清单' : '返回来源') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <template v-if="issue">
      <RecordHeading :title="issue.title" :number="issue.issueNo">
        <template #actions>
          <IssueActions :issue="issue" @changed="issue = $event" />
          <button v-if="issue.hasOaSource" class="button" type="button" aria-haspopup="dialog"
            @click="sourceOpen = true">OA 来源</button>
          <RouterLink v-if="issue.rdProjectId && session.can('RD_TASK', 'CREATE')" class="button" :to="{ path: '/tasks/new', query: { projectId: issue.rdProjectId, sourceIssueId: issue.id, from: route.fullPath } }">创建派生任务</RouterLink>
          <RouterLink v-if="session.can('ISSUE', 'EDIT')" class="button primary"
            :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <nav class="actions detail-tabs" aria-label="工单详情页签">
        <RouterLink class="button" :class="{ active: !showComments && !showDocuments }" :to="{ path: route.path, query: { from } }">工单信息</RouterLink>
        <RouterLink v-if="canReadDocuments" class="button" :class="{ active: showDocuments }"
          :to="{ path: route.path, query: { from, tab: 'documents' } }">文档</RouterLink>
        <RouterLink v-if="canComment" class="button" :class="{ active: showComments }"
          :to="{ path: route.path, query: { from, tab: 'comments' } }">评论</RouterLink>
      </nav>
      <CommentPanel v-if="showComments" target="ISSUE" :target-id="id" :anchor-id="anchor" />
      <DocumentList v-else-if="showDocuments" target="ISSUE" :target-id="id" />
      <template v-else>
        <section class="surface issue-panel issue-summary"><IssueInfo :issue="issue" /></section>
        <section class="surface issue-panel">
          <h2>问题描述</h2><RichTextDisplay :html="issue.problemHtml" />
          <template v-if="issue.reproductionSteps"><h3>复现步骤</h3><p class="long-text">{{ issue.reproductionSteps }}</p></template>
          <template v-if="issue.description"><h3>说明</h3><p class="long-text">{{ issue.description }}</p></template>
        </section>
        <section class="surface issue-panel">
          <h2>解决方案</h2>
          <RichTextDisplay v-if="issue.solutionHtml" :html="issue.solutionHtml" />
          <p v-else class="muted">暂无解决方案</p>
        </section>
        <section class="surface issue-panel">
          <h2>参与人</h2>
          <dl class="record-details"><template v-for="(label, role) in roleLabels" :key="role">
            <dt>{{ label }}</dt><dd>{{ issue.participants.filter(person => person.role === role).map(person => person.displayName).join('、') || '—' }}</dd>
          </template></dl>
        </section>
        <section class="surface issue-panel"><h2>附件</h2><PrivateAttachments :model-value="issue.attachments.filter(item => item.purpose === 'ATTACHMENT')" purpose="ISSUE_ATTACHMENT" readonly />
          <p v-if="!issue.attachments.some(item => item.purpose === 'ATTACHMENT')" class="muted">暂无附件</p>
        </section>
        <section class="surface issue-panel"><h2>状态流水</h2>
          <ol v-if="issue.transitions.length" class="transitions">
            <li v-for="entry in issue.transitions" :key="entry.id">
              <strong>{{ issueTransitionActions[entry.action] }}</strong> <span>{{ issueStatuses[entry.fromStatus] }} → {{ issueStatuses[entry.toStatus] }}</span>
              <div class="muted">{{ entry.actorName }} · {{ formatTime(entry.createTime) }}</div>
              <p v-if="entry.reason" class="long-text">退回原因：{{ entry.reason }}</p>
              <p v-if="entry.verificationNote" class="long-text">验证说明：{{ entry.verificationNote }}</p>
            </li>
          </ol>
          <p v-else class="muted">暂无状态变更</p>
        </section>
      </template>
    </template>
  </LoadFeedback>
  <DetailsDrawer v-model="sourceOpen" title="OA 来源详情">
    <OaIssueSourcePanel v-if="sourceOpen && issue?.hasOaSource" :key="issue.id" :issue="issue"
      @customer-changed="refreshIssue" />
  </DetailsDrawer>
</template>
<style scoped>
.issue-panel { padding: 20px; margin-bottom: 16px; }
.issue-panel h2 { margin-bottom: 12px; }
.detail-tabs { margin-bottom: 12px; }
.issue-panel h3 { font-size: 14px; margin: 18px 0 5px; }
.issue-summary :deep(.record-details) { grid-template-columns: repeat(3, minmax(65px, max-content) minmax(90px, 1fr)); }
.long-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.transitions { padding-left: 20px; }
.transitions li { padding: 6px 0 10px; }
.transitions li + li { border-top: 1px solid var(--border); }
@media (max-width: 1120px) { .issue-summary :deep(.record-details) { grid-template-columns: repeat(2, minmax(65px, max-content) 1fr); } }
@media (max-width: 760px) { .issue-summary :deep(.record-details) { grid-template-columns: minmax(65px, max-content) 1fr; } }
</style>
