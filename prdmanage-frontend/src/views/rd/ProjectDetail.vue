<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { projectApi, type Project } from '../../api/rd'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import RecordHeading from '../../components/common/RecordHeading.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import DocumentList from '../collaboration/DocumentList.vue'
import { describeError } from '../../composables/useFormFeedback'
import { usePageReady, useScrollRetention } from '../../composables/usePageReturn'
import { isDecimalString, type EntityId } from '../../utils/decimalString'
import ProjectInfo from './ProjectInfo.vue'
import ProjectActions from './ProjectActions.vue'
import ProjectMembers from './ProjectMembers.vue'
import ProjectWork from './ProjectWork.vue'
import ProjectSummaryStats from './ProjectSummaryStats.vue'
import TaskGanttPanel from './TaskGanttPanel.vue'
import RdTaskDrawer from './RdTaskDrawer.vue'
import TaskPackageDrawer from './TaskPackageDrawer.vue'
import type { GanttMode } from './ganttModel'
import { objectBackLabel, parseTaskStatuses, projectTaskQuery, returnPath, type ProjectTaskMetric } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const route = useRoute()
const router = useRouter()
const id = route.params.id as string
const from = computed(() => returnPath(route.query.from, '/rd-projects'))
const tabs = computed(() => [
  { id: 'tasks', label: '项目任务', module: 'RD_TASK' },
  { id: 'gantt', label: '甘特图', module: 'RD_TASK' },
  { id: 'members', label: '项目成员' },
  { id: 'documents', label: '文档', module: 'DOCUMENT' },
  { id: 'comments', label: '评论', module: 'COMMENT' },
].filter(item => !item.module || session.can(item.module, 'VIEW')))
const tab = computed(() => tabs.value.find(item => item.id === route.query.tab)?.id ?? tabs.value[0]?.id ?? 'members')
const anchor = computed(() => isDecimalString(route.query.commentId) ? route.query.commentId : undefined)
const project = ref<Project>()
const parent = ref<Project>()
const loading = ref(true)
const progressLoading = ref(false)
const failure = ref('')
const progressFailure = ref('')
const ganttMode = computed<GanttMode>({
  get: () => route.query.ganttMode === 'PACKAGE' ? 'PACKAGE' : 'PROJECT',
  set: value => {
    void router.replace({ path: route.path, query: {
      ...route.query, ganttMode: value === 'PACKAGE' ? value : undefined,
      ganttPackageId: value === 'PACKAGE' ? route.query.ganttPackageId : undefined,
    } })
  },
})
const ganttPackageId = computed<string | null>({
  get: () => isDecimalString(route.query.ganttPackageId) ? route.query.ganttPackageId : null,
  set: value => {
    void router.replace({ path: route.path, query: { ...route.query, ganttPackageId: value ?? undefined } })
  },
})
const selectedTaskId = ref<EntityId | null>(null)
const taskOpen = ref(false)
const selectedPackageId = ref<EntityId | null>(null)
const packageOpen = ref(false)
const showActiveMetric = computed(() => tab.value === 'tasks' &&
  !['q', 'participantId', 'participantRole', 'packageId', 'unpackaged'].some(key => route.query[key]))
usePageReady(progressLoading)
useScrollRetention(progressLoading)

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
async function refreshProgress() {
  progressLoading.value = true
  progressFailure.value = ''
  try {
    project.value = await projectApi.get(id)
  } catch (error) {
    progressFailure.value = describeError(error)
  } finally {
    progressLoading.value = false
  }
}
function choose(value: string) {
  return { path: route.path, query: { ...route.query, tab: value } }
}
function showMetric(metric: ProjectTaskMetric) {
  void router.replace({ path: route.path, query: {
    ...route.query, ...projectTaskQuery(metric), packageId: undefined, unpackaged: undefined,
    q: undefined, participantId: undefined, participantRole: undefined, editPackageId: undefined,
  } })
}
function showTask(taskId: EntityId) {
  selectedTaskId.value = taskId
  taskOpen.value = true
}
function showPackage(packageId: EntityId) {
  selectedPackageId.value = packageId
  packageOpen.value = true
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="from">← {{ objectBackLabel(from, '返回研发项目清单') }}</RouterLink>
  <LoadFeedback preserve :loading="loading" :failure="failure" @retry="load">
    <template v-if="project">
      <RecordHeading :title="project.name" :number="project.projectNo">
        <template #actions>
          <ProjectActions :project="project" @changed="load" @stale="load" @removed="router.push(from)" />
          <RouterLink v-if="!project.archived && session.can('RD_PROJECT', 'EDIT')" class="button primary"
            :to="{ path: route.path + '/edit', query: { from } }">编辑</RouterLink>
        </template>
      </RecordHeading>
      <section class="surface project-summary">
        <ProjectInfo :project="project" :parent-name="parent?.name" />
        <ProjectSummaryStats :project="project" :can-view-tasks="session.can('RD_TASK', 'VIEW')"
          :show-active="showActiveMetric" :status="parseTaskStatuses(route.query.status)"
          :overdue="route.query.overdue === 'true'" @select="showMetric" />
        <p v-if="progressFailure" class="inline-error" role="alert">
          {{ progressFailure }} <button class="text-button" type="button" @click="refreshProgress">重新加载任务统计</button>
        </p>
      </section>
      <nav class="actions project-tabs" aria-label="项目详情页签">
        <RouterLink v-for="item in tabs" :key="item.id" class="button" :class="{ active: tab === item.id }"
          :to="choose(item.id)">{{ item.label }}</RouterLink>
        <RouterLink v-if="session.can('ISSUE', 'VIEW')" class="text-button"
          :to="{ path: '/issues', query: { rdProjectId: id, from: route.fullPath } }">关联工单</RouterLink>
      </nav>
      <ProjectMembers v-if="tab === 'members'" :project="project" />
      <ProjectWork v-else-if="tab === 'tasks'" :project="project" @changed="refreshProgress"
        @select-task="showTask" @select-package="showPackage" />
      <TaskGanttPanel v-else-if="tab === 'gantt'" :locked-project-id="id" v-model:mode="ganttMode"
        v-model:package-id="ganttPackageId" @select-task="showTask($event.id)" @select-package="showPackage($event.id)" />
      <DocumentList v-else-if="tab === 'documents'" target="RD_PROJECT" :target-id="id" :read-only="project.archived" />
      <CommentPanel v-else target="RD_PROJECT" :target-id="id" :read-only="project.archived" :anchor-id="anchor" />
    </template>
  </LoadFeedback>
  <RdTaskDrawer v-model="taskOpen" :title="tab === 'gantt' ? '研发任务详情' : '研发任务概览'"
    :task-id="selectedTaskId" :project-status="project?.status" :from="route.fullPath" />
  <TaskPackageDrawer v-model="packageOpen" :project-id="id" :package-id="selectedPackageId" :from="route.fullPath" />
</template>
<style scoped>
.project-summary { padding: 20px; }
.project-summary :deep(.record-details) { grid-template-columns: repeat(3, minmax(65px, max-content) minmax(85px, 1fr)); }
.project-tabs { margin-block: 18px 12px; }
@media (max-width: 1120px) { .project-summary :deep(.record-details) { grid-template-columns: repeat(2, minmax(65px, max-content) 1fr); } }
@media (max-width: 760px) { .project-summary :deep(.record-details) { grid-template-columns: minmax(65px, max-content) 1fr; } }
</style>
