<script setup lang="ts">
import { computed, ref, watch, watchPostEffect } from 'vue'
import { fileApi, MAX_ATTACHMENT_BYTES, type UploadPurpose } from '../../api/file'
import { describeError } from '../../composables/useFormFeedback'
import { displayFragment, richImageIds, serializeRichText } from './richText'
import { useRichImages } from './useRichImages'

const props = defineProps<{ id?: string; label: string; purpose: Extract<UploadPurpose,
  'ISSUE_PROBLEM_IMAGE' | 'ISSUE_SOLUTION_IMAGE' | 'PRESALES_REQUIREMENT_IMAGE' | 'PRESALES_SOLUTION_IMAGE' | 'PRESALES_REPORT_IMAGE'> }>()
const html = defineModel<string>({ required: true })
const emit = defineEmits<{ busy: [boolean] }>()
const host = ref<HTMLElement>()
const pending = ref(false)
const failure = ref('')
const imageIds = computed(() => richImageIds(html.value))
const images = useRichImages()
const { failed } = images
let lastEmitted: string | undefined

watch(pending, value => emit('busy', value))
watchPostEffect(() => {
  const content = html.value
  if (host.value && content !== lastEmitted) {
    host.value.replaceChildren(displayFragment(content))
    images.refresh(host.value)
    lastEmitted = content
  }
})
function change() {
  if (!host.value) return
  const value = serializeRichText(host.value)
  lastEmitted = value
  html.value = value
  images.refresh(host.value)
}
function format(command: string) {
  host.value?.focus()
  document.execCommand(command)
  change()
}
function removeImage(id: string) {
  for (const image of host.value?.querySelectorAll<HTMLImageElement>('img[data-file-id]') ?? []) {
    if (image.dataset.fileId === id) image.remove()
  }
  change()
}
async function upload(files: File[]) {
  if (pending.value || !files.length) return
  pending.value = true
  failure.value = ''
  try {
    for (const file of files) {
      if (file.size > MAX_ATTACHMENT_BYTES) throw new Error('单张图片最多 50 MiB')
      const saved = await fileApi.upload(file, props.purpose)
      if (!host.value) return
      const img = document.createElement('img')
      img.dataset.fileId = saved.fileId
      img.alt = saved.originalName
      host.value.append(img)
      change()
    }
  } catch (error) {
    failure.value = describeError(error)
  } finally {
    pending.value = false
  }
}
function select(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  void upload(files)
}
function paste(event: ClipboardEvent) {
  const clipboard = event.clipboardData
  if (!clipboard) return
  event.preventDefault()
  const images = Array.from(clipboard.files).filter(file => /^image\/(png|jpeg|webp)$/.test(file.type))
  const text = clipboard.getData('text/plain')
  if (text) {
    document.execCommand('insertText', false, text)
    change()
  }
  if (images.length) void upload(images)
}
</script>
<template>
  <div class="editor">
    <div class="actions editor-toolbar" aria-label="富文本工具栏">
      <button class="button" type="button" @mousedown.prevent @click="format('bold')">加粗</button>
      <button class="button" type="button" @mousedown.prevent @click="format('italic')">斜体</button>
      <button class="button" type="button" @mousedown.prevent @click="format('insertUnorderedList')">项目列表</button>
      <label class="editor-image">上传图片 <input type="file" accept="image/png,image/jpeg,image/webp" multiple :disabled="pending" @change="select" /></label>
    </div>
    <div :id="id" role="textbox" :aria-label="label" aria-multiline="true" ref="host" class="editor-content"
      contenteditable="true" @input="change" @paste="paste" @dragover.prevent @drop.prevent />
  </div>
  <div v-if="imageIds.length" class="actions image-actions">
    <button v-for="(fileId, index) in imageIds" :key="fileId" class="text-button danger" type="button" @click="removeImage(fileId)">移除图片 {{ index + 1 }}</button>
  </div>
  <p v-if="pending" class="muted" role="status">图片上传中…</p>
  <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
  <p v-else-if="failed" class="muted">部分图片无法预览。</p>
</template>
<style scoped>
.editor { border: 1px solid var(--border); border-radius: 5px; }
.editor-toolbar { padding: 7px; background: var(--subtle); border-bottom: 1px solid var(--border); }
.editor-toolbar button { min-height: 28px; }
.editor-image { display: flex; align-items: center; gap: 6px; }
.editor-image input { min-height: 28px; max-width: 190px; padding: 3px; }
.editor-content { padding: 11px; min-height: 140px; line-height: 1.6; font-weight: 400; overflow-wrap: anywhere; }
.editor-content :deep(img) { display: block; max-width: 100%; max-height: 280px; object-fit: contain; margin-block: 6px; }
.image-actions { font-size: 12px; }
</style>
