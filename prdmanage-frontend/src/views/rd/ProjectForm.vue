<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { allPages, projectApi, type Project, type ProjectWrite } from '../../api/rd'
import FormField from '../../components/common/FormField.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { developmentTypes, idFrom, projectSizes, projectTypes, returnPath } from './presentation'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string | undefined
const from = returnPath(route.query.from, '/rd-projects')
const back = id ? { path: '/rd-projects/' + id, query: { from } } : from
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const loading = ref(false)
const loadError = ref('')
const project = ref<Project>()
const parents = ref<Project[]>([])
const draft = reactive<ProjectWrite>({
  name: '', projectNo: '', projectType: 'SOFTWARE', developmentType: 'ITERATION', projectSize: 'SMALL',
  parentId: idFrom(route.query.parentId) ?? null, managerId: null, plannedEndDate: null, description: '',
})
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    if (id) {
      const current = await projectApi.get(id)
      project.value = current
      Object.assign(draft, {
        name: current.name, projectNo: current.projectNo, projectType: current.projectType, developmentType: current.developmentType,
        projectSize: current.projectSize, managerId: current.managerId, plannedEndDate: current.plannedEndDate,
        description: current.description, version: current.version,
      })
    } else {
      parents.value = (await allPages(params => projectApi.list(params))).filter(item => item.status !== 'CLOSED')
    }
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
function save() {
  return submit(async () => {
    const data = { ...draft, name: draft.name.trim(), projectNo: draft.projectNo.trim(), plannedEndDate: draft.plannedEndDate || null }
    if (id) delete data.parentId
    const result = id ? await projectApi.update(id, data) : await projectApi.create(data)
    notify(id ? '修改已保存' : '研发项目已创建')
    await router.push({ path: '/rd-projects/' + result.id, query: { from } })
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← {{ id ? '返回项目详情' : '返回研发项目清单' }}</RouterLink>
  <section class="surface edit-surface">
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <p v-if="project?.status === 'CLOSED' && !project.archived" class="form-context">保存资料后项目仍为已完成。如需继续录入任务，请在项目详情选择“恢复开发”。</p>
      <p v-if="project?.archived">已归档项目仅可查看。</p>
      <form v-else @submit.prevent="save">
        <h2>基本信息</h2>
        <div class="form-grid">
          <FormField label="项目名称" required :error="fields.name" v-slot="{ id: field }"><input :id="field" v-model="draft.name" maxlength="120" required /></FormField>
          <FormField label="项目编号" required :error="fields.projectNo" v-slot="{ id: field }"><input :id="field" v-model="draft.projectNo" maxlength="64" :readonly="!!id" required /></FormField>
          <FormField label="项目类型" required :error="fields.projectType" v-slot="{ id: field }">
            <select :id="field" v-model="draft.projectType"><option v-for="(label, code) in projectTypes" :key="code" :value="code">{{ label }}</option></select>
          </FormField>
          <FormField label="需求类型" required :error="fields.developmentType" v-slot="{ id: field }">
            <select :id="field" v-model="draft.developmentType"><option v-for="(label, code) in developmentTypes" :key="code" :value="code">{{ label }}</option></select>
          </FormField>
          <FormField label="项目规模" required :error="fields.projectSize" v-slot="{ id: field }">
            <select :id="field" v-model="draft.projectSize"><option v-for="(label, code) in projectSizes" :key="code" :value="code">{{ label }}</option></select>
          </FormField>
          <FormField v-if="!id" label="上级项目" :error="fields.parentId" v-slot="{ id: field }">
            <select :id="field" v-model="draft.parentId"><option :value="null">顶层项目</option><option v-for="parent in parents" :key="parent.id" :value="parent.id">{{ parent.name }} · {{ parent.projectNo }}</option></select>
          </FormField>
          <FormField label="项目负责人" :error="fields.managerId" v-slot="{ id: field }">
            <PersonSelect :id="field" :model-value="draft.managerId ?? null" @update:model-value="draft.managerId = $event" :seed="project?.managerId && project.managerName ? { userId: project.managerId, displayName: project.managerName, userNo: '', departmentName: '' } : undefined" />
          </FormField>
          <FormField label="预计完成日期" :error="fields.plannedEndDate" v-slot="{ id: field }"><input :id="field" v-model="draft.plannedEndDate" type="date" /></FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" rows="5" /></FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="form-actions"><RouterLink class="button" :to="back">取消</RouterLink><button class="button primary" :disabled="pending">{{ id ? '保存修改' : '创建' }}</button></div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
h2 { margin-bottom: 16px; }
</style>
