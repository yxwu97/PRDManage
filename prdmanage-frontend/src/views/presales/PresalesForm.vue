<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { PrivateFile } from '../../api/file'
import { supportLabels, supportType } from '../../api/supportTypes'
import { supportApi, type PresalesDetail, type PresalesStatus, type PresalesUpdate, type PresalesWrite } from '../../api/presales'
import { allPages, projectApi, type ParticipantWrite, type Project } from '../../api/rd'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import ParticipantFields from '../../components/common/ParticipantFields.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import RichTextEditor from '../../components/editor/RichTextEditor.vue'
import { richImageIds } from '../../components/editor/richText'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import IssueAssociationSelect from '../issue/IssueAssociationSelect.vue'
import { issueAssociations } from '../issue/presentation'
import { idFrom, objectBackLabel, returnPath } from '../rd/presentation'
import { presalesDictionaries, presalesRichFields, presalesStatuses } from './presentation'

const route = useRoute()
const workflowType = supportType(route.query.workflowType)
const label = supportLabels[workflowType]
const serviceDates = workflowType === 'SER01' || workflowType === 'SER02'
const presalesApi = supportApi(workflowType)
const router = useRouter()
const session = useSessionStore()
const id = route.params.id as string | undefined
const from = returnPath(route.query.from, '/presales-supports?tab=' + workflowType)
const back = id ? { path: '/presales-supports/' + id, query: { workflowType, from } } : from
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const loading = ref(true)
const loadError = ref('')
const support = ref<PresalesDetail>()
const projects = ref<Project[]>([])
const dictionaryItems = ref<DictionaryItem[][]>([])
const files = ref<PrivateFile[]>([])
const attachmentBusy = ref(false)
const richBusy = reactive({ requirementHtml: false, solutionHtml: false, reportHtml: false })
const blocked = computed(() => pending.value || attachmentBusy.value || Object.values(richBusy).some(Boolean))
const status = ref<PresalesStatus>('UNASSIGNED')
const actualDate = ref('')
const confirmUnassign = ref(false)
const participantDraft = ref<ParticipantWrite[]>([])
const statusChanged = computed(() => !!support.value && support.value.status !== status.value)
const reopening = computed(() => terminal(support.value?.status) && !terminal(status.value))
const unassigning = computed(() => statusChanged.value && status.value === 'UNASSIGNED')
const draft = reactive({
  title: '', requirementHtml: '', solutionHtml: '', reportHtml: '', description: '',
  importanceItemId: null as string | null, urgencyItemId: null as string | null,
  rdProjectId: idFrom(route.query.rdProjectId) ?? null,
  integrationProjectId: idFrom(route.query.integrationProjectId) ?? null,
  productId: idFrom(route.query.productId) ?? null,
  deviceModelId: idFrom(route.query.deviceModelId) ?? null,
  softwareProductId: idFrom(route.query.softwareProductId) ?? null,
  proposedBy: session.user?.id ?? null,
  proposedOn: '', requiredCompletionDate: '', expectedCompletionDate: '',
})
const proposerSeed = computed(() => {
  const existing = support.value
  if (existing?.proposedBy && draft.proposedBy === existing.proposedBy) {
    return { userId: existing.proposedBy, displayName: existing.proposerName, userNo: '', departmentName: '' }
  }
  const user = session.user
  if (user && draft.proposedBy === user.id) return { ...user, userId: user.id, departmentName: '' }
})

function terminal(value: PresalesStatus | undefined) {
  return value === 'RESOLVED' || value === 'CLOSED'
}

function retired(index: number) {
  const id = draft[presalesDictionaries[index]!.name]
  return id && !dictionaryItems.value[index]?.some(item => item.id === id) ? id : null
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    if (!id) {
      notify('技术支持单仅通过 OA 同步新增')
      await router.replace(from)
      return
    }
    const existing = await presalesApi.get(id)
    if (existing.hasOaSource !== false) {
      notify('OA 同步数据仅可查看')
      await router.replace(back)
      return
    }
    const [projectRows, items] = await Promise.all([
      allPages(page => projectApi.list(page)),
      Promise.all(presalesDictionaries.map(({ code }) => dictionaryApi.options(code))),
    ])
    projects.value = projectRows.filter(project => project.status !== 'CLOSED')
    dictionaryItems.value = items
    if (existing) hydrate(existing)
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}

function hydrate(existing: PresalesDetail) {
  support.value = existing
  status.value = existing.status
  actualDate.value = existing.actualCompletionDate ?? ''
  Object.assign(draft, {
    title: existing.title, importanceItemId: existing.importanceItemId, urgencyItemId: existing.urgencyItemId,
    rdProjectId: existing.rdProjectId, integrationProjectId: existing.integrationProjectId, productId: existing.productId,
    deviceModelId: existing.deviceModelId, softwareProductId: existing.softwareProductId,
    proposedBy: existing.proposedBy, proposedOn: existing.proposedOn, requiredCompletionDate: existing.requiredCompletionDate ?? '',
    expectedCompletionDate: existing.expectedCompletionDate ?? '',
    requirementHtml: existing.requirementHtml, solutionHtml: existing.solutionHtml ?? '', reportHtml: existing.reportHtml ?? '',
    description: existing.description ?? '',
  })
  participantDraft.value = existing.participants.map(({ role, userId }) => ({ role, userId }))
  files.value = existing.attachments.filter(file => file.purpose === 'ATTACHMENT')
}

function writeFields(): PresalesWrite {
  return {
    ...draft, title: draft.title.trim(), description: draft.description.trim() || null,
    proposedOn: draft.proposedOn || undefined, requiredCompletionDate: draft.requiredCompletionDate || null,
    ...(serviceDates ? {} : { expectedCompletionDate: draft.expectedCompletionDate || null }),
    solutionHtml: draft.solutionHtml || null, reportHtml: draft.reportHtml || null,
    attachmentFileIds: files.value.map(file => file.fileId),
    requirementImageFileIds: richImageIds(draft.requirementHtml),
    solutionImageFileIds: richImageIds(draft.solutionHtml),
    reportImageFileIds: richImageIds(draft.reportHtml),
  }
}

function updateFields(existing: PresalesDetail): PresalesUpdate {
  const data: PresalesUpdate = { ...writeFields(), version: existing.version }
  if (!existing.proposedBy && !draft.proposedBy) delete data.proposedBy
  for (const rich of presalesRichFields) {
    if (draft[rich.name] === (existing[rich.name] ?? '')) {
      delete data[rich.name]
      delete data[rich.images]
    }
  }
  if (statusChanged.value) data.status = status.value
  if (!reopening.value && actualDate.value !== (existing.actualCompletionDate ?? '')) {
    data.actualCompletionDate = actualDate.value || null
  }
  const participants = participantDraft.value.filter(person => person.userId)
  const selected = new Set(participants.map(({ role, userId }) => role + ':' + userId))
  const participantsChanged = participants.length !== existing.participants.length
    || existing.participants.some(({ role, userId }) => !selected.has(role + ':' + userId))
  if (status.value !== 'UNASSIGNED' && (participantsChanged || (statusChanged.value && status.value === 'IN_PROGRESS'))) {
    data.participants = participants
  }
  return data
}

function askToSave() {
  if (blocked.value) return
  if (unassigning.value) confirmUnassign.value = true
  else void save()
}

function save() {
  confirmUnassign.value = false
  if (blocked.value) return
  return submit(async () => {
    if (support.value?.hasOaSource !== false) return
    const saved = await presalesApi.update(support.value.id, updateFields(support.value))
    notify(label + '已保存')
    await router.push({ path: '/presales-supports/' + saved.id, query: { workflowType, from } })
  })
}

onMounted(load)
</script>

<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回技术支持详情' : objectBackLabel(from, '返回技术支持清单') }}</RouterLink>
  <section class="surface edit-surface">
    <p v-if="support" class="form-context muted">{{ label }}编号 <span class="mono">{{ support.supportNo }}</span></p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form v-if="support?.hasOaSource === false" @submit.prevent="askToSave">
        <div class="form-grid">
          <FormField :label="label + '名称'" wide required :error="fields.title" v-slot="{ id: field }">
            <input :id="field" v-model="draft.title" maxlength="200" required />
          </FormField>
          <template v-if="support">
            <FormField label="处理状态" required :error="fields.status" v-slot="{ id: field }">
              <select :id="field" v-model="status">
                <option v-for="(label, value) in presalesStatuses" :key="value" :value="value">{{ label }}</option>
              </select>
            </FormField>
            <FormField label="实际完成日期" :error="fields.actualCompletionDate"
              :hint="reopening ? '重新打开后将清空实际完成日期。' : undefined" v-slot="{ id: field, descriptionId }">
              <input :id="field" :value="reopening ? '' : actualDate" :disabled="reopening" :aria-describedby="descriptionId"
                type="date" min="1000-01-01" max="9999-12-31" @input="actualDate = ($event.target as HTMLInputElement).value" />
            </FormField>
          </template>
          <FormField label="提出人" :error="fields.proposedBy" v-slot="{ id: field, descriptionId }">
            <span v-if="support && !support.proposedBy && !draft.proposedBy" class="muted">来源未提供，可选择提出人补正</span>
            <PersonSelect :id="field" v-model="draft.proposedBy" :seed="proposerSeed" :description-id="descriptionId" />
          </FormField>
          <FormField label="提出日期" :required="!!support" :hint="support ? undefined : '留空使用当前业务日期。'"
            :error="fields.proposedOn" v-slot="{ id: field, descriptionId }">
            <input :id="field" v-model="draft.proposedOn" type="date" min="1000-01-01" max="9999-12-31"
              :required="!!support" :aria-describedby="descriptionId" />
          </FormField>
          <FormField v-for="(item, index) in presalesDictionaries" :key="item.name" :label="item.label"
            :error="fields[item.name]" v-slot="{ id: field }">
            <select :id="field" v-model="draft[item.name]">
              <option :value="null">未设置</option>
              <option v-if="retired(index)" :value="retired(index)">{{ support?.[item.oldLabel] || '历史选项' }}</option>
              <option v-for="option in dictionaryItems[index]" :key="option.id" :value="option.id">{{ option.label }}</option>
            </select>
          </FormField>
          <FormField label="关联研发项目" :error="fields.rdProjectId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.rdProjectId">
              <option :value="null">无关联</option>
              <option v-if="support?.rdProjectId && !projects.some(project => project.id === support?.rdProjectId)"
                :value="support.rdProjectId">{{ support.rdProjectName || '原关联项目' }}</option>
              <option v-for="project in projects" :key="project.id" :value="project.id">{{ project.name }} · {{ project.projectNo }}</option>
            </select>
          </FormField>
          <FormField v-for="association in issueAssociations" :key="association.id" :label="'关联' + association.label"
            :error="fields[association.id]" v-slot="{ id: field }">
            <IssueAssociationSelect :id="field" :association="association" :name="support?.[association.name]"
              :model-value="draft[association.id] || ''" @update:model-value="draft[association.id] = $event || null" />
          </FormField>
          <FormField label="要求完成日期" :error="fields.requiredCompletionDate" v-slot="{ id: field }">
            <input :id="field" v-model="draft.requiredCompletionDate" type="date" min="1000-01-01" max="9999-12-31" />
          </FormField>
          <FormField v-if="!serviceDates" label="预计完成日期" :error="fields.expectedCompletionDate" v-slot="{ id: field }">
            <input :id="field" v-model="draft.expectedCompletionDate" type="date" min="1000-01-01" max="9999-12-31" />
          </FormField>
          <FormField v-if="support && status !== 'UNASSIGNED'" label="参与人" wide :error="fields.participants">
            <ParticipantFields v-model="participantDraft" :seed="support.participants" :owner-required="status === 'IN_PROGRESS'" />
          </FormField>
          <FormField v-for="rich in presalesRichFields" :key="rich.name" :label="rich.label"
            :required="rich.name === 'requirementHtml'" wide :error="fields[rich.name] || fields[rich.images]" v-slot="{ id: field }">
            <RichTextEditor :id="field" v-model="draft[rich.name]" :label="rich.label" :purpose="rich.purpose"
              @busy="richBusy[rich.name] = $event" />
          </FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }">
            <textarea :id="field" v-model="draft.description" rows="3" />
          </FormField>
          <FormField label="附件" wide :error="fields.attachmentFileIds">
            <PrivateAttachments v-model="files" purpose="PRESALES_ATTACHMENT" @busy="attachmentBusy = $event" />
          </FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="form-actions">
          <RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="blocked">保存修改</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
  <ModalPanel v-model="confirmUnassign" title="改为未分派">
    <p>改为未分派将移除当前参与人。</p>
    <template #footer>
      <button class="button" type="button" @click="confirmUnassign = false">取消</button>
      <button class="button primary" type="button" @click="save">确认并保存</button>
    </template>
  </ModalPanel>
</template>
