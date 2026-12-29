<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { roleApi, type RoleOption } from '../../api/role'
import { userApi, type User, type UserAuthorization } from '../../api/system'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import PermissionTable from './permission/PermissionTable.vue'
import ReviewMembers from './role/ReviewMembers.vue'
import RoleChoices from './role/RoleChoices.vue'
import RoleNames from './role/RoleNames.vue'
import { roleChoices } from './systemResource'

const props = defineProps<{ user: User }>()
const emit = defineEmits<{ updated: [User] }>()
const route = useRoute()
const session = useSessionStore()
const authorization = ref<UserAuthorization>()
const available = ref<RoleOption[]>([])
const selected = ref<string[]>([])
const choices = computed(() => roleChoices(available.value, authorization.value?.directRoles ?? []))
const loading = ref(true)
const loadError = ref('')
const { notify } = useNotice()
const { pending, failure, fields, submit } = useFormFeedback()

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const [roleOptions, result] = await Promise.all([roleApi.options(), userApi.authorization(props.user.id)])
    available.value = roleOptions
    authorization.value = result
    selected.value = result.directRoles.map(role => role.id)
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function save() {
  return submit(async () => {
    if (!authorization.value) return
    const user = await userApi.updateRoles(props.user.id, authorization.value.version, selected.value)
    emit('updated', user)
    const changesCurrentUser = session.user?.id === user.id
    notify('用户角色已保存')
    if (changesCurrentUser) await session.verify(true).catch(() => undefined)
    if (session.user) await load()
  })
}
</script>
<template>
  <div class="user-authorization">
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form v-if="authorization" class="surface edit-surface" @submit.prevent="save">
        <h2>角色维护</h2>
        <RoleChoices v-model="selected" label="直接角色" :roles="choices" :error="fields.roleIds" :disabled="pending" />
        <dl class="record-details inherited-roles">
          <dt>继承角色</dt><dd><RoleNames :direct="[]" :inherited="authorization.inheritedRoles" /></dd>
        </dl>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <footer class="form-actions"><button class="button primary" type="submit" :disabled="pending">保存用户角色</button></footer>
      </form>
      <ReviewMembers v-if="authorization && session.user?.systemAdmin && session.user.monthlyReviewEnabled"
        :key="user.id" :user-id="user.id" :person-name="user.displayName" />
      <section v-if="authorization" class="surface table-surface">
        <header class="table-heading"><h2>有效权限及角色权限维护</h2></header>
        <div class="table-scroll"><PermissionTable :rows="authorization.effectivePermissions" :from="route.fullPath" effective /></div>
      </section>
    </LoadFeedback>
  </div>
</template>
<style scoped>
.user-authorization { margin-top: 16px; }
.user-authorization .table-surface { margin-top: 16px; }
.inherited-roles { margin-top: 14px; }
</style>
