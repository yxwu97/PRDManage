<script setup lang="ts">
defineProps<{ choices: Record<string, string>; placeholder?: string }>()
const selected = defineModel<string>({ required: true })
</script>
<template>
  <select v-model="selected">
    <option v-if="placeholder" value="">{{ placeholder }}</option>
    <option v-for="(label, value) in choices" :key="value" :value="value">{{ label }}</option>
  </select>
</template>
