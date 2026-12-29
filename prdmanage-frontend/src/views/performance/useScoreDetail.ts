import { onScopeDispose, ref, shallowRef } from 'vue'
import { describeError } from '../../composables/useFormFeedback'
import { useSessionStore } from '../../stores/session'
import { useArchivePolling } from './useArchivePolling'

// The score endpoint checks the assessed person, adjustment rights and original business visibility
// together. A reader without adjustment rights may still receive a read-only score.
export function useScoreDetail<T>(read: (signal: AbortSignal) => Promise<T>, scopeChange: () => void) {
  const archived = !!useSessionStore().user?.legacyLastMonth
  const detail = shallowRef<T>()
  const loading = ref(true)
  const failure = ref('')
  let pending: AbortController | undefined

  async function load(polling = false) {
    pending?.abort()
    const request = pending = new AbortController()
    if (!polling) {
      loading.value = true
      failure.value = ''
      detail.value = undefined
    }
    try {
      const result = await read(request.signal)
      if (request.signal.aborted) return
      if (polling && JSON.stringify(detail.value) === JSON.stringify(result)) return
      detail.value = undefined
      if (polling) scopeChange()
      detail.value = result
      failure.value = ''
    } catch (error) {
      if (request.signal.aborted) return
      const changed = !!detail.value || !failure.value
      detail.value = undefined
      failure.value = describeError(error)
      if (archived && changed) scopeChange()
    } finally {
      if (pending === request) {
        pending = undefined
        loading.value = false
      }
    }
  }

  useArchivePolling(archived, () => !!pending, load)
  onScopeDispose(() => pending?.abort())
  return { detail, loading, failure, load: () => load() }
}
