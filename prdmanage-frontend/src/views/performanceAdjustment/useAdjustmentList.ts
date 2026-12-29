import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { isNavigationFailure, NavigationFailureType, useRouter } from 'vue-router'
import { monthlyReview, type AdjustmentChoice, type Indicator, type ReviewAdjustmentRow, type ReviewAdjustments } from '../../api/monthlyReview'
import { performanceAdjustmentApi, type AdjustmentContext, type AdjustmentModuleType, type AdjustmentRow } from '../../api/performanceAdjustment'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError } from '../../composables/useFormFeedback'
import { useListReturn } from '../../composables/useListReturn'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'
import { useReviewRefresh, publicationMessage, samePublication, checkReviewDenial } from '../performance/review/reviewRefresh'
import { ApiError } from '../../utils/http'
import { adjustmentMonthPattern, compactAdjustmentMonth } from './presentation'
import { readArchiveStatus } from './archiveAccess'
import { emptyText } from './adjustments'

export function useAdjustmentList(invalidate: () => void, clearDialogs: () => void) {
  const session = useSessionStore()
  const router = useRouter()
  const suspended = ref(false)
  const { notify } = useNotice()
  const { state, query, reset, changeSize } = useListState('performance-adjustments', {
    assessmentMonth: '', moduleType: '', indicator: '' as Indicator | '', userId: '', q: '',
  })
  const context = shallowRef<AdjustmentContext>()
  const starting = ref(false)
  const startError = ref('')
  let initialRequest: AbortController | undefined
  let pending: AbortController | undefined
  let pinnedFilters: typeof state.filters | undefined
  let revision: string | undefined
  const person = shallowRef<AdjustmentChoice>()
  const selectedPerson = computed({
    get: () => person.value,
    set: value => {
      person.value = value
      state.draft.userId = value?.userId ?? ''
    },
  })
  const period = shallowRef<ReviewAdjustments>()
  const active = computed(() => context.value?.cutoverState === 'ACTIVE')
  function isMonthly(month: string) {
    return active.value && month >= (context.value?.activationMonth ?? '')
  }
  const monthly = computed(() => isMonthly(state.filters.assessmentMonth))
  const canWriteLegacy = computed(() => context.value?.cutoverState === 'DISABLED')
  const filters = computed(() => ({ ...state.filters, ready: !!context.value, monthly: monthly.value }))
  let afterReload: ((revision: string) => void) | undefined
  function cancelRestore() {
    afterReload = undefined
  }
  watch([() => state.filters, context], cancelRestore, { flush: 'sync' })

  async function enter(restore = false) {
    clearDialogs()
    suspended.value = false
    initialRequest?.abort()
    pending?.abort()
    const { signal } = initialRequest = new AbortController()
    starting.value = true
    startError.value = ''
    context.value = undefined
    period.value = undefined
    person.value = undefined
    revision = undefined
    try {
      const result = await performanceAdjustmentApi.context(signal)
      if (signal.aborted) return
      if (result.cutoverState === 'ACTIVE' && (!restore || !state.filters.assessmentMonth)) {
        reset()
        state.draft.assessmentMonth = result.currentMonth
        query()
      } else if (result.cutoverState !== 'ACTIVE' && !restore) {
        reset()
      } else state.draft = { ...state.filters }
      context.value = result
    } catch (e) {
      if (!signal.aborted) startError.value = describeError(e)
    } finally { if (!signal.aborted) starting.value = false }
  }

  function clearSensitiveData() {
    suspended.value = true
    pending?.abort()
    initialRequest?.abort()
    cancelRestore()
    clearDialogs()
    person.value = period.value = undefined
    revision = pinnedFilters = undefined
    list.rows.value = []
    list.total.value = 0
    state.filters = { ...state.filters, userId: '', q: '' }
    state.draft = { ...state.filters }
    state.pageNum = 1
  }
  const live = useReviewRefresh(
    () => active.value && adjustmentMonthPattern.test(state.filters.assessmentMonth)
      && (monthly.value ? context.value?.canViewMonthly : context.value?.canViewLegacy) ? state.filters.assessmentMonth : '', {
      async read(month, signal, previousRevision) {
        if (isMonthly(month)) return monthlyReview.status(month, signal, previousRevision)
        return readArchiveStatus(month, signal)
      },
      clear: clearSensitiveData,
      async reauthorize() {
        const { signal } = initialRequest = new AbortController()
        await session.verify(true, true)
        if (signal.aborted) return
        const result = await performanceAdjustmentApi.context(signal)
        if (signal.aborted) return
        if (!result.canViewMonthly && !result.canViewLegacy) throw new Error('当前无权查看月度绩效调整。')
        suspended.value = false
        if (!monthly.value && !result.canViewLegacy && result.canViewMonthly) {
          state.draft.assessmentMonth = result.currentMonth
          state.draft.moduleType = ''
          query()
        }
        context.value = result
      },
      changed(next) {
        if (!monthly.value) return
        const current = period.value
        if (current?.month === next.month && samePublication(current, next)) return
        invalidate()
      },
    })
  watch(live.failure, async error => {
    if (!error) return
    try {
      await session.verify(true, true)
      if (suspended.value && router.currentRoute.value.name === 'performance-adjustments' &&
          !session.user?.monthlyAdjustmentEntry && !session.can('PERFORMANCE_ADJUSTMENT', 'VIEW')) {
        await router.replace({ name: session.user ? 'forbidden' : 'login' })
      }
    } catch { /* The list remains hidden until the next successful status and session check. */ }
  })
  const liveText = computed(() => suspended.value || !monthly.value ? '' :
    publicationMessage(state.filters.assessmentMonth, period.value, live.status.value, false, live.observed.value))

  const list = useBusinessList<AdjustmentRow | ReviewAdjustmentRow, typeof filters.value>(state, filters, async params => {
    pending?.abort()
    const { signal } = pending = new AbortController()
    period.value = undefined
    const { assessmentMonth: month, q, userId, moduleType, indicator } = params
    const page = { pageNum: state.pageNum, pageSize: state.pageSize }
    const empty = { ...page, total: 0, items: [] }
    if (suspended.value || !params.ready || (active.value && !adjustmentMonthPattern.test(month))) return empty
    const search = { ...page, q: q.trim() || undefined, userId: userId || undefined }
    if (!params.monthly && !context.value?.canViewLegacy) throw new Error('当前无权查看历史调整，请选择月度考核启用后的月份。')
    if (params.monthly && !context.value?.canViewMonthly) throw new Error('无权查看月度绩效调整，请选择启用前的月份查看历史。')
    if (active.value && live.status.value?.month !== month && !await live.verify()) return empty
    if (signal.aborted || suspended.value) return empty
    function checkAccess(error: unknown): never {
      if (!signal.aborted) checkReviewDenial(error)
      if (!signal.aborted && error instanceof ApiError && error.status === 409) {
        revision = undefined
        cancelRestore()
        invalidate()
      }
      if (!signal.aborted && error instanceof ApiError && [401, 403, 404].includes(error.status)) cancelRestore()
      throw error
    }
    // Only paging keeps a snapshot. A new search, retry or save reads the latest revision.
    if (active.value && pinnedFilters !== state.filters) {
      pinnedFilters = state.filters
      revision = undefined
      if (userId) {
        let candidate: AdjustmentChoice | undefined
        try {
          const exact = { userId, pageNum: 1, pageSize: 10 }
          const people = params.monthly
            ? await monthlyReview.adjustmentPeople(month, { ...exact, indicator: indicator || undefined }, signal)
            : await performanceAdjustmentApi.people({ ...exact, assessmentMonth: compactAdjustmentMonth(month) }, signal)
          candidate = people.items.find(row => row.userId === userId)
        } catch (e) {
          if (!(e instanceof ApiError && e.status === 404)) checkAccess(e)
        }
        if (signal.aborted) return empty
        if (state.draft.userId === userId) person.value = candidate
        if (!candidate) {
          if (state.draft.userId === userId) state.draft.userId = ''
          state.filters = { ...state.filters, userId: '' }
          state.pageNum = 1
          notify('该员工在所选月份或类型下不可选，已清除员工筛选')
          return empty
        }
      }
    }
    if (!params.monthly) {
      const archived = await performanceAdjustmentApi.list({ ...search,
        assessmentMonth: compactAdjustmentMonth(month) || undefined,
        moduleType: (moduleType || undefined) as AdjustmentModuleType | undefined,
      }, signal)
      return signal.aborted || suspended.value ? empty : archived
    }
    const result = await monthlyReview.adjustments(month, { ...search, indicator: indicator || undefined, revision }, signal)
      .catch(checkAccess)
    if (signal.aborted || suspended.value) return empty
    if (!live.trackPublication(result)) return empty
    period.value = result
    revision = result.revision ?? undefined
    return result.page
  })

  // Only the latest request for a valid page commits rows. An aborted load, a retryable
  // failure or a redirect to the last page must not consume the history locator.
  watch(list.rows, () => {
    const restore = afterReload
    cancelRestore()
    const current = period.value
    if (current?.revision && current.month === state.filters.assessmentMonth) restore?.(current.revision)
  }, { flush: 'sync' })
  function reloadAndRestore(restore: (revision: string) => void) {
    afterReload = restore
    void reload()
  }

  const loading = computed(() => starting.value || list.loading.value)
  const failure = computed(() => startError.value || live.failure.value || list.failure.value)
  const visible = computed(() => suspended.value || loading.value || failure.value ? [] : list.rows.value)
  const total = computed(() => suspended.value || loading.value || failure.value ? 0 : list.total.value)
  const legacyRows = computed(() => visible.value.filter((row): row is AdjustmentRow => 'id' in row))
  const monthlyRows = computed(() => visible.value.filter((row): row is ReviewAdjustmentRow => 'indicator' in row))
  const message = computed(() => active.value && !state.filters.assessmentMonth ? '请选择考核月份'
    : monthly.value ? emptyText(period.value) : undefined)

  function switchMonth() {
    clearDialogs()
    if (state.draft.assessmentMonth !== state.filters.assessmentMonth) {
      person.value = undefined
      state.draft.userId = ''
    }
    if (isMonthly(state.draft.assessmentMonth) !== monthly.value) {
      state.draft.indicator = ''
      state.draft.moduleType = ''
    }
    query()
  }
  function reload() {
    if (!context.value) return enter()
    if (suspended.value) {
      return live.verify().then(() => {})
    }
    pinnedFilters = undefined
    return list.load()
  }
  const removeHook = router.afterEach((to, _, failure) => {
    if (to.name === 'performance-adjustments' && isNavigationFailure(failure, NavigationFailureType.duplicated)) void enter()
  })
  onScopeDispose(() => { removeHook(); pending?.abort(); initialRequest?.abort() })
  void enter(useListReturn())
  return { state, query, changeSize, enter, loading, failure, total, legacyRows, monthlyRows, context, monthly, active,
    suspended, liveText, canWriteLegacy, period, selectedPerson, message, switchMonth, reload, reloadAndRestore, cancelRestore }
}
