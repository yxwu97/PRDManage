import { ref } from 'vue'
import { ApiError } from '../utils/http'

export function describeError(error: unknown) {
  if (!(error instanceof Error)) return '操作失败，请重试'
  if (error instanceof ApiError && error.status === 429 && error.retryAfter) {
    return `操作过于频繁，请在 ${error.retryAfter} 秒后重试`
  }
  if (error instanceof ApiError && Array.isArray(error.details.conflicts)) {
    const references = error.details.conflicts.filter(entry => typeof entry === 'string')
    if (references.length) return `${error.message}。涉及记录 ${references.join('、')}`
  }
  return error.message
}

export function useFormFeedback() {
  const pending = ref(false)
  const failure = ref('')
  const fields = ref<Record<string, string>>({})

  async function submit(action: () => Promise<void>) {
    if (pending.value) return
    pending.value = true
    failure.value = ''
    fields.value = {}
    try {
      await action()
    } catch (error) {
      failure.value = describeError(error)
      if (error instanceof ApiError) fields.value = error.details.fieldErrors ?? {}
    } finally {
      pending.value = false
    }
  }

  return { pending, failure, fields, submit }
}
