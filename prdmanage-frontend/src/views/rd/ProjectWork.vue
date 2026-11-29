<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { packageApi, taskApi, type PackageWrite, type Project, type TaskPackage } from '../../api/rd'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, taskStatuses } from './presentation'

const props = defineProps<{ project: Project }>()
const route = useRoute()
const writable = computed(() => !props.project.archived && props.project.status !== 'CLOSED')
const packages = useListState('rd-packages-' + props.project.id, {})
const initialPackage = idFrom(route.query.packageId) ?? ''
const tasks = useListState('rd-project-tasks-' + props.project.id + ':' + initialPackage, { packageId: initialPackage })
const taskFilters = computed(() => ({ packageId: tasks.state.filters.packageId || undefined }))
const pack = useBusinessList(packages.state, computed(() => ({})), params => packageApi.list(props.project.id, params))
const task = useBusinessList(tasks.state, taskFilters, params => taskApi.list(params, props.project.id))
const packageOpen = ref(false)
const editing = ref<TaskPackage>()
const draft = reactive<PackageWrite>({ name: '', dueDate: null, sourceDescription: '', description: '' })
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
function showPackage(item?: TaskPackage) {
  editing.value = item
  Object.assign(draft, { name: item?.name ?? '', dueDate: item?.dueDate ?? null, sourceDescription: item?.sourceDescription ?? '', description: item?.description ?? '', version: item?.version })
  failure.value = ''
  fields.value = {}
  packageOpen.value = true
}
function savePackage() {
  return submit(async () => {
    await packageApi.save(props.project.id, { ...draft, name: draft.name.trim(), dueDate: draft.dueDate || null }, editing.value?.id)
    packageOpen.value = false
    notify('任务包已保存')
    await pack.load()
  })
}
function showTasks(packageId: string) {
  tasks.state.draft.packageId = packageId
  tasks.query()
}
</script>
<template>
  <div class="work-panels">
    <BusinessResults title="研发任务包" :total="pack.total.value" :page-num="packages.state.pageNum" :page-size="packages.state.pageSize"
      :loading="pack.loading.value" :failure="pack.failure.value" @retry="pack.load" @page="packages.state.pageNum = $event" @size="packages.changeSize">
      <template #actions><button v-if="writable" class="button" type="button" @click="showPackage()">新建任务包</button></template>
      <table>
        <thead><tr><th>任务包编号</th><th class="table-name">名称</th><th>下达人</th><th>截止日期</th><th>进度</th><th>操作</th></tr></thead>
        <tbody><tr v-for="item in pack.rows.value" :key="item.id">
          <td class="mono">{{ item.packageNo }}</td><td class="table-name" :title="item.description || undefined">{{ item.name }}</td><td class="table-summary">{{ item.issuedByName }}</td>
          <td class="table-date">{{ item.dueDate || '—' }}</td><td>{{ item.completedCount }} / {{ item.taskCount }} 完成</td>
          <td><div class="actions">
            <button type="button" class="text-button" @click="showTasks(item.id)">查看任务</button>
            <button v-if="writable" type="button" class="text-button" @click="showPackage(item)">编辑</button>
          </div></td>
        </tr></tbody>
      </table>
    </BusinessResults>
    <BusinessResults title="项目任务" :total="task.total.value" :page-num="tasks.state.pageNum" :page-size="tasks.state.pageSize"
      :loading="task.loading.value" :failure="task.failure.value" @retry="task.load" @page="tasks.state.pageNum = $event" @size="tasks.changeSize">
      <template #actions>
        <button v-if="tasks.state.filters.packageId" class="button" type="button" @click="showTasks('')">显示全部任务</button>
        <RouterLink v-if="writable" class="button primary" :to="{ path: '/tasks/new', query: { projectId: project.id, packageId: tasks.state.filters.packageId || undefined, from: route.fullPath } }">新建任务</RouterLink>
      </template>
      <table>
        <thead><tr><th>任务编号</th><th class="table-name">任务名称</th><th class="table-name">任务包</th><th>责任人</th><th>状态</th><th>预计完成</th></tr></thead>
        <tbody><tr v-for="item in task.rows.value" :key="item.id">
          <td class="mono">{{ item.taskNo }}</td><td class="table-name"><RouterLink class="text-button" :to="{ path: '/tasks/' + item.id, query: { from: route.fullPath } }">{{ item.name }}</RouterLink></td>
          <td class="table-name">{{ item.packageName || '—' }}</td><td class="table-summary">{{ item.ownerNames || '—' }}</td>
          <td><BusinessStatus :status="item.status" :labels="taskStatuses" /></td><td class="table-date">{{ item.plannedEndDate || '—' }}</td>
        </tr></tbody>
      </table>
    </BusinessResults>
  </div>
  <ModalPanel v-model="packageOpen" :title="editing ? '编辑任务包' : '新建任务包'" :dismissible="!pending">
    <form id="package-form" class="form-grid" @submit.prevent="savePackage">
      <FormField label="任务包名称" wide required :error="fields.name" v-slot="{ id }"><input :id="id" v-model="draft.name" required maxlength="120" /></FormField>
      <FormField label="截止日期" wide :error="fields.dueDate" v-slot="{ id }"><input :id="id" v-model="draft.dueDate" type="date" /></FormField>
      <FormField label="来源说明" wide :error="fields.sourceDescription" v-slot="{ id }"><textarea :id="id" v-model="draft.sourceDescription" rows="2" /></FormField>
      <FormField label="说明" wide :error="fields.description" v-slot="{ id }"><textarea :id="id" v-model="draft.description" rows="3" /></FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="packageOpen = false">取消</button>
      <button class="button primary" form="package-form" :disabled="pending">保存</button>
    </template>
  </ModalPanel>
</template>
<style scoped>
.work-panels { display: grid; gap: 18px; }
</style>
