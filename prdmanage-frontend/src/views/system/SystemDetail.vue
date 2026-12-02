<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { departmentApi, userApi } from '../../api/system'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import RecordDetails from './RecordDetails.vue'
import DepartmentRoleSection from './DepartmentRoleSection.vue'
import UserRoleSection from './UserRoleSection.vue'
import { flattenDepartments } from './departmentOptions'
import { listPath, profiles, systemResource, type Choice, type Kind, type SystemRecord } from './systemResource'

const route = useRoute()
const kind = route.meta.resource as Kind
const id = String(kind === 'items' ? route.params.itemId : route.params.id)
const parentId = kind === 'items' ? String(route.params.id) : ''
const back = listPath(kind, parentId)
const profile = profiles[kind]
const record = ref<SystemRecord>()
const departments = ref<Choice[]>([])
const leaders = ref<Choice[]>([])
const loading = ref(true)
const failure = ref('')
async function load() {
  loading.value = true
  failure.value = ''
  try {
    const item = await systemResource(kind, parentId).get(id)
    if ('leaderId' in item) {
      const tree = await departmentApi.tree()
      departments.value = flattenDepartments(tree).map(option => ({ value: option.id, label: option.label }))
      if (item.leaderId) {
        const leader = await userApi.get(item.leaderId)
        leaders.value = [{ value: leader.id, label: leader.displayName }]
      }
    }
    record.value = item
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<template>
  <RouterLink class="back-link" :to="back">‹ 返回{{ profile.title }}</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <section v-if="record" class="surface edit-surface">
      <div class="actions page-actions">
        <RouterLink class="button primary" :to="back + '/' + id + '/edit'">编辑{{ profile.name }}</RouterLink>
      </div>
      <h2>基本信息</h2>
      <RecordDetails :kind="kind" :record="record" :departments="departments" :leaders="leaders" />
    </section>
    <UserRoleSection v-if="record && 'directRoles' in record" :user="record" @updated="record = $event" />
    <DepartmentRoleSection v-if="record && 'roles' in record" :department="record" @updated="record = $event" />
  </LoadFeedback>
</template>
