<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { departmentApi, userApi, type UserOption } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useSessionStore } from '../../stores/session'
import { useNotice } from '../../composables/useNotice'
import { isDecimalString } from '../../utils/decimalString'
import { flattenDepartments, type DepartmentOption } from './departmentOptions'
import { fieldValues, listPath, passwordErrors, profiles, saveRecord, systemResource, type Kind, type SystemRecord } from './systemResource'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const kind = route.meta.resource as Kind
const profile = profiles[kind]
const parentId = kind === 'items' ? String(route.params.id) : ''
const id = String((kind === 'items' ? route.params.itemId : route.params.id) ?? '')
const back = listPath(kind, parentId)
const preset = kind === 'departments' && isDecimalString(route.query.parentId) ? route.query.parentId : ''
const values = ref(fieldValues(kind))
const original = ref<SystemRecord>()
const departments = ref<DepartmentOption[]>([])
const seed = ref<UserOption>()
const loading = ref(true)
const loadError = ref('')
const createsUser = kind === 'users' && !id
const initialPassword = ref('')
const confirmation = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

const availableDepartments = computed(() => {
  if (kind === 'users') {
    return departments.value.filter(item =>
      item.node.status === 'ACTIVE' || (original.value && 'departmentId' in original.value && original.value.departmentId === item.id))
  }
  return departments.value.filter(item => item.id !== id && !item.ancestorIds.includes(id))
})

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const options = ['departments', 'users'].includes(kind) ? departmentApi.tree() : Promise.resolve([])
    const record = id ? systemResource(kind, parentId).get(id) : Promise.resolve(undefined)
    const [tree, item] = await Promise.all([options, record])
    departments.value = flattenDepartments(tree)
    original.value = item
    values.value = fieldValues(kind, item)
    if (preset && !id && departments.value.some(item => item.id === preset)) values.value.parentId = preset
    if (item && 'leaderId' in item && item.leaderId) {
      const person = await userApi.get(item.leaderId)
      seed.value = { userId: person.id, userNo: person.userNo, displayName: person.displayName, departmentName: person.departmentName }
    }
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function changePerson(person: string | null) {
  values.value.leaderId = person || ''
}
function save() {
  return submit(async () => {
    const invalid = profile.fields.find(field => field.required && !values.value[field.key]?.trim())
    if (invalid) {
      fields.value[invalid.key] = `请填写${invalid.label}`
      return
    }
    if (profile.fields.some(field => field.type === 'number')) {
      const sortOrder = Number(values.value.sortOrder || '0')
      if (!Number.isInteger(sortOrder) || sortOrder < -2147483648 || sortOrder > 2147483647) {
        fields.value.sortOrder = '请输入有效的整数序号'
        return
      }
    }
    if (createsUser) {
      fields.value = passwordErrors(initialPassword.value, confirmation.value, 'initialPassword')
      if (Object.keys(fields.value).length) return
    }
    const result = await saveRecord(kind, parentId, original.value, values.value, initialPassword.value)
    initialPassword.value = ''
    confirmation.value = ''
    if (result && session.user?.id === result.id) {
      session.user = { id: result.id, displayName: result.displayName, userNo: result.userNo, systemAdmin: result.systemAdmin }
    }
    notify(id ? '修改已保存' : `${profile.name}已创建`)
    await router.push(back)
  })
}
</script>

<template>
  <RouterLink class="back-link" :to="back">‹ 返回{{ profile.title }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <form class="surface edit-surface" @submit.prevent="save">
      <h2>基本信息</h2>
      <div class="form-grid">
        <FormField v-for="field in profile.fields" :key="field.key" v-slot="{ id: controlId, descriptionId }"
          :label="field.label" :required="field.required" :error="fields[field.key]" :wide="field.type === 'textarea'">
          <input v-if="field.key === 'userNo'" :id="controlId" :value="values.userNo" readonly :placeholder="values.systemAdmin === 'true' ? '保存后分配管理员账号' : '保存后按姓名全拼分配'" />
          <select v-else-if="field.type === 'status'" :id="controlId" v-model="values[field.key]" :aria-describedby="descriptionId">
            <option value="ACTIVE">启用</option><option value="DISABLED">停用</option>
          </select>
          <select v-else-if="field.type === 'parent' || field.type === 'department'" :id="controlId" v-model="values[field.key]"
            :required="field.required" :aria-describedby="descriptionId">
            <option value="">{{ field.type === 'parent' ? '顶级部门' : '请选择部门' }}</option>
            <option v-for="department in availableDepartments" :key="department.id" :value="department.id">{{ department.label }} · {{ department.node.deptNo }}</option>
          </select>
          <PersonSelect v-else-if="field.type === 'person'" :id="controlId" :seed="seed" :description-id="descriptionId"
            :model-value="values[field.key] || null" @update:model-value="changePerson" />
          <textarea v-else-if="field.type === 'textarea'" :id="controlId" v-model="values[field.key]" rows="4"
            :maxlength="field.length" :aria-describedby="descriptionId" />
          <div v-else-if="field.type === 'boolean'" class="form-check">
            <input :id="controlId" v-model="values[field.key]" type="checkbox" true-value="true" false-value="false"
              :aria-describedby="descriptionId" />
            <span class="muted">可管理部门、用户、字典和文件清理</span>
          </div>
          <input v-else :id="controlId" v-model="values[field.key]" :type="field.type === 'email' ? 'email' : 'text'"
            :inputmode="field.type === 'number' ? 'numeric' : undefined"
            :pattern="field.type === 'number' ? '-?[0-9]{1,10}' : undefined"
            :maxlength="field.length" :required="field.required" :aria-describedby="descriptionId" />
        </FormField>
        <template v-if="createsUser">
          <FormField v-slot="{ id: controlId, descriptionId }" label="初始密码" :error="fields.initialPassword" required>
            <input :id="controlId" v-model="initialPassword" type="password" autocomplete="new-password" maxlength="72"
              required :aria-describedby="descriptionId" />
          </FormField>
          <FormField v-slot="{ id: controlId, descriptionId }" label="确认初始密码" :error="fields.confirmation" required>
            <input :id="controlId" v-model="confirmation" type="password" autocomplete="new-password" maxlength="72"
              required :aria-describedby="descriptionId" />
          </FormField>
        </template>
      </div>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <footer class="form-actions">
        <RouterLink class="button" :to="back">取消</RouterLink>
        <button class="button primary" type="submit" :disabled="pending">{{ pending ? '保存中…' : '保存' }}</button>
      </footer>
    </form>
  </LoadFeedback>
</template>
