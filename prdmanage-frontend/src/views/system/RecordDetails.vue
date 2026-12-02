<script setup lang="ts">
import { computed } from 'vue'
import { profiles, recordValue, type Choice, type Kind, type SystemRecord } from './systemResource'
import RoleNames from './role/RoleNames.vue'

const props = defineProps<{
  record: SystemRecord; kind: Kind; departments?: Choice[]; leaders?: Choice[]
}>()
const rows = computed(() => [...profiles[props.kind].columns, ...profiles[props.kind].detail])
function value(key: string) {
  const raw = recordValue(props.record, key)
  if (key === 'parentId') return props.departments?.find(item => item.value === raw)?.label ?? raw
  if (key === 'leaderId') return props.leaders?.find(item => item.value === raw)?.label ?? raw
  return raw
}
</script>
<template>
  <dl class="record-details">
    <template v-for="row in rows" :key="row.key">
      <dt>{{ row.label }}</dt>
      <dd v-if="row.key === 'directRoles' && 'directRoles' in record"><RoleNames :direct="record.directRoles" :inherited="record.inheritedRoles" /></dd>
      <dd v-else-if="row.key === 'roles' && 'roles' in record"><RoleNames :direct="record.roles" /></dd>
      <dd v-else>{{ value(row.key) }}</dd>
    </template>
  </dl>
</template>
