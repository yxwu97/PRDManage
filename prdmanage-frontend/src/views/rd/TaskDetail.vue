<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { projectApi, taskApi, type Project, type TaskAction, type TaskDetail } from '../../api/rd'
import RecordHeading from '../../components/common/RecordHeading.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { isDecimalString } from '../../utils/decimalString'
import TaskInfo from './TaskInfo.vue'
import { objectBackLabel, returnPath, taskActions } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const id = route.params.id as string
const from = returnPath(route.query.from, '/tasks')
const canComment = computed(() => session.can('COMMENT', 'VIEW'))
const canReadDocuments = computed(() => session.can('DOCUMENT', 'VIEW'))
const showComments = computed(() => canComment.value && route.query.tab === 'comments')
const showDocuments = computed(() => canReadDocuments.value && route.query.tab === 'documents')
const anchor = isDecimalString(route.query.commentId) ? route.query.commentId : undefined
const task = ref<TaskDetail>()
const project = ref<Project>()
const loading = ref(false)
const loadError = ref('')
const action = ref<TaskAction>('START')
const actionOpen = ref(false)
const deliverable = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const writable = computed(() => task.value && !task.value.archived && project.value?.status !== 'CLOSED')
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    task.value = await taskApi.get(id)
    project.value = task.value.projectName ? await projectApi.get(task.value.projectId) : undefined
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
function prepare(next: TaskAction) {
  action.value = next
  deliverable.value = ''
  failure.value = ''
  fields.value = {}
  actionOpen.value = true
}
function saveAction() {
  const current = task.value
  if (!current) return
  return submit(async () => {
    task.value = await taskApi.transition(id, action.value, current.version, action.value === 'COMPLETE' ? deliverable.value : undefined)
    notify('任务状态已更新')
    actionOpen.value = false
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回任务来源清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <template v-if="task">
      <RecordHeading :title="task.name" :number="task.taskNo">
        <template v-if="writable && session.can('RD_TASK', 'EDIT')" #actions>
          <button v-if="task.status === 'NOT_STARTED'" class="button" type="button" @click="prepare('START')">开始任务</button>
          <button v-if="task.status === 'IN_PROGRESS'" class="button" type="button" @click="prepare('COMPLETE')">完成任务</button>
          <button v-if="task.status === 'IN_PROGRESS'" class="button" type="button" @click="prepare('HOLD')">{{ taskActions.HOLD }}</button>
          <button v-if="task.status === 'ON_HOLD'" class="button" type="button" @click="prepare('RESUME')">{{ taskActions.RESUME }}</button>
          <button v-if="['NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD'].includes(task.status)" class="button" type="button" @click="prepare('CANCEL')">取消任务</button>
          <RouterLink class="button primary" :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <nav class="actions detail-tabs" aria-label="任务详情页签">
        <RouterLink class="button" :class="{ active: !showComments && !showDocuments }" :to="{ path: route.path, query: { from } }">任务信息</RouterLink>
        <RouterLink v-if="canReadDocuments" class="button" :class="{ active: showDocuments }"
          :to="{ path: route.path, query: { from, tab: 'documents' } }">文档</RouterLink>
        <RouterLink v-if="canComment" class="button" :class="{ active: showComments }"
          :to="{ path: route.path, query: { from, tab: 'comments' } }">评论</RouterLink>
      </nav>
      <CommentPanel v-if="showComments" target="RD_TASK" :target-id="id" :read-only="task.archived" :anchor-id="anchor" />
      <DocumentList v-else-if="showDocuments" target="RD_TASK" :target-id="id" :read-only="task.archived" />
      <template v-else>
        <section class="surface task-summary"><TaskInfo :task="task" /></section>
        <section class="surface task-summary"><h2>附件</h2><PrivateAttachments :model-value="task.attachments" purpose="RD_TASK_ATTACHMENT" readonly />
          <p v-if="!task.attachments.length" class="muted">暂无附件</p>
        </section>
      </template>
    </template>
  </LoadFeedback>
  <ModalPanel v-model="actionOpen" :title="taskActions[action]" :dismissible="!pending">
    <form id="task-action" @submit.prevent="saveAction">
      <FormField v-if="action === 'COMPLETE'" label="交付结果" :error="fields.deliverable" v-slot="{ id: field }"><textarea :id="field" v-model="deliverable" rows="4" /></FormField>
      <p v-else>确认{{ taskActions[action] }}「{{ task?.name }}」？</p>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer><button class="button" type="button" :disabled="pending" @click="actionOpen = false">返回</button>
      <button class="button primary" form="task-action" :disabled="pending">确认</button>
    </template>
  </ModalPanel>
</template>
<style scoped>
.task-summary { padding: 20px; margin-bottom: 16px; }
.task-summary h2 { margin-bottom: 12px; }
.detail-tabs { margin-bottom: 12px; }
</style>
