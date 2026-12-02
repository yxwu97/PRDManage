<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { allPages, memberApi, packageApi, projectApi, taskApi, type Member, type Project, type Task, type TaskDetail, type TaskPackage, type TaskWrite } from '../../api/rd'
import { issueApi, type Issue } from '../../api/issue'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import type { PrivateFile } from '../../api/file'
import type { EntityId } from '../../utils/decimalString'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ParticipantFields from '../../components/common/ParticipantFields.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from './presentation'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string | undefined
const from = returnPath(route.query.from, '/tasks')
const back = id ? { path: '/tasks/' + id, query: { from } } : from
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const initialProject = idFrom(route.query.projectId)
const loading = ref(false)
const loadError = ref('')
const optionError = ref('')
const optionsLoading = ref(false)
const projectId = ref(initialProject ?? '')
const task = ref<TaskDetail>()
const projects = ref<Project[]>([])
const members = ref<Member[]>([])
const packages = ref<TaskPackage[]>([])
const issues = ref<Issue[]>([])
const priorities = ref<DictionaryItem[]>([])
const files = ref<PrivateFile[]>([])
const attachmentBusy = ref(false)
const sortOrder = ref<number | ''>('')
const predecessorTasks = ref<Task[]>([])
const selectedPredecessors = ref<EntityId[]>([])
const draft = reactive<TaskWrite>({
  name: '', packageId: idFrom(route.query.packageId) ?? null,
  sourceIssueId: idFrom(route.query.sourceIssueId) ?? null, priorityItemId: null,
  plannedStartDate: null, plannedEndDate: null, description: '', participants: [], attachmentFileIds: [],
})
const writable = computed(() => !task.value?.archived && projects.value.find(item => item.id === projectId.value)?.status !== 'CLOSED')
const storedPriority = computed(() => task.value?.priorityItemId && !priorities.value.some(item => item.id === task.value?.priorityItemId)
  ? task.value.priorityItemId : undefined)
const predecessorOptions = computed(() => {
  const available = new Map(predecessorTasks.value.map(item => [item.id, `#${item.sortOrder} ${item.name}`]))
  const existing = new Map(task.value?.predecessors.map(item => [item.id, `#${item.sortOrder} ${item.name}`]))
  for (const selected of selectedPredecessors.value) {
    if (!available.has(selected)) available.set(selected, existing.get(selected) ?? `现有前置任务（ID ${selected}）`)
  }
  return Array.from(available, ([id, label]) => ({ id, label }))
})
let optionsRequest = 0
async function loadOptions() {
  const selected = projectId.value
  const request = ++optionsRequest
  optionsLoading.value = !!selected
  optionError.value = ''
  members.value = []
  packages.value = []
  issues.value = []
  predecessorTasks.value = []
  if (!selected) return
  try {
    const [people, packs, sourceIssues, projectTasks] = await Promise.all([
      allPages(params => memberApi.list(selected, params)),
      allPages(params => packageApi.list(selected, params)),
      allPages(params => issueApi.list({ ...params, rdProjectId: selected })),
      allPages(params => taskApi.list(params, selected)),
    ])
    if (request !== optionsRequest) return
    members.value = people
    packages.value = packs
    issues.value = sourceIssues
    predecessorTasks.value = projectTasks.filter(item => item.id !== id)
  } catch (error) {
    if (request === optionsRequest) optionError.value = describeError(error)
  } finally {
    if (request === optionsRequest) optionsLoading.value = false
  }
}
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [projectRows, dictionary, existing] = await Promise.all([
      allPages(params => projectApi.list(params)),
      dictionaryApi.options('RD_TASK_PRIORITY'),
      id ? taskApi.get(id) : Promise.resolve(undefined),
    ])
    projects.value = projectRows
    priorities.value = dictionary
    if (existing) {
      task.value = existing
      projectId.value = existing.projectId
      sortOrder.value = existing.sortOrder
      selectedPredecessors.value = existing.predecessorTaskIds === '0' ? [] : existing.predecessorTaskIds.split(',')
      Object.assign(draft, {
        name: existing.name, packageId: existing.packageId, sourceIssueId: existing.sourceIssueId,
        priorityItemId: existing.priorityItemId, plannedStartDate: existing.plannedStartDate,
        plannedEndDate: existing.plannedEndDate, description: existing.description, version: existing.version,
        participants: existing.participants.map(({ role, userId }) => ({ role, userId })),
      })
      files.value = existing.attachments
    }
    await loadOptions()
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
watch(projectId, () => {
  if (loading.value) return
  draft.packageId = null
  draft.sourceIssueId = null
  draft.participants = []
  selectedPredecessors.value = []
  loadOptions()
})
function save() {
  if (attachmentBusy.value) return
  return submit(async () => {
    if (!projectId.value) {
      fields.value.projectId = '请选择研发项目'
      return
    }
    const data = { ...draft, name: draft.name.trim(), plannedStartDate: draft.plannedStartDate || null,
      plannedEndDate: draft.plannedEndDate || null, attachmentFileIds: files.value.map(file => file.fileId),
      sortOrder: sortOrder.value === '' ? null : sortOrder.value,
      predecessorTaskIds: selectedPredecessors.value.join(',') || '0',
      participants: draft.participants.filter(person => person.userId) }
    const saved = id ? await taskApi.update(id, data) : await taskApi.create(projectId.value, data)
    notify('任务已保存')
    await router.push({ path: '/tasks/' + saved.id, query: { from } })
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回任务详情' : '返回' }}</RouterLink>
  <section class="surface edit-surface">
    <p v-if="task" class="form-context muted">任务编号 <span class="mono">{{ task.taskNo }}</span></p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <p v-if="!writable">当前任务为只读。</p>
      <form v-else @submit.prevent="save">
        <div class="form-grid">
          <FormField label="任务名称" required :error="fields.name" v-slot="{ id: field }"><input :id="field" v-model="draft.name" required maxlength="120" /></FormField>
          <FormField label="研发项目" required :error="fields.projectId" v-slot="{ id: field }">
            <input v-if="task" :id="field" :value="task.projectName" readonly />
            <select v-else :id="field" v-model="projectId" required>
              <option value="">请选择</option>
              <option v-for="project in projects.filter(item => item.status !== 'CLOSED')" :key="project.id" :value="project.id">{{ project.name }} · {{ project.projectNo }}</option>
            </select>
          </FormField>
          <FormField label="研发任务包" :error="fields.packageId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.packageId" :disabled="!projectId || optionsLoading">
              <option :value="null">独立任务</option>
              <option v-for="pack in packages" :key="pack.id" :value="pack.id">{{ pack.name }} · {{ pack.packageNo }}</option>
            </select>
          </FormField>
          <FormField label="来源工单" :error="fields.sourceIssueId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.sourceIssueId" :disabled="!projectId || optionsLoading">
              <option :value="null">无来源工单</option>
              <option v-for="issue in issues" :key="issue.id" :value="issue.id">{{ issue.issueNo }} · {{ issue.title }}</option>
            </select>
          </FormField>
          <FormField label="优先级" :error="fields.priorityItemId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.priorityItemId">
              <option :value="null">未设置</option>
              <option v-if="storedPriority" :value="storedPriority">{{ task?.priorityLabel || '历史优先级' }}</option>
              <option v-for="item in priorities" :key="item.id" :value="item.id">{{ item.label }}</option>
            </select>
          </FormField>
          <FormField label="顺序号" :error="fields.sortOrder" :hint="task ? undefined : '留空时自动排序。'"
            v-slot="{ id: field, descriptionId }">
            <input :id="field" v-model.number="sortOrder" type="number" min="0" max="2147483647" step="1"
              :aria-describedby="descriptionId" :aria-invalid="!!fields.sortOrder" />
          </FormField>
          <FormField label="前置任务" wide :error="fields.predecessorTaskIds" v-slot="{ id: field, descriptionId }">
            <ElSelect :id="field" v-model="selectedPredecessors" multiple filterable clearable
              :disabled="!projectId || optionsLoading || !!optionError" :loading="optionsLoading"
              :aria-describedby="descriptionId" :aria-invalid="!!fields.predecessorTaskIds"
              :placeholder="projectId ? '选择同项目中的前置任务' : '请先选择项目'">
              <ElOption v-for="item in predecessorOptions" :key="item.id" :value="item.id" :label="item.label" />
            </ElSelect>
          </FormField>
          <FormField label="预计开始日期" :error="fields.plannedStartDate" v-slot="{ id: field }"><input :id="field" v-model="draft.plannedStartDate" type="date" /></FormField>
          <FormField label="预计完成日期" :error="fields.plannedEndDate" v-slot="{ id: field }"><input :id="field" v-model="draft.plannedEndDate" type="date" /></FormField>
          <FormField label="参与人" wide :error="fields.participants">
            <ParticipantFields v-if="projectId && !optionsLoading && !optionError" v-model="draft.participants" :members="members" />
            <p v-else-if="!projectId" class="muted">请选择项目。</p>
            <p v-else-if="optionsLoading" class="muted">正在加载项目成员…</p>
            <p v-else class="inline-error">{{ optionError }} <button class="text-button" type="button" @click="loadOptions">重试</button></p>
          </FormField>
          <FormField label="任务说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" rows="4" /></FormField>
          <FormField label="附件" wide :error="fields.attachmentFileIds"><PrivateAttachments v-model="files" purpose="RD_TASK_ATTACHMENT" @busy="attachmentBusy = $event" /></FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="form-actions"><RouterLink class="button" :to="back">取消</RouterLink><button class="button primary" :disabled="pending || optionsLoading || attachmentBusy || !!optionError">保存任务</button></div>
      </form>
    </LoadFeedback>
  </section>
</template>
