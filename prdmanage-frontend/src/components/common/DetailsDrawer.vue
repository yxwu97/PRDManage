<script setup lang="ts">
import ModalPanel from './ModalPanel.vue'
defineProps<{ title: string }>()
const open = defineModel<boolean>({ required: true })
</script>
<template>
  <ModalPanel v-model="open" :title="title" drawer>
    <slot />
    <template v-if="$slots.footer" #footer><slot name="footer" /></template>
  </ModalPanel>
</template>
