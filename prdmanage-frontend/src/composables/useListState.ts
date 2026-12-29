import { reactive } from 'vue'

export const PAGE_SIZES = [10, 20, 50, 100] as const

interface ListState<T> {
  draft: T
  filters: T
  pageNum: number
  pageSize: number
  sort: string
}
const cache = new Map<string, unknown>()

export function clearSupportStates() {
  for (const key of cache.keys()) {
    if (key.startsWith('support:')) cache.delete(key)
  }
}

export function clearListStates() {
  cache.clear()
}

export function useListState<T extends Record<string, string>>(key: string, defaults: T, options?: { reset?: boolean }) {
  const current = cache.get(key) as ListState<T> | undefined
  const state = current ?? reactive({
    draft: { ...defaults } as T,
    filters: { ...defaults } as T,
    pageNum: 1,
    pageSize: 10,
    sort: '',
  }) as ListState<T>
  cache.set(key, state)

  function query() {
    state.filters = { ...state.draft }
    state.pageNum = 1
  }
  function reset() {
    state.draft = { ...defaults }
    query()
  }
  function changeSize(size: number) {
    state.pageSize = size
    state.pageNum = 1
  }
  function changeSort(sort: string) {
    state.sort = sort
    state.pageNum = 1
  }

  if (current && options?.reset) {
    reset()
    state.sort = ''
  }

  return { state, query, reset, changeSize, changeSort }
}
