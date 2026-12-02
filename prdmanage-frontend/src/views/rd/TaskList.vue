<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { allPages, projectApi, type Project, type Task, type TaskPackage } from '../../api/rd'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import { listDrillBack, useListReturn } from '../../composables/useListReturn'
import { useSessionStore } from '../../stores/session'
import type { EntityId } from '../../utils/decimalString'
import TaskTable from './TaskTable.vue'
import TaskPackageTable from './TaskPackageTable.vue'
import TaskGanttPanel from './TaskGanttPanel.vue'
import TaskInfo from './TaskInfo.vue'
import PackageInfo from './PackageInfo.vue'
import RdProjectDrawer from './RdProjectDrawer.vue'
import type { GanttMode } from './ganttModel'
import { idFrom, objectBackLabel } from './presentation'

const views = [
  { id: 'tasks', label: '研发任务' },
  { id: 'packages', label: '研发任务包' },
  { id: 'gantt', label: '甘特图' },
] as const
type View = typeof views[number]['id']
const session = useSessionStore()
const route = useRoute()
const router = useRouter()
const returningToList = useListReturn(path => path.startsWith('/tasks/') || path.startsWith('/rd-projects/'))
const drillBack = computed(() => listDrillBack(route))
const view = computed<View>(() => views.find(item => item.id === route.query.view)?.id ?? 'tasks')
const mode = computed<GanttMode>(() => route.query.ganttMode === 'PACKAGE' ? 'PACKAGE' : 'PROJECT')
const projectId = computed(() => idFrom(route.query.projectId))
const packageId = computed(() => idFrom(route.query.packageId))
const projects = shallowRef<Project[]>([])
const selectedTask = shallowRef<Task>()
const selectedProject = shallowRef<Project>()
const selectedPackage = shallowRef<TaskPackage>()
const taskOpen = ref(false)
const packageOpen = ref(false)
const projectDrawerOpen = ref(false)
const drawerProjectId = ref<EntityId | null>(null)
const refreshKey = ref(0)
let loadingProjects = false
const canEditSelected = computed(() => {
  const task = selectedTask.value
  return !!task && !task.archived && session.can('RD_TASK', 'EDIT') && selectedProject.value?.status !== 'CLOSED'
})

function showView(next: View) {
  if (next === view.value) return
  const query: LocationQueryRaw = { ...route.query, view: next === 'tasks' ? undefined : next, ganttMode: undefined }
  if (next === 'gantt') query.ganttMode = projectId.value && packageId.value ? 'PACKAGE' : 'PROJECT'
  void router.push({ path: '/tasks', query })
}

function setMode(value: GanttMode) {
  void router.replace({ path: '/tasks', query: { ...route.query, ganttMode: value, packageId: value === 'PACKAGE' ? packageId.value : undefined } })
}

function setProject(value: EntityId | null) {
  void router.replace({ path: '/tasks', query: { ...route.query, projectId: value ?? undefined, packageId: undefined } })
}

function setPackage(value: EntityId | null) {
  void router.replace({ path: '/tasks', query: { ...route.query, packageId: value ?? undefined } })
}

function taskLocation(row: Task, edit = false) {
  return { path: `/tasks/${row.id}${edit ? '/edit' : ''}`, query: { from: route.fullPath } }
}

async function showTask(task: Task) {
  selectedTask.value = task
  selectedProject.value = projects.value.find(project => project.id === task.projectId)
  taskOpen.value = true
  if (selectedProject.value || task.archived || !session.can('RD_TASK', 'EDIT')) return
  const project = await projectApi.get(task.projectId).catch(() => undefined)
  if (selectedTask.value === task) selectedProject.value = project
}

function showPackage(item: TaskPackage) {
  selectedPackage.value = item
  packageOpen.value = true
}

function openProjectDrawer(id: EntityId) {
  drawerProjectId.value = id
  projectDrawerOpen.value = true
}

async function loadProjects() {
  if (view.value === 'gantt' || loadingProjects || !session.can('RD_PROJECT', 'VIEW')) return
  loadingProjects = true
  try {
    projects.value = await allPages(params => projectApi.list(params))
  } catch {
    projects.value = []
  } finally {
    loadingProjects = false
  }
}

function refreshProjectLists() {
  refreshKey.value++
  void loadProjects()
}

watch(view, loadProjects, { immediate: true })
</script>

<template>
  <div v-if="drillBack" class="form-context">
    <RouterLink class="text-button" :to="drillBack">← {{ objectBackLabel(drillBack, '返回') }}</RouterLink>
  </div>
  <nav class="actions task-views" aria-label="任务管理视图">
    <button v-for="option in views" :key="option.id" class="button" :class="{ active: view === option.id }"
      type="button" :aria-pressed="view === option.id" @click="showView(option.id)">{{ option.label }}</button>
  </nav>
  <TaskTable v-if="view === 'tasks'" :projects="projects" :returning="returningToList" :refresh-key="refreshKey"
    @select="showTask" @select-project="openProjectDrawer" />
  <TaskPackageTable v-else-if="view === 'packages'" :projects="projects" :refresh-key="refreshKey"
    @select="showPackage" @select-project="openProjectDrawer" />
  <TaskGanttPanel v-else :mode="mode" :project-id="projectId" :package-id="packageId"
    @update:mode="setMode" @update:project-id="setProject" @update:package-id="setPackage"
    @select-task="showTask" @select-package="showPackage" />
  <DetailsDrawer v-model="taskOpen" :title="view === 'gantt' ? '研发任务详情' : '研发任务概览'">
    <TaskInfo v-if="selectedTask" :task="selectedTask" />
    <template v-if="selectedTask" #footer>
      <RouterLink v-if="canEditSelected" class="button" :to="taskLocation(selectedTask, true)">编辑</RouterLink>
      <RouterLink class="button primary" :to="taskLocation(selectedTask)">查看详情</RouterLink>
    </template>
  </DetailsDrawer>
  <DetailsDrawer v-model="packageOpen" title="研发任务包详情">
    <PackageInfo v-if="selectedPackage" :item="selectedPackage" />
  </DetailsDrawer>
  <RdProjectDrawer v-model="projectDrawerOpen" :project-id="drawerProjectId" :from="route.fullPath"
    @changed="refreshProjectLists" @removed="refreshProjectLists" />
</template>

<style scoped>
.task-views { margin-bottom: 14px; }
</style>
