<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { roleNames } from '../../api/monthlyReview'
import { roleApi, SYSTEM_ADMIN_ROLE, type RoleOption } from '../../api/role'
import { departmentApi, userApi, type Department, type User } from '../../api/system'
import BusinessResults from '../../components/common/BusinessResults.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import StatusLabel from '../../components/common/StatusLabel.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import RoleChoices from './role/RoleChoices.vue'
import RoleNames from './role/RoleNames.vue'
import { roleChoices } from './systemResource'

const props = defineProps<{ department: Department }>()
const emit = defineEmits<{ updated: [Department] }>()
const session = useSessionStore()
const available = ref<RoleOption[]>([])
const selected = ref(props.department.roles.map(role => role.id))
const departmentChoices = computed(() => roleChoices(
  available.value.filter(role => role.roleCode !== SYSTEM_ADMIN_ROLE), props.department.roles,
))
const { state, changeSize } = useListState('department-users:' + props.department.id, {})
const { rows, loading, failure, total, load } = useBusinessList(state, ref({}), params => departmentApi.users(props.department.id, params))
const roleLoading = ref(true)
const roleFailure = ref('')
const { notify } = useNotice()
const { pending, failure: departmentFailure, fields, submit } = useFormFeedback()
const member = ref<User>()
const memberRoleIds = ref<string[]>([])
const memberChoices = computed(() => roleChoices(available.value, member.value?.directRoles ?? []))
const memberFeedback = useFormFeedback()

async function loadOptions() {
  roleLoading.value = true
  roleFailure.value = ''
  try {
    available.value = (await roleApi.options()).filter(role => !Object.hasOwn(roleNames, role.roleCode))
  } catch (error) {
    roleFailure.value = describeError(error)
  } finally {
    roleLoading.value = false
  }
}
onMounted(loadOptions)

function saveDepartment() {
  return submit(async () => {
    const data = await departmentApi.updateRoles(props.department.id, props.department.version, selected.value)
    selected.value = data.roles.map(role => role.id)
    emit('updated', data)
    notify('部门角色已保存')
    member.value = undefined
    await load()
  })
}

function editMember(user: User) {
  member.value = user
  memberRoleIds.value = user.directRoles.map(role => role.id)
  memberFeedback.failure.value = ''
  memberFeedback.fields.value = {}
}

function saveMember() {
  return memberFeedback.submit(async () => {
    if (!member.value) return
    const user = await userApi.updateRoles(member.value.id, member.value.version, memberRoleIds.value)
    member.value = undefined
    notify('成员角色已保存')
    if (session.user?.id === user.id) await session.verify(true).catch(() => undefined)
    if (session.user) await load()
  })
}
</script>
<template>
  <div class="department-authorization">
    <LoadFeedback :loading="roleLoading" :failure="roleFailure" @retry="loadOptions">
      <form class="surface edit-surface" @submit.prevent="saveDepartment">
        <h2>部门角色维护</h2>
        <RoleChoices v-model="selected" label="已分配角色" :roles="departmentChoices" :disabled="pending" :error="fields.roleIds" />
        <p v-if="departmentFailure" class="inline-error" role="alert">{{ departmentFailure }}</p>
        <footer class="form-actions"><button class="button primary" type="submit" :disabled="pending">保存部门角色</button></footer>
      </form>
    </LoadFeedback>
    <BusinessResults title="本部门人员角色列表" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
      :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
      <table class="department-members">
        <thead><tr><th scope="col" class="table-name">姓名</th><th scope="col">登录账号</th><th scope="col">账号状态</th>
          <th scope="col" class="table-summary">直接角色</th><th scope="col" class="table-summary">继承角色</th><th scope="col">操作</th></tr></thead>
        <tbody>
          <template v-for="user in rows" :key="user.id">
            <tr>
              <td class="table-name"><RouterLink class="text-button" :to="'/system/users/' + user.id">{{ user.displayName }}</RouterLink></td>
              <td class="mono">{{ user.userNo }}</td><td><StatusLabel :status="user.status" /></td>
              <td class="table-summary"><RoleNames :direct="user.directRoles" /></td>
              <td class="table-summary"><RoleNames :direct="[]" :inherited="user.inheritedRoles" /></td>
              <td><button class="text-button member-action" type="button" :disabled="roleLoading || !!roleFailure || memberFeedback.pending.value"
                @click="editMember(user)">维护直接角色</button></td>
            </tr>
            <tr v-if="member?.id === user.id">
              <td colspan="6">
                <form @submit.prevent="saveMember">
                  <RoleChoices v-model="memberRoleIds" label="直接角色" :roles="memberChoices"
                    :disabled="memberFeedback.pending.value" :error="memberFeedback.fields.value.roleIds" />
                  <p v-if="memberFeedback.failure.value" class="inline-error" role="alert">{{ memberFeedback.failure.value }}</p>
                  <footer class="form-actions">
                    <button class="button" type="button" :disabled="memberFeedback.pending.value" @click="member = undefined">取消</button>
                    <button class="button primary" type="submit" :disabled="memberFeedback.pending.value">保存成员角色</button>
                  </footer>
                </form>
              </td>
            </tr>
          </template>
        </tbody>
      </table>
    </BusinessResults>
  </div>
</template>
<style scoped>
.department-authorization { margin-top: 16px; }
.department-authorization .table-surface { margin-top: 16px; }
.department-members .table-name { width: 150px; min-width: 95px; max-width: 150px; }
.member-action { white-space: nowrap; }
</style>
