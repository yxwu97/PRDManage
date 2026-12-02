import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi, type Account, type Session } from '../api/auth'
import { ApiError } from '../utils/http'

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
  let verifying: Promise<void> | undefined

  function establish(session: Session) {
    generation.value++
    saved.value = { accessToken: session.accessToken, expiresAt: session.expiresAt }
    user.value = session.user
    sessionStorage.setItem(tokenKey, JSON.stringify(saved.value))
  }

  function clear(token?: string) {
    if (token && saved.value?.accessToken !== token) return
    generation.value++
    saved.value = null
    user.value = null
    sessionStorage.removeItem(tokenKey)
  }

  async function verify(refresh = false) {
    if ((!refresh && user.value) || !saved.value) return
    if (verifying) return verifying
    const token = saved.value.accessToken
    verifying = authApi.me().then(account => {
      if (saved.value?.accessToken === token) user.value = account
    }).catch(error => {
      if (error instanceof ApiError && error.status === 401) clear(token)
      else throw error
    }).finally(() => { verifying = undefined })
    return verifying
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

  return { saved, user, generation, establish, clear, verify, canSeeMenu, can }
})
