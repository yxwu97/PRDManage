<script setup lang="ts">
import type { PredecessorRef } from '../../api/rd'

defineProps<{ items: PredecessorRef[] }>()
</script>

<template>
  {{ items.map(item => `#${item.sortOrder} ${item.name}`).join('、') || '—' }}
</template>
