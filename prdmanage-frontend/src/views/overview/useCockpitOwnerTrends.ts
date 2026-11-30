import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import type { IssueMetricsFilter, IssueOwnerOption, ProjectFilter } from '../../api/overview'
import { describeError } from '../../composables/useFormFeedback'
import { ApiError } from '../../utils/http'

export const totalKey = 'TOTAL'
export const unassignedKey = 'UNASSIGNED'
export const ownerLimit = 20

function isOwner(key: string) {
  return key !== totalKey && key !== unassignedKey
}

function ownerLabel(owner: IssueOwnerOption) {
  const label = owner.displayName + ' · ' + owner.userNo
  return owner.status === 'DISABLED' ? label + ' · 已离职' : label
}

function useCockpitMetrics<T>(
  read: (project: ProjectFilter | undefined) => Promise<T>,
  onForbidden: () => void,
  onInvalidProject: () => void,
) {
  const metrics = shallowRef<T>()
  const loading = ref(false)
  const failure = ref('')
  let generation = 0

  async function refresh(project?: ProjectFilter) {
    const request = ++generation
    loading.value = true
    failure.value = ''
    try {
      const result = await read(project)
      if (request === generation) metrics.value = result
    } catch (error) {
      if (request !== generation) return
      if (error instanceof ApiError && error.status === 403) {
        metrics.value = undefined
        onForbidden()
      } else if (error instanceof ApiError && error.status === 404 && project) {
        metrics.value = undefined
        onInvalidProject()
      } else {
        failure.value = describeError(error)
      }
    } finally {
      if (request === generation) loading.value = false
    }
  }

  onScopeDispose(() => { generation++ })
  return { metrics, loading, failure, refresh }
}

export function useCockpitOwnerTrends<T extends { ownerOptions: IssueOwnerOption[] }>(
  scope: { project?: ProjectFilter; refreshKey: number },
  read: (project: ProjectFilter | undefined, filter: IssueMetricsFilter) => Promise<T>,
  onForbidden: () => void,
  onInvalidProject: () => void,
) {
  const selection = ref([totalKey])
  const includeInactive = ref(false)
  const ownerIds = computed(() => selection.value.filter(isOwner))
  const { metrics, loading, failure, refresh } = useCockpitMetrics(project => read(project, {
    includeTotal: selection.value.includes(totalKey),
    unassigned: selection.value.includes(unassignedKey),
    ownerIds: ownerIds.value,
    includeInactive: includeInactive.value,
  }), onForbidden, onInvalidProject)
  const ownerOptions = computed(() => (metrics.value?.ownerOptions ?? [])
    .filter(owner => includeInactive.value || owner.status === 'ACTIVE'))
  const ownerLabels = computed(() => new Map((metrics.value?.ownerOptions ?? [])
    .map(owner => [owner.userId, ownerLabel(owner)])))
  const load = () => refresh(scope.project)

  function changeSelection(values: string[]) {
    if (values.filter(isOwner).length > ownerLimit) return
    selection.value = values.length ? values : [totalKey]
    void load()
  }

  function changeInactive(checked: boolean) {
    includeInactive.value = checked
    if (checked) {
      void load()
      return
    }
    const retired = new Set(metrics.value?.ownerOptions.filter(owner => owner.status === 'DISABLED').map(owner => owner.userId))
    changeSelection(selection.value.filter(key => !retired.has(key)))
  }

  watch([() => scope.project?.projectType, () => scope.project?.projectId, () => scope.refreshKey], ([type, id], previous) => {
    if (type !== previous?.[0] || id !== previous?.[1]) {
      selection.value = [totalKey]
      metrics.value = undefined
    }
    void load()
  }, { immediate: true })

  return { metrics, selection, includeInactive, loading, failure, ownerIds, ownerOptions, ownerLabels, load, changeSelection, changeInactive }
}
