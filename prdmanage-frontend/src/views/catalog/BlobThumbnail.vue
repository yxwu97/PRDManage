<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { fileApi } from '../../api/file'

const props = defineProps<{ fileId?: string | null; alt?: string }>()
const url = ref('')
let control: AbortController | undefined
function release() {
  control?.abort()
  if (url.value) URL.revokeObjectURL(url.value)
  url.value = ''
}
watch(() => props.fileId, async id => {
  release()
  if (!id) return
  const current = new AbortController()
  control = current
  try {
    const blob = await fileApi.preview(id, current.signal)
    if (!current.signal.aborted) url.value = URL.createObjectURL(blob)
  } catch {
    // The item remains usable when its thumbnail is unavailable.
  }
}, { immediate: true })
onBeforeUnmount(release)
</script>
<template>
  <img v-if="url" class="catalog-thumbnail" :src="url" :alt="alt ?? '型号图片'" />
  <span v-else class="catalog-thumbnail empty" aria-label="暂无图片">—</span>
</template>
<style scoped>
.catalog-thumbnail { display: inline-grid; place-items: center; width: 46px; height: 36px; object-fit: contain; border: 1px solid var(--border); border-radius: 4px; background: var(--surface); }
.empty { color: var(--muted); }
</style>
