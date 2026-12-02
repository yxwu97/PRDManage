<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { commentApi, type CommentRecord, type CommentSegment, type CommentTarget } from '../../api/comment'
import { useSessionStore } from '../../stores/session'
import { describeError } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { formatTime } from '../../utils/format'
import LoadFeedback from '../common/LoadFeedback.vue'
import ModalPanel from '../common/ModalPanel.vue'
import PrivateAttachments from '../common/PrivateAttachments.vue'
import CommentComposer from './CommentComposer.vue'
import { commentDraft, discardCommentDraft } from './commentDrafts'

const props = defineProps<{
  target: CommentTarget
  targetId: string
  readOnly?: boolean
  anchorId?: string
}>()
const session = useSessionStore()
const { notify } = useNotice()

interface Page {
  items: CommentRecord[]
  next: string | null
  loaded: boolean
  loading: boolean
  error: string
}

type Mode = { action: 'publish' } | { action: 'reply' | 'edit'; comment: CommentRecord }

const pages = reactive(new Map<string, Page>())
const expanded = reactive(new Set<string>())
const replyCountStatus = reactive(new Map<string, { request: number; failed?: boolean }>())
const mode = ref<Mode>({ action: 'publish' })
const composer = ref<HTMLElement>()
const sending = ref(false)
const uploading = ref(false)
const sendError = ref('')
const anchorError = ref('')
const highlighted = ref('')
const deleteOpen = ref(false)
const deleting = ref(false)
const deleteError = ref('')
const removal = ref<CommentRecord>()
let replyCountRequest = 0

const draftKey = computed(() => [
  session.user?.id, props.target, props.targetId, mode.value.action,
  'comment' in mode.value ? mode.value.comment.id : '',
].join(':'))
const draft = computed(() => commentDraft(draftKey.value, mode.value.action === 'edit' ? mode.value.comment.body : []))
const nonEmpty = computed(() => draft.value.body.some(segment =>
  segment.type === 'mention' || segment.text.trim().length > 0,
))
const visibleRows = computed(() => {
  const rows: Array<{ key: string; comment?: CommentRecord; parent?: CommentRecord }> = []
  const visit = (parent?: CommentRecord) => {
    const page = pages.get(parent?.id ?? '')
    if (!page) return
    for (const comment of page.items) {
      rows.push({ key: comment.id, comment })
      if (expanded.has(comment.id)) visit(comment)
    }
    if (parent && (page.next || page.error || page.loading)) rows.push({ key: `more-${parent.id}`, parent })
  }
  visit()
  return rows
})

function pageFor(parent: string | null) {
  const key = parent ?? ''
  if (!pages.has(key)) pages.set(key, { items: [], next: null, loaded: false, loading: false, error: '' })
  return pages.get(key)!
}
const roots = pageFor(null)

function compare(a: CommentRecord, b: CommentRecord) {
  return Date.parse(a.createTime) - Date.parse(b.createTime) ||
    a.id.length - b.id.length || a.id.localeCompare(b.id)
}

function merge(page: Page, values: CommentRecord[], parent: string | null) {
  const combined = new Map(page.items.map(row => [row.id, row]))
  values.forEach(row => combined.set(row.id, row))
  page.items = [...combined.values()].sort((a, b) => parent ? compare(a, b) : compare(b, a))
}

async function loadPage(parent: string | null, more = false) {
  const page = pageFor(parent)
  if (page.loading) return
  page.loading = true
  page.error = ''
  try {
    const result = await commentApi.list(props.target, props.targetId, parent, more ? page.next : undefined)
    merge(page, result.items, parent)
    page.loaded = true
    page.next = result.nextCursor
  } catch (error) {
    page.error = describeError(error)
  } finally {
    page.loading = false
  }
}

async function toggle(comment: CommentRecord) {
  if (expanded.delete(comment.id)) return
  expanded.add(comment.id)
  if (!pageFor(comment.id).loaded) await loadPage(comment.id)
}

async function locate() {
  if (!props.anchorId) return
  try {
    const result = await commentApi.anchor(props.target, props.targetId, props.anchorId)
    const path = [...result.ancestors, result.comment]
    await Promise.all(path.map(comment => comment.parentId && !pageFor(comment.parentId).loaded
      ? loadPage(comment.parentId) : Promise.resolve()))
    for (const comment of path) {
      merge(pageFor(comment.parentId), [comment], comment.parentId)
      if (comment.id !== result.comment.id) expanded.add(comment.id)
    }
    highlighted.value = result.comment.id
    await nextTick()
    const element = document.getElementById('prd-comment-' + result.comment.id)
    element?.scrollIntoView({ block: 'center' })
    element?.focus({ preventScroll: true })
  } catch {
    anchorError.value = '内容已不可访问'
  }
}

async function start(action: 'reply' | 'edit', comment: CommentRecord) {
  if (sending.value || uploading.value) return
  mode.value = { action, comment }
  sendError.value = ''
  await nextTick()
  composer.value?.scrollIntoView({ block: 'nearest' })
  composer.value?.querySelector<HTMLElement>('[role="textbox"]')?.focus({ preventScroll: true })
}

function cancel() {
  discardCommentDraft(draftKey.value)
  mode.value = { action: 'publish' }
  sendError.value = ''
}

function payload(segments: CommentSegment[]) {
  return segments.map<CommentSegment>(segment => segment.type === 'text'
    ? { type: 'text', text: segment.text }
    : { type: 'mention', userId: segment.userId })
}

function activeRequest(segments: CommentSegment[], fileIds: string[]) {
  const fingerprint = JSON.stringify([segments, fileIds])
  if (fingerprint !== draft.value.fingerprint || !draft.value.requestId) {
    draft.value.fingerprint = fingerprint
    const bytes = crypto.getRandomValues(new Uint8Array(16))
    draft.value.requestId = Array.from(bytes, value => value.toString(16).padStart(2, '0')).join('')
  }
  return draft.value.requestId
}

async function refreshReplyCount(parentId: string) {
  const request = ++replyCountRequest
  replyCountStatus.set(parentId, { request })
  try {
    const { comment } = await commentApi.anchor(props.target, props.targetId, parentId)
    if (replyCountStatus.get(parentId)?.request !== request) return
    merge(pageFor(comment.parentId), [comment], comment.parentId)
    replyCountStatus.delete(parentId)
  } catch {
    if (replyCountStatus.get(parentId)?.request === request) {
      replyCountStatus.set(parentId, { request, failed: true })
    }
  }
}

function replyToggleText(comment: CommentRecord) {
  if (expanded.has(comment.id)) return '收起回复'
  return replyCountStatus.has(comment.id) ? '查看回复' : `查看 ${comment.replyCount} 条回复`
}

async function save() {
  if (sending.value || uploading.value || !nonEmpty.value) return
  sending.value = true
  sendError.value = ''
  try {
    const state = mode.value
    const body = payload(draft.value.body)
    const attachmentFileIds = draft.value.files.map(file => file.fileId)
    const parentId = state.action === 'reply' ? state.comment.id : null
    const result = state.action === 'edit'
      ? await commentApi.edit(props.target, props.targetId, state.comment.id, { version: state.comment.version, body })
      : await commentApi.publish(props.target, props.targetId, {
        parentId, clientRequestId: activeRequest(body, attachmentFileIds), body, attachmentFileIds,
      })
    merge(pageFor(result.parentId), [result], result.parentId)
    draft.value.body = []
    draft.value.files = []
    draft.value.fingerprint = undefined
    draft.value.requestId = undefined
    cancel()
    notify(state.action === 'edit' ? '评论已保存' : '评论已发布')
    if (result.parentId && state.action === 'reply') {
      expanded.add(result.parentId)
      const refresh = refreshReplyCount(result.parentId)
      if (!pageFor(result.parentId).loaded) await loadPage(result.parentId)
      await refresh
    }
  } catch (error) {
    sendError.value = describeError(error)
  } finally {
    sending.value = false
  }
}

function askRemoval(comment: CommentRecord) {
  removal.value = comment
  deleteError.value = ''
  deleteOpen.value = true
}

async function remove() {
  if (!removal.value || deleting.value) return
  deleting.value = true
  deleteError.value = ''
  try {
    const result = await commentApi.remove(props.target, props.targetId, removal.value.id)
    merge(pageFor(result.parentId), [result], result.parentId)
    if ('comment' in mode.value && mode.value.comment.id === result.id) cancel()
    deleteOpen.value = false
  } catch (error) {
    deleteError.value = describeError(error)
  } finally {
    deleting.value = false
  }
}

onMounted(async () => {
  await loadPage(null)
  await locate()
})
</script>

<template>
  <section class="surface comment-panel" aria-label="评论区">
    <h2>评论</h2>
    <p v-if="anchorError" class="inline-error" role="alert">{{ anchorError }}</p>
    <LoadFeedback :loading="roots.loading && !roots.loaded" :failure="!roots.loaded ? roots.error : ''" @retry="loadPage(null)">
      <p v-if="roots.loaded && !roots.items.length" class="muted">暂无评论</p>
      <div class="comment-thread">
        <template v-for="row in visibleRows" :key="row.key">
          <article v-if="row.comment" :id="'prd-comment-' + row.comment.id" tabindex="-1" class="comment-row"
            :class="{ highlighted: highlighted === row.comment.id }"
            :style="{ '--comment-depth': Math.min(row.comment.depth, 3) }">
            <div class="comment-head">
              <strong>{{ row.comment.author.displayName }}</strong>
              <span v-if="row.comment.depth > 3 && row.comment.replyToAuthor">回复 @{{ row.comment.replyToAuthor.displayName }}</span>
              <time :datetime="row.comment.createTime">{{ formatTime(row.comment.createTime) }}</time>
            </div>
            <p v-if="row.comment.state === 'REMOVED'" class="muted comment-body">评论已删除</p>
            <p v-else class="comment-body"><template v-for="(segment, index) in row.comment.body" :key="index">
              <span v-if="segment.type === 'mention'" class="comment-mention">@{{ segment.displayName ?? segment.userId }}</span>
              <span v-else>{{ segment.text }}</span>
            </template></p>
            <PrivateAttachments v-if="row.comment.state === 'ACTIVE' && row.comment.attachments?.length"
              :model-value="row.comment.attachments" purpose="COMMENT_ATTACHMENT" readonly />
            <div class="actions comment-controls">
              <button v-if="row.comment.hasChildren || expanded.has(row.comment.id) || replyCountStatus.has(row.comment.id)"
                class="text-button" type="button" :aria-expanded="expanded.has(row.comment.id)" @click="toggle(row.comment)">
                {{ replyToggleText(row.comment) }}
              </button>
              <template v-if="!readOnly">
                <button v-if="row.comment.availableActions.includes('REPLY') && session.can('COMMENT', 'CREATE')" class="text-button" type="button"
                  :disabled="sending || uploading" @click="start('reply', row.comment)">回复</button>
                <button v-if="row.comment.availableActions.includes('EDIT') && session.can('COMMENT', 'EDIT')" class="text-button" type="button"
                  :disabled="sending || uploading" @click="start('edit', row.comment)">编辑评论</button>
                <button v-if="row.comment.availableActions.includes('DELETE') && session.can('COMMENT', 'DELETE')" class="text-button" type="button"
                  :disabled="sending || uploading" @click="askRemoval(row.comment)">删除评论</button>
              </template>
            </div>
            <div v-if="replyCountStatus.get(row.comment.id)?.failed" class="actions comment-controls">
              <span class="inline-error" role="alert">回复已发布，回复数量刷新失败。</span>
              <button type="button" class="text-button" @click="refreshReplyCount(row.comment.id)">重试刷新数量</button>
            </div>
          </article>
          <div v-else-if="row.parent" class="comment-more"
            :style="{ '--comment-depth': Math.min(row.parent.depth + 1, 3) }">
            <p v-if="pageFor(row.parent.id).error" class="inline-error" role="alert">{{ pageFor(row.parent.id).error }}</p>
            <button type="button" class="text-button" :disabled="pageFor(row.parent.id).loading"
              @click="loadPage(row.parent.id, pageFor(row.parent.id).loaded)">加载更多回复</button>
          </div>
        </template>
      </div>
      <p v-if="roots.loaded && roots.error" class="inline-error" role="alert">{{ roots.error }}</p>
      <button v-if="roots.next" class="button" type="button" :disabled="roots.loading"
        @click="loadPage(null, true)">加载更多评论</button>
    </LoadFeedback>
    <p v-if="readOnly" class="muted">归档对象仅可查看评论</p>
    <form v-else-if="session.can('COMMENT', mode.action === 'edit' ? 'EDIT' : 'CREATE')" ref="composer" class="comment-form" @submit.prevent="save">
      <p v-if="mode.action !== 'publish'" class="comment-mode">
        {{ mode.action === 'edit' ? '编辑评论' : `回复 @${mode.comment.author.displayName}` }}
      </p>
      <CommentComposer :key="draftKey" v-model="draft.body" :target="target" :target-id="targetId" :disabled="sending" />
      <PrivateAttachments v-if="mode.action !== 'edit'" :key="'attachments:' + draftKey" v-model="draft.files"
        purpose="COMMENT_ATTACHMENT" :readonly="sending" @busy="uploading = $event" />
      <p v-if="sendError" class="inline-error" role="alert">{{ sendError }}</p>
      <div class="actions comment-actions">
        <button v-if="mode.action !== 'publish'" type="button" class="button" :disabled="sending || uploading" @click="cancel">取消</button>
        <button class="button primary" type="submit" :disabled="sending || uploading || !nonEmpty">
          {{ mode.action === 'edit' ? '保存评论' : mode.action === 'reply' ? '发布回复' : '发布评论' }}
        </button>
      </div>
    </form>
    <ModalPanel v-model="deleteOpen" title="删除评论" :dismissible="!deleting">
      <p>删除后将保留原位置和已有回复。</p>
      <p v-if="deleteError" class="inline-error" role="alert">{{ deleteError }}</p>
      <template #footer>
        <button class="button" type="button" :disabled="deleting" @click="deleteOpen = false">取消</button>
        <button class="button danger" type="button" :disabled="deleting" @click="remove">确认删除</button>
      </template>
    </ModalPanel>
  </section>
</template>

<style scoped>
.comment-panel { padding: 20px; margin-top: 16px; }
.comment-panel h2 { margin: 0 0 14px; }
.comment-form { margin-top: 20px; }
.comment-mode { color: var(--muted); margin: 0 0 8px; }
.comment-actions { justify-content: flex-end; margin-top: 10px; }
.comment-row, .comment-more { margin-inline-start: calc(var(--comment-depth) * 24px); }
.comment-row { padding: 13px 10px; border-top: 1px solid var(--border); }
.comment-row.highlighted { background: var(--hover); border-inline-start: 3px solid var(--accent); border-radius: 4px; }
.comment-head { display: flex; gap: 10px; align-items: baseline; }
.comment-head time, .comment-head span { font-size: 12px; color: var(--muted); }
.comment-body { white-space: pre-wrap; overflow-wrap: anywhere; margin: 8px 0; }
.comment-mention { font-weight: 650; color: var(--accent); }
.comment-controls button { padding-inline: 0; }
.comment-more { margin-block: 5px; }
</style>
