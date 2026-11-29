<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import ModalPanel from './ModalPanel.vue'
import { fileApi, MAX_ATTACHMENT_BYTES, type PrivateFile, type UploadPurpose } from '../../api/file'
import { downloadBlob } from '../../utils/blob'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'

const props = defineProps<{ purpose: UploadPurpose; readonly?: boolean }>()
const files = defineModel<PrivateFile[]>({ required: true })
const emit = defineEmits<{ busy: [boolean] }>()
const { pending, failure, submit } = useFormFeedback()
const image = ref('')
const previewName = ref('')
const previewOpen = ref(false)
let previewRequest: AbortController | undefined

function closePreview() {
  previewRequest?.abort()
  previewRequest = undefined
  if (image.value) URL.revokeObjectURL(image.value)
  image.value = ''
}
onBeforeUnmount(closePreview)
watch(pending, value => emit('busy', value))
watch(previewOpen, value => { if (!value) closePreview() })

function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  input.value = ''
  if (!selected) return
  return submit(async () => {
    if (selected.size > MAX_ATTACHMENT_BYTES) throw new Error('单个附件最多 50 MiB')
    files.value = [...files.value, await fileApi.upload(selected, props.purpose)]
  })
}
async function preview(file: PrivateFile) {
  closePreview()
  const current = new AbortController()
  previewRequest = current
  try {
    const blob = await fileApi.preview(file.fileId, current.signal)
    if (current.signal.aborted) return
    image.value = URL.createObjectURL(blob)
    previewName.value = file.originalName
    previewOpen.value = true
  } catch (error) {
    if (!current.signal.aborted) failure.value = describeError(error)
  }
}
function download(file: PrivateFile) {
  return submit(async () => downloadBlob(await fileApi.download(file.fileId), file.originalName))
}
</script>
<template>
  <section>
    <div v-if="!readonly" class="form-field">
      <label class="file-input">上传附件 <input type="file" :disabled="pending" @change="upload" /></label>
      <span class="muted">单个附件最多 50 MiB</span>
    </div>
    <ul v-if="files.length" class="attachment-list">
      <li v-for="file in files" :key="file.fileId">
        <span>{{ file.originalName }}</span>
        <div class="actions">
          <button v-if="['image/png', 'image/jpeg', 'image/webp'].includes(file.mediaType)" type="button"
            class="text-button" @click="preview(file)">预览</button>
          <button v-if="!file.expiresAt" type="button" class="text-button" :disabled="pending" @click="download(file)">下载</button>
          <button v-if="!readonly" type="button" class="text-button danger" :disabled="pending"
            @click="files = files.filter(item => item.fileId !== file.fileId)">移除</button>
        </div>
      </li>
    </ul>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <ModalPanel v-model="previewOpen" :title="previewName">
      <img v-if="image" class="attachment-preview" :src="image" :alt="previewName" />
    </ModalPanel>
  </section>
</template>
