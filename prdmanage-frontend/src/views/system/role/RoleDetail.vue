<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { roleApi, SYSTEM_ADMIN_ROLE, type Role } from '../../../api/role'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import { describeError } from '../../../composables/useFormFeedback'
import { permissionsPath, rolesPath } from '../accessNavigation'
import RoleRecord from './RoleRecord.vue'

const route = useRoute()
const id = String(route.params.id)
const role = ref<Role>()
const loading = ref(false)
const failure = ref('')

async function load() {
  loading.value = true
  failure.value = ''
  try {
    role.value = await roleApi.get(id)
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>
<template>
  <RouterLink class="back-link" :to="rolesPath">‹ 返回角色管理</RouterLink>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <section v-if="role" class="surface edit-surface">
      <div class="actions page-actions">
        <RouterLink class="button" :to="{ path: permissionsPath, query: { roleId: id, from: route.fullPath } }">
          {{ role.roleCode === SYSTEM_ADMIN_ROLE ? '查看权限' : '配置权限' }}
        </RouterLink>
        <template v-if="role.roleCode !== SYSTEM_ADMIN_ROLE">
          <RouterLink class="button" :to="{ path: rolesPath + '/' + id + '/members', query: { from: route.fullPath } }">分配角色成员</RouterLink>
          <RouterLink class="button primary" :to="{ path: rolesPath + '/' + id + '/edit', query: { from: route.fullPath } }">编辑角色</RouterLink>
        </template>
      </div>
      <h2>基本信息</h2>
      <RoleRecord :role="role" />
    </section>
  </LoadFeedback>
</template>
