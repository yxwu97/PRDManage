import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter, type RouteLocationNormalized } from 'vue-router'
import { returnPath } from '../views/rd/presentation'

const returning = new Set<string>()
const returnableLists = ['/', '/workbench', '/cockpit', '/analytics', '/performance', '/issues', '/presales-supports', '/tasks']

export function listDrillBack(route: RouteLocationNormalized) {
  const from = returnPath(route.query.from, '')
  return from !== route.fullPath && returnableLists.includes(from.split('?')[0] ?? '') ? from : ''
}

export function useListReturn(isSubpage: (path: string) => boolean) {
  const route = useRoute()
  const router = useRouter()
  const isReturn = returning.delete(route.fullPath)

  function trackDeparture(destination: RouteLocationNormalized, origin: RouteLocationNormalized) {
    const related = (location: RouteLocationNormalized) =>
      isSubpage(location.path) || location.query.from === origin.fullPath
    if (!related(destination)) return
    const stop = router.afterEach((to, from, failure) => {
      if (failure ? related(from) : related(to)) return
      stop()
      if (!failure && related(from) && to.fullPath === origin.fullPath) returning.add(origin.fullPath)
    })
  }

  onBeforeRouteLeave(trackDeparture)
  onBeforeRouteUpdate(trackDeparture)
  return isReturn
}
