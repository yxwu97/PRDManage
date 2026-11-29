<script setup lang="ts">
import { onMounted, useId, useTemplateRef, watch } from 'vue'

const props = withDefaults(defineProps<{ title: string; drawer?: boolean; dismissible?: boolean }>(), {
  dismissible: true,
})
const open = defineModel<boolean>({ required: true })
const dialog = useTemplateRef('dialog')
const id = useId()

function synchronize() {
  if (open.value && !dialog.value?.open) dialog.value?.showModal()
  if (!open.value && dialog.value?.open) dialog.value.close()
}
onMounted(synchronize)
watch(open, synchronize, { flush: 'post' })
</script>

<template>
  <dialog ref="dialog" class="dialog-panel" :class="{ drawer: props.drawer }" :aria-labelledby="id"
    @close="open = false" @cancel="event => { if (dismissible === false) event.preventDefault() }"
    @click.self="dismissible !== false && (open = false)">
    <section class="dialog-content">
      <header class="panel-heading">
        <h2 :id="id">{{ title }}</h2>
        <button v-if="dismissible !== false" class="button icon-button" type="button" aria-label="关闭" @click="open = false">×</button>
      </header>
      <div class="dialog-body"><slot /></div>
      <footer v-if="$slots.footer" class="dialog-footer"><slot name="footer" /></footer>
    </section>
  </dialog>
</template>
