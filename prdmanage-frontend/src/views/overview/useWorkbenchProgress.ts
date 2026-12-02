import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'

type RecentPage = { recent: { total: number; pageSize: number } }

export function useWorkbenchProgress<T extends RecentPage, S extends string>(
  key: string, refreshKey: () => number, initialMode: string, sorts: readonly [S, S],
  read: (params: { pageNum: number; pageSize: number; sort: S }) => Promise<T>,
) {
  const { state, changeSize, changeSort } = useListState(key, { period: initialMode })
  const result = shallowRef<T>()
  const loading = ref(false)
  const failure = ref('')
  const sort = computed(() => state.sort === sorts[1] ? sorts[1] : sorts[0])
  let generation = 0

  async function load() {
    const request = ++generation
    loading.value = true
    failure.value = ''
    try {
      const response = await read({ pageNum: state.pageNum, pageSize: state.pageSize, sort: sort.value })
      if (request !== generation) return
      const last = Math.max(1, Math.ceil(response.recent.total / response.recent.pageSize))
      if (state.pageNum > last) state.pageNum = last
      else result.value = response
    } catch (error) {
      if (request === generation) failure.value = describeError(error)
    } finally {
      if (request === generation) loading.value = false
    }
  }

  onScopeDispose(() => { generation++ })
  watch([refreshKey, () => state.pageNum, () => state.pageSize, sort], load, { immediate: true })
  return { state, changeSize, changeSort, result, loading, failure, sort, load }
}
