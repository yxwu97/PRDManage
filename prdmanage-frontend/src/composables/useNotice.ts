import { ref } from 'vue'

const notice = ref('')
let timer: number | undefined

export function useNotice() {
  function notify(message: string) {
    window.clearTimeout(timer)
    notice.value = message
    timer = window.setTimeout(() => { notice.value = '' }, 4500)
  }
  function dismiss() {
    notice.value = ''
  }
  return { notice, notify, dismiss }
}
