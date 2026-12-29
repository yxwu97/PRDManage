import { onMounted, onScopeDispose } from 'vue'

// Visible archives are reauthorized every ten seconds. A foreground check supersedes a slow request.
export function useArchivePolling(archived: boolean, busy: () => boolean, refresh: (polling: boolean) => void) {
  let timer: number | undefined
  function poll(event?: Event) {
    if (!document.hidden && (event || !busy())) refresh(true)
  }
  onMounted(() => {
    refresh(false)
    if (!archived) return
    timer = window.setInterval(poll, 10_000)
    document.addEventListener('visibilitychange', poll)
  })
  onScopeDispose(() => {
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', poll)
  })
}
