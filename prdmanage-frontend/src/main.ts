import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { makeRouter } from './router'
import { useSessionStore } from './stores/session'
import { useThemeStore } from './stores/theme'
import { clearListStates } from './composables/useListState'
import { useNotice } from './composables/useNotice'
import { ApiError, http } from './utils/http'
import './styles/themes.css'
import './styles/workspace.css'

const pinia = createPinia()
const session = useSessionStore(pinia)
useThemeStore(pinia)
const router = makeRouter(pinia)

http.interceptors.request.use(config => {
  const token = session.saved?.accessToken
  if (token && config.url !== '/auth/login') {
    config.headers.set('Authorization', `Bearer ${token}`)
    if (config.url !== '/auth/me') config.prdSessionGeneration = session.generation
  }
  return config
})
http.interceptors.response.use(undefined, (error: unknown) => {
  if (error instanceof ApiError && error.status === 401 && error.sessionGeneration === session.generation
    && !router.currentRoute.value.meta.public) {
    session.clear()
    clearListStates()
    useNotice().notify('登录状态已失效，请重新登录')
    void router.replace({ name: 'login', query: { next: router.currentRoute.value.fullPath } })
  }
  return Promise.reject(error)
})

createApp(App).use(pinia).use(router).mount('#app')
