import { onScopeDispose, ref, shallowRef, watch, type Ref } from 'vue'
import type { Page } from '../api/system'
import type { PageQuery } from '../api/rd'
import { describeError } from './useFormFeedback'

interface PageState {
  pageNum: number
  pageSize: number
  sort: string
}

export function useBusinessList<T, F extends object>(
  state: PageState,
  filters: Ref<F>,
  list: (params: F & PageQuery) => Promise<Page<T>>,
) {
  const rows = shallowRef<T[]>([])
  const total = ref(0)
  const loading = ref(false)
  const failure = ref('')
  let sequence = 0

  async function load() {
    const request = ++sequence
    loading.value = true
    failure.value = ''
    try {
      const data = await list({ ...filters.value, sort: state.sort || undefined, pageNum: state.pageNum, pageSize: state.pageSize })
      if (request !== sequence) return
      const lastPage = Math.max(1, Math.ceil(data.total / state.pageSize))
      if (state.pageNum > lastPage) {
        state.pageNum = lastPage
        return
      }
      rows.value = data.items
      total.value = data.total
    } catch (error) {
      if (request === sequence) failure.value = describeError(error)
    } finally {
      if (request === sequence) loading.value = false
    }
  }

  onScopeDispose(() => { sequence++ })
  watch([filters, () => state.pageNum, () => state.pageSize, () => state.sort], load, { immediate: true })
  return { rows, total, loading, failure, load }
}
