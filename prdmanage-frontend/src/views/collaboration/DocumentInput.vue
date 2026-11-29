<script setup lang="ts">
defineProps<{ id: string; multiple?: boolean; disabled?: boolean }>()
const emit = defineEmits<{ files: [File[]] }>()
function change(event: Event) {
  const input = event.target as HTMLInputElement
  if (input.files?.length) emit('files', Array.from(input.files))
  input.value = ''
}
</script>
<template>
  <div class="document-input" @dragover.prevent @drop.prevent="!disabled && emit('files', Array.from($event.dataTransfer?.files ?? []))">
    <input :id="id" type="file" :multiple="multiple" :disabled="disabled" @change="change" />
    <span class="muted">也可拖入文件。单个文件最多 50 MiB。</span>
  </div>
</template>
<style scoped>
.document-input { display: grid; gap: 6px; border: 1px dashed var(--border); border-radius: 6px; padding: 11px; }
</style>
