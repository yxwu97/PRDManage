<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { projectApi, type Project } from '../../api/rd'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import { describeError } from '../../composables/useFormFeedback'
import { isDecimalString } from '../../utils/decimalString'
import ProjectInfo from './ProjectInfo.vue'
import ProjectActions from './ProjectActions.vue'
import ProjectMembers from './ProjectMembers.vue'
import ProjectWork from './ProjectWork.vue'
import { objectBackLabel, returnPath } from './presentation'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string
const from = returnPath(route.query.from, '/rd-projects')
const requestedTab = route.query.tab
const tab = requestedTab === 'tasks' || requestedTab === 'comments' || requestedTab === 'documents' ? requestedTab : 'members'
const anchor = isDecimalString(route.query.commentId) ? route.query.commentId : undefined
const project = ref<Project>()
const parent = ref<Project>()
const loading = ref(false)
const failure = ref('')
async function load() {
  loading.value = true
  failure.value = ''
  try {
    const current = await projectApi.get(id)
    project.value = current
    parent.value = current.parentId ? await projectApi.get(current.parentId).catch(() => undefined) : undefined
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    loading.value = false
  }
}
function choose(value: string) {
  return { path: route.path, query: { ...route.query, tab: value } }
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回研发项目清单') }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <template v-if="project">
      <RecordHeading :title="project.name" :number="project.projectNo">
        <template #actions>
          <ProjectActions :project="project" @changed="load" @removed="router.push(from)" />
          <RouterLink v-if="!project.archived && project.status !== 'CLOSED'" class="button primary"
            :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <section class="surface project-summary"><ProjectInfo :project="project" :parent-name="parent?.name" /></section>
      <nav class="actions project-tabs" aria-label="项目详情页签">
        <RouterLink class="button" :class="{ active: tab === 'members' }" :to="choose('members')">项目成员</RouterLink>
        <RouterLink class="button" :class="{ active: tab === 'tasks' }" :to="choose('tasks')">项目任务</RouterLink>
        <RouterLink class="button" :class="{ active: tab === 'documents' }" :to="choose('documents')">文档</RouterLink>
        <RouterLink class="button" :class="{ active: tab === 'comments' }" :to="choose('comments')">评论</RouterLink>
        <RouterLink class="text-button" :to="{ path: '/issues', query: { rdProjectId: id } }">关联工单</RouterLink>
      </nav>
      <ProjectMembers v-if="tab === 'members'" :project="project" />
      <ProjectWork v-else-if="tab === 'tasks'" :project="project" />
      <DocumentList v-else-if="tab === 'documents'" target="RD_PROJECT" :target-id="id" :read-only="project.archived" />
      <CommentPanel v-else target="RD_PROJECT" :target-id="id" :read-only="project.archived" :anchor-id="anchor" />
    </template>
  </LoadFeedback>
</template>
<style scoped>
.project-summary { padding: 20px; }
.project-summary :deep(.record-details) { grid-template-columns: repeat(3, minmax(65px, max-content) minmax(85px, 1fr)); }
.project-tabs { margin-block: 18px 12px; }
@media (max-width: 1120px) { .project-summary :deep(.record-details) { grid-template-columns: repeat(2, minmax(65px, max-content) 1fr); } }
@media (max-width: 760px) { .project-summary :deep(.record-details) { grid-template-columns: minmax(65px, max-content) 1fr; } }
</style>
