<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { lookupWorkflow } from '../../api/presales'
import { commentApi, commentObjectPaths } from '../../api/comment'
import { inboxApi, type InboxMessage } from '../../api/inbox'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ListPager from '../../components/common/ListPager.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useInboxCount } from '../../composables/useInboxCount'
import { useListState } from '../../composables/useListState'
import { formatTime } from '../../utils/format'

const props = defineProps<{ compact?: boolean }>()
const emit = defineEmits<{ opened: [] }>()
const router = useRouter()
const route = useRoute()
const { refresh } = useInboxCount()
const { state, query, changeSize } = useListState(props.compact ? 'inbox-drawer' : 'inbox', { unread: 'false' })
const loading = ref(true)
const failure = ref('')
const actionError = ref('')
const busy = ref('')
const total = ref(0)
const items = ref<InboxMessage[]>([])
const targetNames = {
  PERFORMANCE_ADJUSTMENT: '绩效调整',
  RD_PROJECT: '研发项目', RD_TASK: '研发任务', ISSUE: '需求与 Bug', PRESALES_SUPPORT: '技术支持',
  HARDWARE_PRODUCT: '硬件产品', SOFTWARE_PRODUCT: '软件产品', DEVICE_MODEL: '设备型号',
  INTEGRATION_PROJECT: '集成项目', INTEGRATION_TASK: '交付任务',
}
const reasonNames = { MENTION: '提及了你', REPLY: '回复了你' }
let serial = 0

async function load() {
  const request = ++serial
  loading.value = true
  failure.value = ''
  try {
    const page = await inboxApi.list({
      unreadOnly: state.filters.unread === 'true',
      pageNum: state.pageNum,
      pageSize: state.pageSize,
    })
    if (request === serial) {
      items.value = page.items
      total.value = page.total
      if (state.pageNum > 1 && !items.value.length) {
        state.pageNum = Math.max(1, Math.ceil(page.total / state.pageSize))
        await load()
      }
    }
  } catch (error) {
    if (request === serial) failure.value = describeError(error)
  } finally {
    if (request === serial) loading.value = false
  }
}

function applyFilter() {
  query()
  void load()
}

function navigatePage(page: number) {
  state.pageNum = page
  void load()
}

function sizeChanged(size: number) {
  changeSize(size)
  void load()
}

async function mark(item: InboxMessage) {
  await inboxApi.read(item.id)
  await Promise.all([load(), refresh()])
}

async function markOnly(item: InboxMessage) {
  if (busy.value) return
  busy.value = item.id
  actionError.value = ''
  try {
    await mark(item)
  } catch (error) {
    actionError.value = describeError(error)
  } finally {
    busy.value = ''
  }
}

async function open(item: InboxMessage) {
  if (busy.value) return
  busy.value = item.id
  actionError.value = ''
  try {
    const base = commentObjectPaths[item.targetType]
    if (!base) throw new Error('内容已不可访问')
    const workflowType = item.targetType === 'PRESALES_SUPPORT' ? await lookupWorkflow(item.targetId) : undefined
    await commentApi.anchor(item.targetType, item.targetId, item.commentId)
    if (!item.readAt) {
      try {
        await mark(item)
      } catch (error) {
        actionError.value = describeError(error)
      }
    }
    const from = props.compact && route.path !== base + '/' + item.targetId ? route.fullPath : '/inbox'
    await router.push({ path: base + '/' + item.targetId, query: { workflowType, tab: 'comments', commentId: item.commentId, from } })
    emit('opened')
  } catch {
    actionError.value = '内容已不可访问'
  } finally {
    busy.value = ''
  }
}

onMounted(() => { void load(); void refresh() })
</script>

<template>
  <div class="inbox-list">
    <div class="inbox-filters">
      <label><input v-model="state.draft.unread" type="checkbox" true-value="true" false-value="false"
        @change="applyFilter" /> 仅显示未读</label>
      <span class="muted">共 {{ total }} 条消息</span>
    </div>
    <p v-if="actionError" class="inline-error" role="alert">{{ actionError }}</p>
    <LoadFeedback :preserve="!compact" :loading="loading" :failure="failure" @retry="load">
      <p v-if="!items.length" class="inbox-empty muted">暂无消息</p>
      <ul v-else class="inbox-items">
        <li v-for="item in items" :key="item.id" class="inbox-item">
          <div class="inbox-copy">
            <button type="button" class="text-button inbox-open" :disabled="Boolean(busy)" @click="open(item)">
              <strong>{{ item.actorName }}</strong>
              {{ item.reasons.map(reason => reasonNames[reason]).join('、') }}
            </button>
            <div class="muted">{{ targetNames[item.targetType] }} · {{ formatTime(item.createTime) }}</div>
          </div>
          <span v-if="item.readAt" class="muted">已读</span>
          <button v-else type="button" class="button" :disabled="Boolean(busy)" @click="markOnly(item)">
            标为已读
          </button>
        </li>
      </ul>
      <ListPager :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
        @page="navigatePage" @size="sizeChanged" />
    </LoadFeedback>
  </div>
</template>

<style scoped>
.inbox-filters { display: flex; justify-content: space-between; align-items: center; padding: 8px 0 12px; }
.inbox-filters label { display: flex; align-items: center; gap: 5px; }
.inbox-empty { margin: 0; padding: 22px 0; }
.inbox-items { list-style: none; padding: 0; margin: 0; }
.inbox-item { padding: 11px 0; display: flex; align-items: center; justify-content: space-between; gap: 12px; border-top: 1px solid var(--border); }
.inbox-copy { flex: 1; overflow-wrap: anywhere; min-width: 0; }
.inbox-open { display: inline-block; max-width: 100%; white-space: normal; overflow-wrap: anywhere; text-align: start; padding-inline: 0; }
</style>
