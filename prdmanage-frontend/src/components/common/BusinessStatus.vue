<script setup lang="ts">
import { computed } from 'vue'
const props = defineProps<{ status: string; labels: Record<string, string>; archived?: boolean }>()
const tone = computed(() => {
  if (props.archived) return 'DISABLED'
  if (['COMPLETED', 'CLOSED', 'RESOLVED'].includes(props.status)) return 'ACTIVE'
  if (['NOT_STARTED', 'UNASSIGNED', 'ON_HOLD'].includes(props.status)) return 'PENDING'
  return props.status
})
</script>
<template>
  <span class="status-label" :class="{ running: status === 'IN_PROGRESS' && !archived }" :data-status="tone">
    {{ archived ? '已归档' : labels[status] ?? status }}
  </span>
</template>
<style scoped>
.running { color: var(--accent); }
</style>
