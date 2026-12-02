<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { presalesApi, type PresalesDetail } from '../../api/presales'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import RichTextDisplay from '../../components/editor/RichTextDisplay.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { isDecimalString, type EntityVersion } from '../../utils/decimalString'
import { formatTime } from '../../utils/format'
import DocumentList from '../collaboration/DocumentList.vue'
import { objectBackLabel, returnPath, roleLabels } from '../rd/presentation'
import OaPresalesSourcePanel from './OaPresalesSourcePanel.vue'
import PresalesActions from './PresalesActions.vue'
import PresalesInfo from './PresalesInfo.vue'
import { presalesRichFields, presalesStatuses, presalesTransitionActions } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const from = returnPath(route.query.from, '/presales-supports')
const canComment = computed(() => session.can('COMMENT', 'VIEW'))
const canReadDocuments = computed(() => session.can('DOCUMENT', 'VIEW'))
const showComments = computed(() => canComment.value && route.query.tab === 'comments')
const showDocuments = computed(() => canReadDocuments.value && route.query.tab === 'documents')
const anchor = isDecimalString(route.query.commentId) ? route.query.commentId : undefined
const support = ref<PresalesDetail>()
const attachments = computed(() => support.value?.attachments.filter(file => file.purpose === 'ATTACHMENT') ?? [])
const loading = ref(false)
const failure = ref('')
const sourceOpen = ref(false)
const { notify } = useNotice()
let active = true

async function load() {
  loading.value = true
  failure.value = ''
  try {
    const data = await presalesApi.get(id)
    if (active) support.value = data
  } catch (error) {
    if (active) failure.value = describeError(error)
  } finally {
    if (active) loading.value = false
  }
}

async function refreshCustomer(version: EntityVersion) {
  if (!support.value) return
  support.value = { ...support.value, version }
  const current = support.value
  try {
    const updated = await presalesApi.get(id)
    if (active && support.value === current) support.value = updated
  } catch (error) {
    if (active && support.value === current) notify('售前技术支持详情刷新失败。' + describeError(error))
  }
}

function tabLink(next?: 'documents' | 'comments') {
  return { path: route.path, query: { from, tab: next, commentId: next === 'comments' ? anchor : undefined } }
}

onMounted(load)
onBeforeUnmount(() => { active = false })
</script>

<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回售前技术支持清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <template v-if="support">
      <RecordHeading :title="support.title" :number="support.supportNo">
        <template #actions>
          <PresalesActions :support="support" @changed="support = $event" />
          <button v-if="support.hasOaSource" class="button" type="button" aria-haspopup="dialog" @click="sourceOpen = true">OA 来源</button>
          <RouterLink v-if="session.can('PRESALES_SUPPORT', 'EDIT')" class="button primary" :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <nav class="actions detail-tabs" aria-label="售前技术支持详情页签">
        <RouterLink class="button" :class="{ active: !showDocuments && !showComments }" :to="tabLink()">支持信息</RouterLink>
        <RouterLink v-if="canReadDocuments" class="button" :class="{ active: showDocuments }" :to="tabLink('documents')">文档</RouterLink>
        <RouterLink v-if="canComment" class="button" :class="{ active: showComments }" :to="tabLink('comments')">评论</RouterLink>
      </nav>
      <CommentPanel v-if="showComments" target="PRESALES_SUPPORT" :target-id="id" :anchor-id="anchor" />
      <DocumentList v-else-if="showDocuments" target="PRESALES_SUPPORT" :target-id="id" />
      <template v-else>
        <section class="surface support-panel support-summary"><PresalesInfo :support="support" /></section>
        <section v-for="field in presalesRichFields" :key="field.name" class="surface support-panel">
          <h2>{{ field.label }}</h2>
          <RichTextDisplay v-if="support[field.name]" :html="support[field.name]!" />
          <p v-else class="muted">暂无内容</p>
        </section>
        <section v-if="support.description" class="surface support-panel">
          <h2>说明</h2><p class="long-text">{{ support.description }}</p>
        </section>
        <section class="surface support-panel">
          <h2>参与人</h2>
          <dl class="record-details"><template v-for="(label, role) in roleLabels" :key="role">
            <dt>{{ label }}</dt>
            <dd>{{ support.participants.filter(person => person.role === role).map(person => person.displayName).join('、') || '—' }}</dd>
          </template></dl>
        </section>
        <section class="surface support-panel">
          <h2>附件</h2>
          <PrivateAttachments v-if="attachments.length" :model-value="attachments" purpose="PRESALES_ATTACHMENT" readonly />
          <p v-else class="muted">暂无附件</p>
        </section>
        <section class="surface support-panel">
          <h2>状态流水</h2>
          <ol v-if="support.transitions.length" class="transitions">
            <li v-for="entry in support.transitions" :key="entry.id">
              <strong>{{ presalesTransitionActions[entry.action] }}</strong>
              <span> {{ presalesStatuses[entry.fromStatus] }} → {{ presalesStatuses[entry.toStatus] }}</span>
              <div class="muted">{{ entry.actorName }} · {{ formatTime(entry.createTime) }}</div>
              <p v-if="entry.reason" class="long-text">退回原因 {{ entry.reason }}</p>
            </li>
          </ol>
          <p v-else class="muted">暂无状态变更</p>
        </section>
      </template>
    </template>
  </LoadFeedback>
  <DetailsDrawer v-model="sourceOpen" title="OA 来源详情">
    <OaPresalesSourcePanel v-if="sourceOpen && support?.hasOaSource" :support-id="support.id" @customer-changed="refreshCustomer" />
  </DetailsDrawer>
</template>

<style scoped>
.support-panel { padding: 20px; margin-bottom: 16px; }
.support-panel h2 { margin-bottom: 12px; }
.detail-tabs { margin-bottom: 12px; }
.support-summary :deep(.record-details) { grid-template-columns: repeat(3, minmax(65px, max-content) minmax(90px, 1fr)); }
.long-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.transitions { padding-left: 20px; }
.transitions li { padding: 6px 0 10px; }
.transitions li + li { border-top: 1px solid var(--border); }
@media (max-width: 1120px) { .support-summary :deep(.record-details) { grid-template-columns: repeat(2, minmax(65px, max-content) 1fr); } }
@media (max-width: 760px) { .support-summary :deep(.record-details) { grid-template-columns: minmax(65px, max-content) 1fr; } }
</style>
