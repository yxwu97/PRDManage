import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { commentCenterApi, type CollaborationTarget } from '../../api/commentCenter'
import { fileApi, MAX_ATTACHMENT_BYTES, type PrivateFile } from '../../api/file'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import { describeError } from '../../composables/useFormFeedback'
import { documentReturn, targetFrom } from './presentation'

export function useDocumentForm() {
  const route = useRoute()
  const from = documentReturn(route.query)
  const fixed = targetFrom(route.query)
  const target = ref<CollaborationTarget | null>(null)
  const categories = ref<DictionaryItem[]>([])
  const loadError = ref('')
  const loading = ref(true)

  async function load() {
    loading.value = true
    loadError.value = ''
    try {
      const [options, selected] = await Promise.all([
        dictionaryApi.options('DOCUMENT_CATEGORY'),
        fixed ? commentCenterApi.get(fixed.type, fixed.id) : Promise.resolve(undefined),
      ])
      categories.value = options
      if (fixed && !selected) throw new Error('关联对象已失效或无权访问')
      if (selected) target.value = selected
    } catch (error) {
      loadError.value = describeError(error)
    } finally {
      loading.value = false
    }
  }

  onMounted(load)
  return { from, fixed, target, categories, loading, loadError, load }
}

export function validateDocumentFile(file: File) {
  if (file.size > MAX_ATTACHMENT_BYTES) throw new Error('单个文件最多 50 MiB')
  if (file.size === 0) throw new Error('不能上传空文件')
}

export function uploadDocument(file: File): Promise<PrivateFile> {
  validateDocumentFile(file)
  return fileApi.upload(file, 'DOCUMENT_VERSION')
}

export function documentDescription(value: string) {
  const description = value.trim()
  if (new TextEncoder().encode(description).length > 65_535) throw new Error('版本说明最多 65535 字节')
  return description || undefined
}
