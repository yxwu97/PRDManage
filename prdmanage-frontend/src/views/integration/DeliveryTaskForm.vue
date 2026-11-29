<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { deliveryApi, type DeliveryWrite } from '../../api/delivery'
import type { PrivateFile } from '../../api/file'
import { userApi, type UserOption } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import PrivateAttachments from '../../components/common/PrivateAttachments.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { ApiError } from '../../utils/http'
import { idFrom, returnPath } from '../rd/presentation'

const route = useRoute()
const router = useRouter()
const id = typeof route.params.id === 'string' ? route.params.id : undefined
const projectId = ref(idFrom(route.query.projectId))
const project = ref<Awaited<ReturnType<typeof deliveryApi.project>>>()
const from = computed(() => returnPath(route.query.from, projectId.value
  ? '/integration-projects/' + projectId.value + '?tab=tasks' : '/integration-tasks'))
const draft = reactive<DeliveryWrite>({
  taskNo: '', name: '', ownerId: null, plannedStartDate: '', plannedEndDate: '',
  description: '', attachmentFileIds: [],
})
const attachment = ref<PrivateFile[]>([])
const owner = ref<UserOption>()
const loading = ref(true)
const uploading = ref(false)
const loadError = ref('')
const versionConflict = ref(false)
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const task = id ? await deliveryApi.detail(id) : undefined
    if (task) projectId.value = task.projectId
    if (!projectId.value) throw new Error('请从集成项目的任务页签新建交付任务')
    project.value = await deliveryApi.project(projectId.value)
    if (task) {
      Object.assign(draft, {
        taskNo: task.taskNo, name: task.name, ownerId: task.ownerId, plannedStartDate: task.plannedStartDate ?? '',
        plannedEndDate: task.plannedEndDate ?? '', description: task.description ?? '', version: task.version,
      })
      attachment.value = task.attachments
      if (task.ownerId && task.ownerName) {
        const selected = await userApi.options(task.ownerName).catch(() => undefined)
        owner.value = selected?.items.find(person => person.userId === task.ownerId) ?? {
          userId: task.ownerId, displayName: task.ownerName, userNo: '', departmentName: '',
        }
      }
    }
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}

function save() {
  if (!projectId.value || uploading.value) return
  versionConflict.value = false
  return submit(async () => {
    const key = projectId.value!
    try {
      await deliveryApi.save(key, {
        ...draft, taskNo: draft.taskNo.trim(), name: draft.name.trim(), plannedStartDate: draft.plannedStartDate || null,
        plannedEndDate: draft.plannedEndDate || null, description: draft.description?.trim() || null,
        attachmentFileIds: attachment.value.map(file => file.fileId),
      }, id)
      notify(id ? '交付任务已更新' : '交付任务已创建')
      await router.push(from.value)
    } catch (error) {
      versionConflict.value = error instanceof ApiError && error.details.errorCode === 'VERSION_CONFLICT'
      throw error
    }
  })
}

async function reloadCurrent() {
  await load()
  if (!loadError.value) {
    versionConflict.value = false
    failure.value = ''
    fields.value = {}
    notify('已读取最新记录')
  }
}
onMounted(load)
</script>

<template>
  <RouterLink class="back-link" :to="from">← 返回来源页面</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <p v-if="project?.archived" class="surface delivery-form">归档项目的任务仅可查看</p>
    <form v-else-if="project" class="surface delivery-form form-grid" @submit.prevent="save">
      <p class="span-all muted">所属项目 {{ project.name }}</p>
      <FormField label="任务编号" required :error="fields.taskNo" v-slot="{ id: field }">
        <input :id="field" v-model="draft.taskNo" maxlength="64" required :readonly="Boolean(id)" />
      </FormField>
      <FormField label="任务名称" required :error="fields.name" v-slot="{ id: field }">
        <input :id="field" v-model="draft.name" maxlength="120" required />
      </FormField>
      <FormField label="责任人" :error="fields.ownerId" v-slot="{ id: field }">
        <PersonSelect :id="field" v-model="draft.ownerId" :seed="owner" />
      </FormField>
      <FormField label="计划开始" :error="fields.plannedStartDate" v-slot="{ id: field }">
        <input :id="field" v-model="draft.plannedStartDate" type="date" />
      </FormField>
      <FormField label="预计完成" :error="fields.plannedEndDate" v-slot="{ id: field }">
        <input :id="field" v-model="draft.plannedEndDate" type="date" :min="draft.plannedStartDate ?? undefined" />
      </FormField>
      <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }">
        <textarea :id="field" v-model="draft.description" rows="4" />
      </FormField>
      <div class="span-all">
        <PrivateAttachments v-model="attachment" purpose="INTEGRATION_TASK_ATTACHMENT" @busy="uploading = $event" />
      </div>
      <p v-if="failure" class="span-all inline-error" role="alert">{{ failure }}</p>
      <p v-if="versionConflict" class="span-all muted">当前填写内容已保留。重新读取时会载入最新记录。</p>
      <div class="span-all actions form-actions">
        <RouterLink class="button" :to="from">取消</RouterLink>
        <button v-if="versionConflict" type="button" class="button" :disabled="pending" @click="reloadCurrent">重新读取</button>
        <button class="button primary" type="submit" :disabled="pending || uploading || versionConflict">保存</button>
      </div>
    </form>
  </LoadFeedback>
</template>

<style scoped>
.delivery-form { padding: 20px; }
.span-all { grid-column: 1 / -1; }
</style>
