<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { roleApi, SYSTEM_ADMIN_ROLE, type Role } from '../../../api/role'
import FormField from '../../../components/common/FormField.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../../composables/useFormFeedback'
import { useNotice } from '../../../composables/useNotice'
import { authorizationBackLabel, authorizationReturn, rolesPath } from '../accessNavigation'

const route = useRoute()
const router = useRouter()
const id = typeof route.params.id === 'string' ? route.params.id : ''
const back = authorizationReturn(route.query.from, rolesPath)
const original = ref<Role>()
const values = reactive({ name: '', roleCode: '', description: '', sortOrder: '0' })
const loading = ref(!!id)
const loadError = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  if (!id) return
  loading.value = true
  loadError.value = ''
  try {
    const role = await roleApi.get(id)
    original.value = role
    Object.assign(values, { name: role.name, roleCode: role.roleCode, description: role.description ?? '',
      sortOrder: String(role.sortOrder) })
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function save() {
  return submit(async () => {
    if (original.value?.roleCode === SYSTEM_ADMIN_ROLE) return
    const sortOrder = Number(values.sortOrder || '0')
    if (!Number.isInteger(sortOrder) || sortOrder < -2147483648 || sortOrder > 2147483647) {
      fields.value.sortOrder = '请输入有效的整数序号'
      return
    }
    const data = { name: values.name.trim(), roleCode: values.roleCode.trim(),
      description: values.description, sortOrder, version: original.value?.version }
    if (!data.name || !data.roleCode) {
      if (!data.name) fields.value.name = '请输入角色名称'
      if (!data.roleCode) fields.value.roleCode = '请输入角色编号'
      return
    }
    if (id) await roleApi.update(id, data)
    else await roleApi.create(data)
    notify(id ? '角色修改已保存' : '角色已创建')
    await router.push(back)
  })
}
</script>
<template>
  <RouterLink class="back-link" :to="back">‹ {{ authorizationBackLabel(back) }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <p v-if="original?.roleCode === SYSTEM_ADMIN_ROLE" class="muted">系统管理员角色为只读。</p>
    <form v-else class="surface edit-surface" @submit.prevent="save">
      <h2>基本信息</h2>
      <div class="form-grid">
        <FormField v-slot="{ id: fieldId, descriptionId }" label="角色名称" required :error="fields.name">
          <input :id="fieldId" v-model="values.name" :aria-describedby="descriptionId" maxlength="120" required />
        </FormField>
        <FormField v-slot="{ id: fieldId, descriptionId }" label="角色编号" required :error="fields.roleCode">
          <input :id="fieldId" v-model="values.roleCode" :aria-describedby="descriptionId" maxlength="64"
            :readonly="original?.roleSource === 'BUILTIN'" required />
        </FormField>
        <FormField v-slot="{ id: fieldId, descriptionId }" label="显示序号" :error="fields.sortOrder">
          <input :id="fieldId" v-model="values.sortOrder" :aria-describedby="descriptionId" inputmode="numeric" pattern="-?[0-9]{1,10}" />
        </FormField>
        <FormField v-slot="{ id: fieldId, descriptionId }" label="角色描述" wide :error="fields.description">
          <textarea :id="fieldId" v-model="values.description" :aria-describedby="descriptionId" maxlength="4000" rows="4" />
        </FormField>
      </div>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <footer class="form-actions">
        <RouterLink class="button" :to="back">取消</RouterLink>
        <button class="button primary" type="submit" :disabled="pending">{{ pending ? '保存中…' : '保存' }}</button>
      </footer>
    </form>
  </LoadFeedback>
</template>
