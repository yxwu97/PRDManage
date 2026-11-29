<script setup lang="ts">
defineProps<{ title: string; number: string }>()
</script>

<template>
  <header class="record-heading">
    <div>
      <h2>{{ title }}</h2>
      <p class="muted mono">{{ number }}</p>
    </div>
    <div v-if="$slots.actions" class="actions"><slot name="actions" /></div>
  </header>
</template>

<style scoped>
.record-heading { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; margin-bottom: 16px; }
.record-heading h2 { overflow-wrap: anywhere; }
.record-heading p { margin-top: 4px; font-size: 13px; }
.record-heading > .actions { margin-inline-start: auto; justify-content: flex-end; }
</style>
