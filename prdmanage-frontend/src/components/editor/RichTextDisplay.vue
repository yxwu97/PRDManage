<script setup lang="ts">
import { ref, watchPostEffect } from 'vue'
import { displayFragment } from './richText'
import { useRichImages } from './useRichImages'
const props = defineProps<{ html: string }>()
const host = ref<HTMLElement>()
const images = useRichImages()
const { failed } = images
watchPostEffect(() => {
  if (!host.value) return
  host.value.replaceChildren(displayFragment(props.html))
  images.refresh(host.value)
})
</script>
<template>
  <div class="rich-display" ref="host"></div>
  <p v-if="failed" class="muted">部分图片无法加载。</p>
</template>
<style scoped>
.rich-display { line-height: 1.65; overflow-wrap: anywhere; }
.rich-display :deep(img) { display: block; max-width: 100%; max-height: 440px; object-fit: contain; margin-block: 8px; }
.rich-display :deep(a) { color: var(--accent); text-decoration: underline; }
.rich-display :deep(pre) { white-space: pre-wrap; }
.rich-display :deep(p + p) { margin-top: 8px; }
</style>
