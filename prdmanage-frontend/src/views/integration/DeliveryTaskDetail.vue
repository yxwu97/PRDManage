<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { deliveryApi, type DeliveryDetail, type DeliveryTaskAction } from '../../api/delivery'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, objectBackLabel, returnPath, taskActions } from '../rd/presentation'
import DeliveryTaskInfo from './DeliveryTaskInfo.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const from = returnPath(route.query.from, '/integration-tasks')
const canComment = computed(() => session.can('COMMENT', 'VIEW'))
const canReadDocuments = computed(() => session.can('DOCUMENT', 'VIEW'))
const showComments = computed(() => canComment.value && route.query.tab === 'comments')
const showDocuments = computed(() => canReadDocuments.value && route.query.tab === 'documents')
const anchor = idFrom(route.query.commentId)
const task = ref<DeliveryDetail>()
const project = ref<Awaited<ReturnType<typeof deliveryApi.project>>>()
const loading = ref(true)
const loadError = ref('')
const action = ref<DeliveryTaskAction>('START')
const actionOpen = ref(false)
const deliverable = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const writable = computed(() => project.value && task.value && !task.value.archived)

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    task.value = await deliveryApi.detail(id)
    project.value = task.value.projectName && session.can('INTEGRATION_PROJECT', 'VIEW')
      ? await deliveryApi.project(task.value.projectId).catch(() => undefined)
      : undefined
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}

function prepare(next: DeliveryTaskAction) {
  action.value = next
  deliverable.value = ''
  failure.value = ''
  fields.value = {}
  actionOpen.value = true
}

function transition() {
  const old = task.value
  if (!old) return
  return submit(async () => {
    task.value = await deliveryApi.transition(id, action.value, old.version,
      action.value === 'COMPLETE' ? deliverable.value : undefined)
    notify('交付任务状态已更新')
    actionOpen.value = false
  })
}
onMounted(load)
</script>

<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回来源页面') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <template v-if="task">
      <RecordHeading :title="task.name" :number="task.taskNo">
        <template v-if="writable && session.can('INTEGRATION_TASK', 'EDIT')" #actions>
          <button v-if="task.status === 'NOT_STARTED' && project?.status === 'IN_PROGRESS'" type="button"
            class="button" @click="prepare('START')">开始任务</button>
          <button v-if="task.status === 'IN_PROGRESS' && project?.status === 'IN_PROGRESS'" type="button"
            class="button" @click="prepare('COMPLETE')">完成任务</button>
          <button v-if="['NOT_STARTED', 'IN_PROGRESS'].includes(task.status)" type="button" class="button"
            @click="prepare('CANCEL')">取消任务</button>
          <RouterLink class="button primary" :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <nav class="actions delivery-tabs" aria-label="交付任务详情页签">
        <RouterLink class="button" :class="{ active: !showComments && !showDocuments }" :to="{ path: route.path, query: { from } }">任务信息</RouterLink>
        <RouterLink v-if="canReadDocuments" class="button" :class="{ active: showDocuments }"
          :to="{ path: route.path, query: { from, tab: 'documents' } }">文档</RouterLink>
        <RouterLink v-if="canComment" class="button" :class="{ active: showComments }"
          :to="{ path: route.path, query: { from, tab: 'comments' } }">评论</RouterLink>
      </nav>
      <CommentPanel v-if="showComments" target="INTEGRATION_TASK" :target-id="id"
        :read-only="task.archived" :anchor-id="anchor" />
      <DocumentList v-else-if="showDocuments" target="INTEGRATION_TASK" :target-id="id" :read-only="task.archived" />
      <template v-else>
        <section class="surface delivery-card"><DeliveryTaskInfo :task="task" /></section>
        <section class="surface delivery-card">
          <h2>附件</h2>
          <PrivateAttachments :model-value="task.attachments" purpose="INTEGRATION_TASK_ATTACHMENT" readonly />
          <p v-if="!task.attachments.length" class="muted">暂无附件</p>
        </section>
      </template>
    </template>
  </LoadFeedback>
  <ModalPanel v-model="actionOpen" :title="taskActions[action]" :dismissible="!pending">
    <form id="delivery-action" @submit.prevent="transition">
      <FormField v-if="action === 'COMPLETE'" label="交付结果" required :error="fields.deliverable" v-slot="{ id: field }">
        <textarea :id="field" v-model="deliverable" required rows="4" />
      </FormField>
      <p v-else>确认{{ taskActions[action] }}「{{ task?.name }}」？</p>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="actionOpen = false">取消</button>
      <button class="button primary" form="delivery-action" :disabled="pending" type="submit">确认</button>
    </template>
  </ModalPanel>
</template>

<style scoped>
.delivery-tabs { margin-bottom: 12px; }
.delivery-card { margin-bottom: 16px; padding: 20px; }
.delivery-card h2 { margin-bottom: 12px; }
</style>
