import { onScopeDispose, ref, shallowRef } from 'vue'

export function useDatabaseRequest<T>() {
  const data = shallowRef<T | null>(null)
  const pending = ref(false)
  const error = shallowRef<Error | null>(null)
  let controller: AbortController | undefined

  async function load(read: (signal: AbortSignal) => Promise<T>) {
    controller?.abort()
    const current = controller = new AbortController()
    pending.value = true
    error.value = null
    try {
      const result = await read(current.signal)
      if (!current.signal.aborted) {
        data.value = result
        return result
      }
    } catch (cause) {
      if (!current.signal.aborted) {
        error.value = cause instanceof Error ? cause : new Error('数据库查看请求失败')
      }
    } finally {
      if (!current.signal.aborted) pending.value = false
    }
  }

  onScopeDispose(() => controller?.abort())
  return { data, pending, error, load }
}
