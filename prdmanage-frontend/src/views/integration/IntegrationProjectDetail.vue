<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { integrationApi, type IntegrationProject, type ProjectAction } from '../../api/integration'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, objectBackLabel, returnPath } from '../rd/presentation'
import DeliveryProjectTasks from './DeliveryProjectTasks.vue'
import InstalledDevices from './InstalledDevices.vue'
import IntegrationContacts from './IntegrationContacts.vue'
import IntegrationProjectInfo from './IntegrationProjectInfo.vue'
import IntegrationProjectIssues from './IntegrationProjectIssues.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

type DetailAction = ProjectAction | 'ACCEPT' | 'DELETE'
const labels: Record<DetailAction, string> = {
  START: '开始实施', TERMINATE: '终止项目', ARCHIVE: '归档项目', RESTORE: '恢复项目',
  ACCEPT: '项目验收', DELETE: '删除项目',
}
const tabs = computed(() => [
  { id: 'contacts', label: '联系人' }, { id: 'devices', label: '部署设备' },
  { id: 'tasks', label: '交付任务', module: 'INTEGRATION_TASK' },
  { id: 'issues', label: '关联工单', module: 'ISSUE' },
  { id: 'documents', label: '文档', module: 'DOCUMENT' },
  { id: 'comments', label: '评论', module: 'COMMENT' },
].filter(item => !item.module || session.can(item.module, 'VIEW')))
const route = useRoute()
const router = useRouter()
const id = route.params.id as string
const from = computed(() => returnPath(route.query.from, '/integration-projects'))
const tab = computed(() => tabs.value.find(item => item.id === route.query.tab)?.id ?? 'contacts')
const anchor = computed(() => idFrom(route.query.commentId))
const row = ref<IntegrationProject>()
const loading = ref(true)
const loadError = ref('')
const modal = ref(false)
const action = ref<DetailAction>('START')
const acceptedOn = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const title = computed(() => action.value === 'ACCEPT' && row.value?.acceptedOn ? '更正验收日期' : labels[action.value])
const actions = computed<DetailAction[]>(() => {
  if (!row.value) return []
  if (row.value.archived) return ['RESTORE']
  switch (row.value.status) {
    case 'NOT_STARTED': return ['START', 'TERMINATE', 'ARCHIVE', 'DELETE']
    case 'IN_PROGRESS': return ['ACCEPT', 'TERMINATE']
    case 'ACCEPTED': return ['ACCEPT', 'ARCHIVE']
    case 'TERMINATED': return ['ARCHIVE']
  }
})

async function load() {
  loading.value = true
  loadError.value = ''
  try { row.value = await integrationApi.project(id) }
  catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}

function prepare(next: DetailAction) {
  action.value = next
  acceptedOn.value = row.value?.acceptedOn ?? ''
  failure.value = ''
  fields.value = {}
  modal.value = true
}

function confirm() {
  const current = row.value
  if (!current) return
  return submit(async () => {
    if (action.value === 'DELETE') {
      await integrationApi.removeProject(id, current.version)
      notify('集成项目已删除')
      modal.value = false
      await router.push(from.value)
    } else if (action.value === 'ACCEPT') {
      const accepted = await integrationApi.accept(id, acceptedOn.value, current.version)
      row.value = accepted.project
      notify(`质保已计算 ${accepted.calculatedCount} 台，待补 ${accepted.pendingCount} 台`)
    } else {
      row.value = await integrationApi.transition(id, action.value, current.version)
      notify('集成项目状态已更新')
    }
    modal.value = false
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回集成项目清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <template v-if="row">
      <RecordHeading :title="row.name" :number="row.projectNo">
        <template #actions>
          <button v-for="item in actions.filter(item => session.can('INTEGRATION_PROJECT', item === 'DELETE' ? 'DELETE' : 'EDIT'))" :key="item" class="button" type="button" :class="{ danger: item === 'DELETE' }" @click="prepare(item)">
            {{ item === 'ACCEPT' && row.acceptedOn ? '更正验收日期' : labels[item] }}
          </button>
          <RouterLink v-if="!row.archived && session.can('INTEGRATION_PROJECT', 'EDIT')" class="button primary" :to="{ path: route.path + '/edit', query: { from } }">编辑项目</RouterLink>
        </template>
      </RecordHeading>
      <section class="surface project-summary">
        <IntegrationProjectInfo :row="row" />
      </section>
      <nav class="actions integration-tabs" aria-label="集成项目详情页签">
        <RouterLink v-for="item in tabs" :key="item.id" class="button" :class="{ active: tab === item.id }"
          :aria-current="tab === item.id ? 'page' : undefined"
          :to="{ path: route.path, query: { from, tab: item.id } }">{{ item.label }}</RouterLink>
      </nav>
      <IntegrationContacts v-if="tab === 'contacts'" :project-id="id" :writable="!row.archived" />
      <InstalledDevices v-else-if="tab === 'devices'"
        :key="[row.acceptedOn, route.query.deviceModelId, route.query.warrantyFrom, route.query.warrantyTo].join('|')"
        :project-id="id" :writable="!row.archived" />
      <DeliveryProjectTasks v-else-if="tab === 'tasks'" :project-id="id" :writable="!row.archived" />
      <IntegrationProjectIssues v-else-if="tab === 'issues'" :project-id="id" :archived="row.archived" />
      <DocumentList v-else-if="tab === 'documents'" target="INTEGRATION_PROJECT" :target-id="id" :read-only="row.archived" />
      <CommentPanel v-else target="INTEGRATION_PROJECT" :target-id="id" :anchor-id="anchor" :read-only="row.archived" />
    </template>
  </LoadFeedback>
  <ModalPanel v-model="modal" :title="title" :dismissible="!pending">
    <form id="integration-action" @submit.prevent="confirm">
      <FormField v-if="action === 'ACCEPT'" label="验收日期" required :error="fields.acceptedOn" v-slot="{ id: input }">
        <input :id="input" v-model="acceptedOn" type="date" min="1000-01-01" max="9999-12-31" required />
      </FormField>
      <p v-if="action === 'ACCEPT'">保存后将按每台设备的质保规则重新计算到期日。</p>
      <p v-else>确定{{ title }}「{{ row?.name }}」？</p>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    </form>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="modal = false">取消</button>
      <button class="button" :class="action === 'DELETE' ? 'danger' : 'primary'" form="integration-action" type="submit" :disabled="pending">
        {{ action === 'ACCEPT' ? '保存验收日期' : '确认' + title }}
      </button>
    </template>
  </ModalPanel>
</template>
<style scoped>
.project-summary { padding: 20px; }
.project-summary :deep(.record-details) { grid-template-columns: repeat(2, minmax(66px, max-content) minmax(0, 1fr)); }
.project-summary :deep(.record-details dd.full-span) { grid-column: 2 / -1; }
.integration-tabs { margin-block: 16px 12px; }
@media (max-width: 760px) {
  .project-summary :deep(.record-details) { grid-template-columns: minmax(66px, max-content) minmax(0, 1fr); }
}
</style>
