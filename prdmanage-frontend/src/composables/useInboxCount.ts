import { readonly, ref } from 'vue'
import { inboxApi } from '../api/inbox'

const count = ref(0)
let generation = 0

export function useInboxCount() {
  async function refresh() {
    const request = ++generation
    try {
      const result = await inboxApi.unreadCount()
      if (request === generation) count.value = result.count
    } catch {
      // A transient poll failure leaves the last count available.
    }
  }
  function reset() {
    generation++
    count.value = 0
  }
  return { unread: readonly(count), refresh, reset }
}
