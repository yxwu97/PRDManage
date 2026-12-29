<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { issueApiFor, type IssueDetail, type IssueStatus, type IssueType, type IssueUpdate, type IssueWrite } from '../../api/issue'
import { allPages, projectApi, type ParticipantWrite, type Project } from '../../api/rd'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import type { PrivateFile } from '../../api/file'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import ParticipantFields from '../../components/common/ParticipantFields.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import RichTextEditor from '../../components/editor/RichTextEditor.vue'
import { richImageIds } from '../../components/editor/richText'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from '../rd/presentation'
import IssueAssociationSelect from './IssueAssociationSelect.vue'
import { issueAssociations, issueStatuses, issueTypes, issueWorkOrderFields } from './presentation'


const operations = useRoute().query.workflowType === 'BSCM04'
const scope = operations ? 'BSCM04' : undefined
const issueApi = issueApiFor(operations)

const route = useRoute()
const router = useRouter()
const id = route.params.id as string | undefined
const from = returnPath(route.query.from, operations ? '/presales-supports?tab=BSCM04' : '/issues')
const back = id ? { path: '/issues/' + id, query: { workflowType: scope, from } } : from
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const loading = ref(true)
const loadError = ref('')
const problemImageBusy = ref(false)
const solutionImageBusy = ref(false)
const issue = ref<IssueDetail>()
const projects = ref<Project[]>([])
const files = ref<PrivateFile[]>([])
const attachmentBusy = ref(false)
const items = ref<DictionaryItem[][]>([[], [], [], []])
const type = ref<IssueType>(route.query.type === 'BUG' ? 'BUG' : 'REQUIREMENT')
const status = ref<IssueStatus>('UNASSIGNED')
const actualDate = ref('')
const closedDate = ref('')
const confirmUnassign = ref(false)
const writable = computed(() => !issue.value || ['UNASSIGNED', 'IN_PROGRESS'].includes(issue.value.status))
const statusChanged = computed(() => !!issue.value && status.value !== issue.value.status)
const unassigning = computed(() => statusChanged.value && status.value === 'UNASSIGNED')
const assigning = computed(() => statusChanged.value && status.value === 'IN_PROGRESS')
const reopening = computed(() => !writable.value && (unassigning.value || assigning.value))
const closing = computed(() => status.value === 'CLOSED')
const closedDateHint = computed(() => {
  const originallyClosed = issue.value?.status === 'CLOSED'
  if (!closing.value && originallyClosed) return '改为非已关闭状态将清空关闭日期。'
  if (closing.value && !originallyClosed && !closedDate.value) return '留空默认使用当前业务日期。'
  return undefined
})
const showParticipants = computed(() => assigning.value || (issue.value?.status === 'IN_PROGRESS' && !unassigning.value))
const draft = reactive<IssueWrite & { solutionHtml: string }>({
  title: '', priorityItemId: id ? null : '', importanceItemId: null, urgencyItemId: null, moduleItemId: null,
  rdProjectId: idFrom(route.query.rdProjectId) ?? null, problemHtml: '', reproductionSteps: '', description: '',
  integrationProjectId: idFrom(route.query.integrationProjectId) ?? null,
  productId: idFrom(route.query.productId) ?? null,
  deviceModelId: idFrom(route.query.deviceModelId) ?? null,
  softwareProductId: idFrom(route.query.softwareProductId) ?? null,
  customIntegrationType: '', oaTaskType: '', codeOrStructureChange: '', operationsSelfHandling: '',
  requiredCompletionDate: '', expectedCompletionDate: '', solutionHtml: '', attachmentFileIds: [], problemImageFileIds: [],
})
const dictionaryFields = [
  { name: 'priorityItemId', label: '优先级', oldLabel: 'priorityLabel' },
  { name: 'importanceItemId', label: '重要程度', oldLabel: 'importanceLabel' },
  { name: 'urgencyItemId', label: '紧急程度', oldLabel: 'urgencyLabel' },
  { name: 'moduleItemId', label: '产品模块', oldLabel: 'moduleLabel' },
] as const
const participantDraft = ref<ParticipantWrite[]>([])
const ownerDraft = ref<ParticipantWrite[]>([])
function retired(index: number) {
  const key = dictionaryFields[index]!.name
  const previous = issue.value?.[key]
  return previous && !items.value[index]?.some(option => option.id === previous) ? previous : null
}
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const existing = id ? await issueApi.get(id) : undefined
    if (operations || (existing && existing.hasOaSource !== false)) {
      notify('OA 同步数据仅可查看')
      await router.replace(back)
      return
    }
    if (existing) hydrate(existing)
    if (!writable.value) return
    const [projectRows, dictionary] = await Promise.all([
      allPages(page => projectApi.list(page)),
      Promise.all(['ISSUE_PRIORITY', 'ISSUE_IMPORTANCE', 'ISSUE_URGENCY', 'ISSUE_PRODUCT_MODULE'].map(dictionaryApi.options)),
    ])
    projects.value = projectRows.filter(project => project.status !== 'CLOSED')
    items.value = dictionary
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
function hydrate(existing: IssueDetail) {
  issue.value = existing
  type.value = existing.type
  status.value = existing.status
  actualDate.value = existing.actualCompletionDate ?? ''
  closedDate.value = existing.status === 'CLOSED' ? existing.closedOn ?? '' : ''
  Object.assign(draft, {
    title: existing.title, priorityItemId: existing.priorityItemId, importanceItemId: existing.importanceItemId,
    urgencyItemId: existing.urgencyItemId, moduleItemId: existing.moduleItemId, rdProjectId: existing.rdProjectId,
    integrationProjectId: existing.integrationProjectId, productId: existing.productId,
    deviceModelId: existing.deviceModelId, softwareProductId: existing.softwareProductId,
    problemHtml: existing.problemHtml, reproductionSteps: existing.reproductionSteps,
    description: existing.description, solutionHtml: existing.solutionHtml ?? '',
  })
  for (const { name } of issueWorkOrderFields) draft[name] = existing[name] ?? ''
  participantDraft.value = existing.participants.map(({ role, userId }) => ({ role, userId }))
  ownerDraft.value = participantDraft.value.filter(person => person.role === 'OWNER')
  files.value = existing.attachments.filter(file => file.purpose === 'ATTACHMENT')
}
watch(type, value => { if (value !== 'BUG') draft.moduleItemId = null })
function issueFields() {
  return {
    ...draft, title: draft.title.trim(), type: type.value,
    ...(type.value !== 'BUG' ? { moduleItemId: null } : {}),
    attachmentFileIds: files.value.map(file => file.fileId), problemImageFileIds: richImageIds(draft.problemHtml),
    requiredCompletionDate: draft.requiredCompletionDate || null,
    expectedCompletionDate: draft.expectedCompletionDate || null,
    solutionImageFileIds: richImageIds(draft.solutionHtml),
  }
}
function updateFields(existing: IssueDetail): IssueUpdate {
  const data: IssueUpdate = { version: existing.version }
  if (statusChanged.value) data.status = status.value
  if (!reopening.value && actualDate.value !== (existing.actualCompletionDate ?? '')) {
    data.actualCompletionDate = actualDate.value || null
  }
  const previousClosedDate = existing.status === 'CLOSED' ? existing.closedOn ?? '' : ''
  if (closing.value && closedDate.value !== previousClosedDate) data.closedOn = closedDate.value || null
  if (showParticipants.value) {
    data.participants = (writable.value ? participantDraft.value : ownerDraft.value).filter(person => person.userId)
  }
  if (!writable.value) return data
  return { ...issueFields(), ...data }
}
function hasActiveOwner(participants: ParticipantWrite[] | undefined) {
  return participants?.some(person => person.role === 'OWNER' && !issue.value?.participants
    .some(previous => previous.userId === person.userId && previous.status !== 'ACTIVE'))
}
function askToSave() {
  if (unassigning.value) confirmUnassign.value = true
  else void save()
}
function save() {
  if (operations || (id && issue.value?.hasOaSource !== false)) return
  confirmUnassign.value = false
  if (attachmentBusy.value || problemImageBusy.value || solutionImageBusy.value) return
  return submit(async () => {
    const data = issue.value ? updateFields(issue.value) : undefined
    if (assigning.value && !hasActiveOwner(data?.participants)) {
      fields.value.participants = '至少选择一名启用责任人'
      return
    }
    if (!id && !draft.priorityItemId) {
      fields.value.priorityItemId = '请选择优先级'
      return
    }
    const saved = id && data ? await issueApi.update(id, data)
      : await issueApi.create({ ...issueFields(), priorityItemId: draft.priorityItemId! })
    notify('工单已保存')
    await router.push({ path: '/issues/' + saved.id, query: { workflowType: scope, from } })
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回工单详情' : from.startsWith('/issues') ? '返回工单清单' : '返回来源' }}</RouterLink>
  <section class="surface edit-surface">
    <p v-if="issue" class="form-context muted">工单编号 <span class="mono">{{ issue.issueNo }}</span><template v-if="!writable"> · {{ issue.title }}</template></p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form v-if="!operations && (!id || issue?.hasOaSource === false)" @submit.prevent="askToSave">
        <div class="form-grid">
          <template v-if="issue">
            <FormField label="状态" required :error="fields.status"
              :hint="unassigning ? '改为未分派将移除当前责任人，保留其他参与人。' : undefined"
              v-slot="{ id: field, descriptionId }">
              <select :id="field" v-model="status" :aria-describedby="descriptionId">
                <option v-for="(label, value) in issueStatuses" :key="value" :value="value">{{ label }}</option>
              </select>
            </FormField>
            <FormField label="实际完成日期" :error="fields.actualCompletionDate"
              :hint="reopening ? '重新打开工单将清空实际完成日期。' : undefined"
              v-slot="{ id: field, descriptionId }">
              <input :id="field" :value="reopening ? '' : actualDate" :disabled="reopening" :aria-describedby="descriptionId"
                type="date" @input="actualDate = ($event.target as HTMLInputElement).value" />
            </FormField>
            <FormField label="关闭日期" :error="fields.closedOn" :hint="closedDateHint"
              v-slot="{ id: field, descriptionId }">
              <input :id="field" :value="closing ? closedDate : ''" :disabled="!closing" :aria-describedby="descriptionId"
                type="date" min="1000-01-01" max="9999-12-31" @input="closedDate = ($event.target as HTMLInputElement).value" />
            </FormField>
          </template>
          <template v-if="writable">
            <FormField label="标题" wide required :error="fields.title" v-slot="{ id: field }"><input :id="field" v-model="draft.title" maxlength="200" required /></FormField>
            <FormField label="类型" required :error="fields.type" v-slot="{ id: field }">
              <select :id="field" v-model="type" :disabled="issue?.status === 'IN_PROGRESS'">
                <option v-for="(label, value) in issueTypes" :key="value" :value="value">{{ label }}</option>
              </select>
            </FormField>
            <FormField label="关联研发项目" :error="fields.rdProjectId" v-slot="{ id: field }">
              <select :id="field" v-model="draft.rdProjectId"><option :value="null">无关联</option>
                <option v-if="issue?.rdProjectId && !projects.some(project => project.id === issue?.rdProjectId)" :value="issue.rdProjectId">{{ issue.rdProjectName || '原关联项目' }}</option>
                <option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }} · {{ project.projectNo }}</option>
              </select>
            </FormField>
            <FormField v-for="association in issueAssociations" :key="association.id" :label="'关联' + association.label"
              :error="fields[association.id]" v-slot="{ id: field }">
              <IssueAssociationSelect :id="field" :association="association" :name="issue?.[association.name]"
                :model-value="draft[association.id] || ''" @update:model-value="draft[association.id] = $event || null" />
            </FormField>
            <template v-for="(item, index) in dictionaryFields" :key="item.name">
              <FormField v-if="item.name !== 'moduleItemId' || type === 'BUG'" :label="item.label" :error="fields[item.name]"
                :required="!id && item.name === 'priorityItemId'" v-slot="{ id: field }">
                <select :id="field" v-model="draft[item.name]" :required="!id && item.name === 'priorityItemId'">
                  <option :value="!id && item.name === 'priorityItemId' ? '' : null">{{ !id && item.name === 'priorityItemId' ? '请选择优先级' : '未设置' }}</option>
                  <option v-if="retired(index)" :value="retired(index)">{{ issue?.[item.oldLabel] || '历史选项' }}</option>
                  <option v-for="option in items[index]" :key="option.id" :value="option.id">{{ option.label }}</option>
                </select>
              </FormField>
            </template>
            <FormField v-for="item in issueWorkOrderFields" :key="item.name" :label="item.label"
              :error="fields[item.name]" v-slot="{ id: field }">
              <input v-if="item.name === 'requiredCompletionDate' || item.name === 'expectedCompletionDate'"
                :id="field" v-model="draft[item.name]" type="date" min="1000-01-01" max="9999-12-31" />
              <input v-else :id="field" v-model="draft[item.name]" maxlength="120" />
            </FormField>
            <FormField label="问题描述" required wide :error="fields.problemHtml || fields.problemImageFileIds" v-slot="{ id: field }">
              <RichTextEditor :id="field" v-model="draft.problemHtml" label="问题描述" purpose="ISSUE_PROBLEM_IMAGE" @busy="problemImageBusy = $event" />
            </FormField>
            <FormField label="解决方案" wide :error="fields.solutionHtml || fields.solutionImageFileIds" v-slot="{ id: field }">
              <RichTextEditor :id="field" v-model="draft.solutionHtml" label="解决方案" purpose="ISSUE_SOLUTION_IMAGE" @busy="solutionImageBusy = $event" />
            </FormField>
            <FormField v-if="type === 'BUG'" label="复现步骤" wide :error="fields.reproductionSteps" v-slot="{ id: field }"><textarea :id="field" v-model="draft.reproductionSteps" rows="4" /></FormField>
            <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" rows="3" /></FormField>
            <FormField label="附件" wide :error="fields.attachmentFileIds"><PrivateAttachments v-model="files" purpose="ISSUE_ATTACHMENT" @busy="attachmentBusy = $event" /></FormField>
          </template>
          <FormField v-if="issue && showParticipants" :label="writable ? '参与人' : '责任人'" wide :error="fields.participants">
            <ParticipantFields v-if="writable" v-model="participantDraft" :seed="issue.participants" owner-required />
            <ParticipantFields v-else v-model="ownerDraft" :seed="issue.participants" owner-required owner-only />
          </FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="form-actions"><RouterLink class="button" :to="back">取消</RouterLink><button class="button primary" :disabled="pending || problemImageBusy || solutionImageBusy || attachmentBusy">{{ id ? '保存修改' : '创建工单' }}</button></div>
      </form>
    </LoadFeedback>
  </section>
  <ModalPanel v-model="confirmUnassign" title="改为未分派">
    <p>确定将工单改为未分派并移除当前责任人？其他参与人将保留。</p>
    <template #footer>
      <button class="button" type="button" @click="confirmUnassign = false">取消</button>
      <button class="button primary" type="button" @click="save">确认并保存</button>
    </template>
  </ModalPanel>
</template>
