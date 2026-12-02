<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { projectApi, type Project } from '../../api/rd'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'
import type { EntityId } from '../../utils/decimalString'
import ProjectActions from './ProjectActions.vue'
import ProjectInfo from './ProjectInfo.vue'

const props = defineProps<{ projectId: EntityId | null; from?: string }>()
const emit = defineEmits<{ changed: []; removed: [] }>()
const open = defineModel<boolean>({ required: true })
const project = ref<Project>()
const parentName = ref('')
const loading = ref(false)
const failure = ref('')
let generation = 0

async function load() {
  const request = ++generation
  const id = props.projectId
  project.value = undefined
  parentName.value = ''
  failure.value = ''
  loading.value = open.value && id !== null
  if (!open.value || !id) return
  try {
    const result = await projectApi.get(id)
    if (request !== generation) return
    project.value = result
    if (result.parentId) {
      void projectApi.get(result.parentId).then(parent => {
        if (request === generation) parentName.value = parent.name
      }).catch(() => undefined)
    }
  } catch (error) {
    if (request !== generation) return
    failure.value = error instanceof ApiError && (error.status === 403 || error.status === 404)
      ? '研发项目不存在或无权访问' : describeError(error)
  } finally {
    if (request === generation) loading.value = false
  }
}

function reloadAndEmit() {
  void load()
  emit('changed')
}

function closeAndEmit() {
  open.value = false
  emit('removed')
}

watch([open, () => props.projectId], load, { immediate: true })
onScopeDispose(() => { generation++ })
</script>

<template>
  <DetailsDrawer v-model="open" title="研发项目概览">
    <LoadFeedback :loading="loading" :failure="failure" @retry="load">
      <ProjectInfo v-if="project" :project="project" :parent-name="parentName" />
    </LoadFeedback>
    <template v-if="project" #footer>
      <ProjectActions :project="project" compact @changed="reloadAndEmit" @removed="closeAndEmit" />
      <RouterLink class="button primary" :to="{ path: '/rd-projects/' + project.id, query: from ? { from } : undefined }">
        查看详情
      </RouterLink>
    </template>
  </DetailsDrawer>
</template>
