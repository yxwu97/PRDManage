<script setup lang="ts">
import type { RoleOption } from '../../../api/role'
defineProps<{ direct: RoleOption[]; inherited?: RoleOption[] }>()
</script>
<template>
  <span v-if="direct.length || inherited?.length" class="role-names">
    <span v-for="role in direct" :key="'direct-' + role.id">{{ role.name }}{{ role.status === 'DISABLED' ? '（已停用）' : '' }}</span>
    <span v-for="role in inherited" :key="'inherited-' + role.id">{{ role.name }} <small class="muted">（部门）</small></span>
  </span>
  <span v-else>—</span>
</template>
<style scoped>
.role-names { display: flex; align-items: baseline; flex-wrap: wrap; gap: 4px 10px; overflow-wrap: anywhere; }
.role-names span { max-width: 100%; }
.role-names small { font-size: inherit; }
</style>
