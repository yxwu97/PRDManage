<script setup lang="ts">
import { useId } from 'vue'
defineProps<{ label: string; required?: boolean; error?: string; wide?: boolean; hint?: string }>()
const id = useId()
</script>
<template>
  <div class="form-field" :class="{ wide }">
    <label :for="id">{{ label }}<span v-if="required" class="required" aria-hidden="true">*</span></label>
    <slot :id="id" :description-id="error || hint ? id + '-hint' : undefined" />
    <span v-if="error || hint" :id="id + '-hint'" :class="error ? 'field-error' : 'muted'">{{ error || hint }}</span>
  </div>
</template>
