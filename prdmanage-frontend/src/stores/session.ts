import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi, type Account, type Session } from '../api/auth'
import { ApiError } from '../utils/http'
import { usePageReturnStore } from './pageReturn'

const tokenKey = 'prdmanage.session'
interface SavedSession {
  accessToken: string
  expiresAt: string
}

function loadSaved(): SavedSession | null {
  try {
    const saved = JSON.parse(sessionStorage.getItem(tokenKey) ?? 'null') as SavedSession | null
    if (saved?.accessToken && Date.parse(saved.expiresAt) > Date.now()) return saved
    sessionStorage.removeItem(tokenKey)
  } catch {
    return null
  }
  return null
}

export const useSessionStore = defineStore('session', () => {
  const saved = ref(loadSaved())
  const user = ref<Account | null>(null)
  const generation = ref(0)
  const pageReturn = usePageReturnStore()
  let verifying: Promise<void> | undefined

  function establish(session: Session) {
    verifying = undefined
    pageReturn.clear()
    generation.value++
    saved.value = { accessToken: session.accessToken, expiresAt: session.expiresAt }
    user.value = session.user
    sessionStorage.setItem(tokenKey, JSON.stringify(saved.value))
  }

  function clear(token?: string) {
    if (token && saved.value?.accessToken !== token) return
    verifying = undefined
    pageReturn.clear()
    generation.value++
    saved.value = null
    user.value = null
    sessionStorage.removeItem(tokenKey)
  }

  async function verify(refresh = false, supersede = false) {
    if ((!refresh && user.value) || !saved.value) return
    if (verifying && !supersede) return verifying
    const sessionId = generation.value
    const token = saved.value.accessToken
    // A fresh access stamp invalidates even a /me read already in flight for this token.
    const check = authApi.me().then(account => {
      if (verifying === check && generation.value === sessionId && saved.value?.accessToken === token) user.value = account
    }).catch(error => {
      if (generation.value !== sessionId || verifying !== check) return
      if (error instanceof ApiError && error.status === 401) clear(token)
      else throw error
    }).finally(() => { if (verifying === check) verifying = undefined })
    verifying = check
    return check
  }

  function canReadAdjustments() {
    return !!user.value?.monthlyAdjustmentEntry || can('PERFORMANCE_ADJUSTMENT', 'VIEW')
  }

  function canEnterAdjustments() {
    return !!user.value?.monthlyAdjustmentEntry || (canSeeMenu('PERFORMANCE_ADJUSTMENT') && canReadAdjustments())
  }

  function canSeeMenu(moduleCode: string) {
    const account = user.value
    return !!account && (account.systemAdmin || moduleCode === 'WORKBENCH' || !!account.menus?.includes(moduleCode))
  }

  function can(moduleCode: string, action: string) {
    const account = user.value
    return !!account && (account.systemAdmin || (moduleCode === 'WORKBENCH' && action === 'VIEW')
      || !!account.permissions?.[moduleCode]?.includes(action))
  }

  return { saved, user, generation, establish, clear, verify, canReadAdjustments, canEnterAdjustments, canSeeMenu, can }
})
