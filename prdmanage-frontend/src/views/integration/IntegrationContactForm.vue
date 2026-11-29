<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { integrationApi, type ContactWrite } from '../../api/integration'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { idFrom, returnPath } from '../rd/presentation'

const route = useRoute()
const router = useRouter()
const projectId = route.params.id as string
const id = idFrom(route.params.contactId)
const back = returnPath(route.query.from, '/integration-projects/' + projectId + '?tab=contacts')
const draft = reactive<ContactWrite>({
  name: '', jobTitle: '', departmentName: '', phone: '', email: '', officeAddress: '', description: '',
})
const projectName = ref('')
const archived = ref(false)
const loading = ref(true)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [project, row] = await Promise.all([
      integrationApi.project(projectId), id ? integrationApi.contact(projectId, id) : null,
    ])
    projectName.value = project.name
    archived.value = project.archived
    if (row) Object.assign(draft, {
      name: row.name, jobTitle: row.jobTitle ?? '', departmentName: row.departmentName ?? '',
      phone: row.phone ?? '', email: row.email ?? '', officeAddress: row.officeAddress ?? '',
      description: row.description ?? '', version: row.version,
    })
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}

function save() {
  return submit(async () => {
    await integrationApi.saveContact(projectId, draft, id)
    notify(id ? '联系人已保存' : '联系人已创建')
    await router.push(back)
  })
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="back">← 返回项目联系人</RouterLink>
  <section class="surface integration-form">
    <p v-if="projectName" class="form-context muted">所属项目 {{ projectName }}</p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <p v-if="archived" class="muted">归档项目的联系人仅可查看。</p>
      <form v-else @submit.prevent="save">
        <div class="form-grid">
          <FormField label="姓名" required :error="fields.name" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.name" maxlength="120" required /></FormField>
          <FormField label="职务" :error="fields.jobTitle" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.jobTitle" maxlength="100" /></FormField>
          <FormField label="部门" :error="fields.departmentName" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.departmentName" maxlength="100" /></FormField>
          <FormField label="电话" :error="fields.phone" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.phone" type="tel" maxlength="32" /></FormField>
          <FormField label="邮箱" :error="fields.email" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.email" type="email" maxlength="254" /></FormField>
          <FormField label="办公地址" :error="fields.officeAddress" v-slot="{ id: field }"><input :id="field" v-model.trim="draft.officeAddress" maxlength="255" /></FormField>
          <FormField label="说明" wide :error="fields.description" v-slot="{ id: field }"><textarea :id="field" v-model="draft.description" maxlength="12000" rows="3" /></FormField>
        </div>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="actions form-actions">
          <RouterLink class="button" :to="back">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending">保存联系人</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.integration-form { padding: 22px; }
.form-actions { justify-content: flex-end; margin-top: 18px; }
</style>
