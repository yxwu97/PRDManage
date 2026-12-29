import { ref, onScopeDispose } from 'vue'
import { monthlyReview, isReviewConflict, type AdjustmentCommand, type AdjustmentReceipt } from '../../api/monthlyReview'
import { describeError } from '../../composables/useFormFeedback'
import { requestIdForPayload } from '../collaboration/presentation'
import { checkReviewDenial, notifyReviewChanged } from '../performance/review/reviewRefresh'

export function useAdjustmentChange(month: string, saved: (receipt: AdjustmentReceipt) => void, busy: (value: boolean) => void) {
  let disposed = false
  onScopeDispose(() => { disposed = true })
  const requestId = requestIdForPayload()
  const pending = ref(false)
  const conflict = ref(false)
  const failure = ref('')

  async function save(command: AdjustmentCommand) {
    if (disposed || pending.value || conflict.value) return
    pending.value = true
    busy(true)
    failure.value = ''
    let receipt: AdjustmentReceipt
    try {
      receipt = await monthlyReview.changeAdjustment(month, { ...command, requestId: requestId({ month, command }) })
    } catch (e) {
      if (disposed) return
      checkReviewDenial(e)
      conflict.value = isReviewConflict(e)
      failure.value = describeError(e) + (conflict.value ? '。本次修改未提交，刷新后请重新核对。' : '')
      return
    } finally {
      pending.value = false
      if (!disposed) busy(false)
    }
    if (!disposed) saved(receipt)
    notifyReviewChanged(month)
  }
  return { pending, conflict, failure, save }
}
