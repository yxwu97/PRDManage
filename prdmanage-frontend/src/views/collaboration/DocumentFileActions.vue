<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { documentApi, type DocumentVersion } from '../../api/document'
import ModalPanel from '../../components/common/ModalPanel.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { downloadBlob } from '../../utils/blob'
import { imagePreviewable } from './presentation'

const props = defineProps<{ documentId: string; version: DocumentVersion }>()
const shown = ref(false)
const loading = ref(false)
const image = ref('')
const previewError = ref('')
let active: AbortController | undefined
const { pending, failure, submit } = useFormFeedback()

function clearImage() {
  active?.abort()
  if (image.value) URL.revokeObjectURL(image.value)
  image.value = ''
}
watch(shown, value => { if (!value) clearImage() })
onBeforeUnmount(clearImage)

async function preview() {
  clearImage()
  const request = new AbortController()
  active = request
  shown.value = true
  loading.value = true
  previewError.value = ''
  try {
    const blob = await documentApi.preview(props.documentId, props.version.id, request.signal)
    if (!request.signal.aborted) image.value = URL.createObjectURL(blob)
  } catch (error) {
    if (!request.signal.aborted) previewError.value = describeError(error)
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}

function download() {
  return submit(async () => downloadBlob(await documentApi.download(props.documentId, props.version.id), props.version.originalName))
}
</script>
<template>
  <button v-if="imagePreviewable(version.mediaType)" class="text-button" type="button" @click="preview">预览</button>
  <button class="text-button" type="button" :disabled="pending" @click="download">下载</button>
  <span v-if="failure" class="inline-error" role="alert">{{ failure }}</span>
  <ModalPanel v-if="shown" v-model="shown" :title="version.originalName">
    <LoadFeedback :loading="loading" :failure="previewError" @retry="preview">
      <img v-if="image" class="attachment-preview" :src="image" :alt="version.originalName" />
    </LoadFeedback>
  </ModalPanel>
</template>
