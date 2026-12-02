<script setup lang="ts">
import type { RoleOption } from '../../../api/role'
import type { EntityId } from '../../../utils/decimalString'

defineProps<{ roles: RoleOption[]; label: string; error?: string; disabled?: boolean }>()
const model = defineModel<EntityId[]>({ required: true })
</script>
<template>
  <fieldset class="role-choices" :disabled="disabled">
    <legend>{{ label }}</legend>
    <div v-if="roles.length" class="role-options">
      <label v-for="role in roles" :key="role.id" class="form-check">
        <input v-model="model" type="checkbox" :value="role.id" :disabled="role.status === 'DISABLED' && !model.includes(role.id)" />
        <span>{{ role.name }}{{ role.status === 'DISABLED' ? '（已停用）' : '' }} <small class="mono muted"> {{ role.roleCode }}</small></span>
      </label>
    </div>
    <p v-else class="muted">暂无可分配角色</p>
    <p v-if="error" class="field-error" role="alert">{{ error }}</p>
  </fieldset>
</template>
<style scoped>
.role-choices { margin: 0; padding: 9px 12px; min-width: 0; border: 1px solid var(--border); border-radius: 5px; }
.role-choices legend { font-size: 13px; font-weight: 550; }
.role-options { display: flex; flex-wrap: wrap; gap: 0 18px; max-height: 175px; overflow: auto; }
.role-options span { overflow-wrap: anywhere; }
.role-options small { display: inline-block; }
.role-choices p { margin: 4px 0; }
</style>
