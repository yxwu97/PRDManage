<script setup lang="ts">
import { statusLabels } from '../../utils/format'
defineProps<{ status: string }>()
</script>
<template>
  <span class="status-label" :data-status="status">{{ statusLabels[status] ?? status }}</span>
</template>
