<script setup lang="ts">
defineProps<{ to: string | null; label: string | null }>()
</script>
<template>
  <RouterLink v-if="to" class="text-button" :to="to">{{ label || '查看详情' }}</RouterLink>
  <span v-else>{{ label || '—' }}</span>
</template>
