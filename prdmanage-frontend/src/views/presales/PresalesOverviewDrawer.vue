<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { lookupWorkflow, supportApi, type PresalesDetail } from '../../api/presales'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { useDrawerReturn } from '../../composables/usePageReturn'
import type { EntityId } from '../../utils/decimalString'
import { ApiError } from '../../utils/http'
import PresalesInfo from './PresalesInfo.vue'

const props = defineProps<{ supportId: EntityId | null; from?: string; restorationKey?: string }>()
const open = defineModel<boolean>({ required: true })
const currentId = useDrawerReturn(props.restorationKey ?? 'presales-overview', 'presales', open, () => props.supportId)
const support = ref<PresalesDetail>()
const loading = ref(false)
const failure = ref('')
let generation = 0

async function load() {
  const request = ++generation
  const id = currentId()
  support.value = undefined
  failure.value = ''
  loading.value = open.value && id !== null
  if (!open.value || !id) return
  try {
    const workflow = await lookupWorkflow(id)
    if (request !== generation) return
    const result = await supportApi(workflow).get(id)
    if (request === generation) support.value = result
  } catch (error) {
    if (request !== generation) return
    failure.value = error instanceof ApiError && (error.status === 403 || error.status === 404)
      ? '技术支持不存在或无权访问' : describeError(error)
  } finally {
    if (request === generation) loading.value = false
  }
}

watch([open, currentId], load, { immediate: true })
onScopeDispose(() => { generation++ })
</script>

<template>
  <DetailsDrawer v-model="open" title="技术支持概览">
    <LoadFeedback :loading="loading" :failure="failure" @retry="load">
      <PresalesInfo v-if="support" :support="support" />
    </LoadFeedback>
    <template v-if="support" #footer>
      <RouterLink class="button primary"
        :to="{ name: 'presales-support-detail', params: { id: support.id }, query: { workflowType: support.workflowType, from } }">查看详情</RouterLink>
    </template>
  </DetailsDrawer>
</template>
