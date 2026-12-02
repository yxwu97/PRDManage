<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { actionLabels, permissionApi, scopeLabels, type Action, type DataScope, type PermissionModule, type PermissionRow } from '../../../api/permission'
import { SYSTEM_ADMIN_ROLE } from '../../../api/role'
import FormField from '../../../components/common/FormField.vue'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../../composables/useFormFeedback'
import { useNotice } from '../../../composables/useNotice'
import { authorizationBackLabel, authorizationReturn, permissionsPath } from '../accessNavigation'

const route = useRoute()
const router = useRouter()
const roleId = String(route.params.roleId)
const moduleCode = String(route.params.moduleCode)
const back = authorizationReturn(route.query.from, permissionsPath)
const record = ref<PermissionRow>()
const module = ref<PermissionModule>()
const menuVisible = ref(false)
const actions = ref<Action[]>([])
const dataScope = ref<DataScope | ''>('')
const loading = ref(false)
const loadError = ref('')
const readonly = computed(() => record.value?.roleCode === SYSTEM_ADMIN_ROLE)
const scopeRequired = computed(() => actions.value.includes('VIEW') &&
  !!module.value?.scopes.some(code => code !== 'NOT_APPLICABLE'))
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [row, catalog] = await Promise.all([permissionApi.get(roleId, moduleCode), permissionApi.catalog()])
    module.value = catalog.find(entry => entry.code === moduleCode)
    record.value = row
    menuVisible.value = row.menuVisible
    actions.value = row.actions
    dataScope.value = row.scopeCode === 'NOT_APPLICABLE' ? '' : row.scopeCode
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function save() {
  return submit(async () => {
    if (readonly.value) return
    if (scopeRequired.value && !dataScope.value) {
      fields.value.scopeCode = '请选择数据范围'
      return
    }
    await permissionApi.save(roleId, moduleCode, { menuVisible: menuVisible.value, actions: actions.value,
      scopeCode: scopeRequired.value && dataScope.value ? dataScope.value : 'NOT_APPLICABLE' })
    notify('权限已保存')
    await router.push(back)
  })
}
</script>
<template>
  <RouterLink class="back-link" :to="back">‹ {{ authorizationBackLabel(back) }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
    <form v-if="record && module" class="surface edit-surface" @submit.prevent="save">
      <h2>{{ readonly ? '查看授权' : '授权设置' }}</h2>
      <p class="module-caption">{{ record.roleName }} · <span class="mono">{{ record.roleCode }}</span> / {{ record.moduleLabel }}</p>
      <div class="form-grid">
        <fieldset class="permission-options wide" :disabled="readonly || pending">
          <legend>菜单与操作权限</legend>
          <label v-if="module.menuSupported" class="form-check"><input v-model="menuVisible" type="checkbox" />显示菜单</label>
          <label v-for="key in module.actions" :key="key" class="form-check">
            <input v-model="actions" type="checkbox" :value="key" />{{ actionLabels[key] }}
          </label>
        </fieldset>
        <FormField v-if="scopeRequired" v-slot="{ id, descriptionId }" label="数据范围" required :error="fields.scopeCode">
          <select :id="id" v-model="dataScope" :aria-describedby="descriptionId" :disabled="readonly || pending" required>
            <option value="" disabled>请选择数据范围</option>
            <option v-for="code in module.scopes" :key="code" :value="code">{{ scopeLabels[code] }}</option>
          </select>
        </FormField>
        <div v-else class="form-field"><span>数据范围</span><span class="muted">不适用</span></div>
      </div>
      <p class="muted scope-hint">{{ readonly ? '系统管理员权限为只读。' : '数据范围约束查看与导出。' }}</p>
      <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
      <footer class="form-actions">
        <RouterLink class="button" :to="back">{{ readonly ? '返回' : '取消' }}</RouterLink>
        <button v-if="!readonly" class="button primary" type="submit" :disabled="pending">保存权限</button>
      </footer>
    </form>
  </LoadFeedback>
</template>
<style scoped>
.module-caption { margin-bottom: 15px; overflow-wrap: anywhere; }
.permission-options { display: flex; flex-wrap: wrap; gap: 0 16px; border: 1px solid var(--border); padding: 8px 12px; }
.scope-hint { margin: 14px 0 0; }
</style>
