<script setup lang="ts">
import { computed, ref } from 'vue'
import { allPages, projectApi, type Project, type ProjectAction } from '../../api/rd'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import { useNotice } from '../../composables/useNotice'
import { projectActions } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ project: Project; compact?: boolean; deleteOnly?: boolean }>()
const emit = defineEmits<{ changed: [Project]; removed: []; stale: [] }>()
const action = ref<ProjectAction | 'DELETE' | 'MOVE'>()
const open = ref(false)
const parents = ref<Project[]>([])
const parentId = ref('')
const parentsLoading = ref(false)
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

const labels = { ...projectActions, DELETE: '删除', MOVE: '移动项目' }
const available = computed<ProjectAction[]>(() => {
  if (props.deleteOnly || !session.can('RD_PROJECT', 'EDIT')) return []
  const p = props.project
  if (p.archived) return p.canRestore ? ['RESTORE'] : []
  if (p.status === 'CLOSED' && p.canReopen) return ['REOPEN', 'ARCHIVE']
  return ({ NOT_STARTED: ['START', 'ARCHIVE'], IN_PROGRESS: ['HOLD', 'CLOSE'], ON_HOLD: ['RESUME', 'CLOSE'], CLOSED: ['ARCHIVE'] } as const)[p.status].slice()
})
const canDelete = computed(() => !props.project.archived && session.can('RD_PROJECT', 'DELETE'))
const title = computed(() => action.value ? labels[action.value] : '')
async function prepare(next: typeof action.value) {
  action.value = next
  failure.value = ''
  fields.value = {}
  open.value = true
  if (next === 'MOVE') {
    parentsLoading.value = true
    parentId.value = props.project.parentId ?? ''
    try {
      const rows = await allPages(params => projectApi.list(params))
      const branches = new Map(rows.map(row => [row.id, row.parentId]))
      parents.value = rows.filter(row => {
        for (let id: string | null | undefined = row.id; id; id = branches.get(id)) {
          if (id === props.project.id) return false
        }
        return row.status !== 'CLOSED'
      })
    } catch {
      failure.value = '无法加载上级项目，请关闭后重试。'
    } finally {
      parentsLoading.value = false
    }
  }
}
function confirm() {
  if (!action.value || parentsLoading.value) return
  const next = action.value
  const { id, version } = props.project
  return submit(async () => {
    if (next === 'DELETE') {
      await projectApi.remove(id, version)
      emit('removed')
    } else {
      try {
        emit('changed', next === 'MOVE' ? await projectApi.move(id, parentId.value || null, version)
          : await projectApi.transition(id, next, version))
      } catch (error) {
        if (next !== 'REOPEN' || !(error instanceof ApiError) || error.status !== 409) throw error
        open.value = false
        notify(error.message + '。正在刷新项目，请核对最新状态。')
        emit('stale')
        return
      }
    }
    notify('操作已完成')
    open.value = false
  })
}
</script>
<template>
  <div class="actions">
    <button v-for="entry in available.filter(item => !compact || ['ARCHIVE', 'RESTORE'].includes(item))"
      :key="entry" type="button" class="button" @click="prepare(entry)">{{ labels[entry] }}</button>
    <button v-if="!deleteOnly && !compact && !project.archived && project.status !== 'CLOSED' && session.can('RD_PROJECT', 'EDIT')" type="button" class="button" @click="prepare('MOVE')">移动项目</button>
    <button v-if="canDelete" type="button" :class="deleteOnly ? 'text-button danger' : 'button danger-button'" @click="prepare('DELETE')">删除</button>
  </div>
  <ModalPanel v-if="action" v-model="open" :title="title" :dismissible="!pending">
    <FormField v-if="action === 'MOVE'" label="上级项目" :error="fields.parentId" v-slot="{ id }">
      <select :id="id" v-model="parentId" :disabled="parentsLoading">
        <option value="">无上级（顶层项目）</option>
        <option v-for="parent in parents" :key="parent.id" :value="parent.id">{{ parent.name }} · {{ parent.projectNo }}</option>
      </select>
    </FormField>
    <p v-else-if="action === 'REOPEN'">确认将项目「{{ project.name }}」恢复为开发中？原完成日{{ project.actualEndDate || '未登记' }}将保留在历史记录中，已有任务保持不变。</p>
    <p v-else>确认{{ title }}项目「{{ project.name }}」？</p>
    <p v-if="action === 'DELETE'">将一并删除该项目的任务包、任务、成员及相关文档和评论，并解除关联工单和售前支持的研发项目绑定。</p>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="open = false">取消</button>
      <button class="button primary" type="button" :disabled="pending || parentsLoading" @click="confirm">确认{{ title }}</button>
    </template>
  </ModalPanel>
</template>
<style scoped>
.danger-button { color: var(--danger); }
p { overflow-wrap: anywhere; }
</style>
