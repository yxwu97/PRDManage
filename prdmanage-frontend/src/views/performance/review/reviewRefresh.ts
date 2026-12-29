import { onScopeDispose, ref, shallowRef, watch } from 'vue'
import { monthlyReview, type ReviewLive, type ReviewRefreshStatus } from '../../../api/monthlyReview'
import { describeError } from '../../../composables/useFormFeedback'
import { ApiError } from '../../../utils/http'

// Cross-tab notifications invalidate the snapshot only. Each tab must re-read its own authorized data.
const channelName = 'prdmanage:monthly-review'
const accessCheck = channelName + ':recheck'
export function checkReviewDenial(error: unknown) {
  if (error instanceof ApiError && [401, 403, 404].includes(error.status)) {
    window.dispatchEvent(new Event(accessCheck))
  }
}
let channel: BroadcastChannel | undefined
const listeners = new Set<(month: string) => void>()
export function notifyReviewChanged(month: string) {
  if (typeof BroadcastChannel === 'undefined') return
  const sender = channel ?? new BroadcastChannel(channelName)
  sender.postMessage(month)
  if (!channel) sender.close()
}

export function onReviewChanged(refresh: (month: string) => void) {
  if (typeof BroadcastChannel === 'undefined') return
  channel ??= new BroadcastChannel(channelName)
  listeners.add(refresh)
  channel.onmessage = event => {
    if (typeof event.data === 'string') listeners.forEach(listener => listener(event.data))
  }
  onScopeDispose(() => {
    listeners.delete(refresh)
    if (!listeners.size) {
      channel?.close()
      channel = undefined
    }
  })
}

const messages: Record<ReviewLive['state'], string> = {
  WAITING: '等待核算', RUNNING: '正在核算', CURRENT: '已核对最新数据',
  FAILED: '更新失败，将自动重试', BLOCKED: '已签批成绩受保护，请核对变更',
}
const time = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', dateStyle: 'short', timeStyle: 'medium', hour12: false,
})
export function liveMessage(live?: ReviewLive | null) {
  if (!live) return ''
  if (live.state === 'BLOCKED' && live.reasonCode === 'RULE_PROTECTED') {
    return '规则变更涉及已签字或批准的成绩，本月保留原版'
  }
  const success = live.lastSuccessAt ? time.format(new Date(live.lastSuccessAt)) : '暂无记录'
  const reason = live.state === 'FAILED' ? ({
    REVIEW_CONFLICT: '核算冲突', INTERRUPTED: '上次核算中断', REFRESH_FAILED: '核算服务异常',
  } as Record<string, string>)[live.reasonCode ?? ''] : undefined
  return [messages[live.state], reason, live.cutoffDate && '截至 ' + live.cutoffDate,
    '最近核对成功 ' + success].filter(Boolean).join(' · ')
}

export type Publication = Pick<ReviewRefreshStatus,'revision' | 'periodVersion' | 'serverMonth' | 'live' | 'roleRefreshPending'>
type Published = Publication & {cutoffDate: string | null}

export function samePublication(a: Publication, b: Publication) {
  return a.serverMonth === b.serverMonth && a.revision === b.revision && a.periodVersion === b.periodVersion
    && !!a.roleRefreshPending === !!b.roleRefreshPending
}

// RUNNING retains the previous checkedAt until the attempt finishes. Only compare
// attempt numbers inside one publication. Older servers have timestamps only.
function newerLive(previous: ReviewLive | null, incoming: ReviewLive | null) {
  if (!previous || !incoming) return incoming
  if (previous.attemptSeq && incoming.attemptSeq) {
    const order = BigInt(previous.attemptSeq) - BigInt(incoming.attemptSeq)
    if (order !== 0n) return order > 0n ? previous : incoming
    if (incoming.state === 'RUNNING' && previous.state !== 'RUNNING') return previous
  }
  if (previous.checkedAt && incoming.checkedAt && Date.parse(previous.checkedAt) > Date.parse(incoming.checkedAt)) return previous
  return incoming
}

// A list response and its poll can arrive in either order. Never attach a different
// publication's success time or cutoff to the rows kept under an open form.
export function publicationMessage(month: string, rows?: Published, next?: ReviewRefreshStatus,
                                   invalidated = false, observed?: Publication) {
  if (!rows) return ''
  // All open views contribute to the displayed attempt, even before the poll reaches this revision.
  const live = observed && samePublication(observed, rows) ? newerLive(rows.live, observed.live) : rows.live
  const own = (latest = live) => {
    if (invalidated) return '旧版成绩 · 截至 ' + rows.cutoffDate + ' · 待刷新'
    if (!rows.roleRefreshPending) return liveMessage(latest)
    const warning = month < rows.serverMonth ? '月末角色变化尚未核对' : '角色变化尚未核对'
    const shown = rows.revision ? '旧版成绩 · 截至 ' + rows.cutoffDate : '等待首版成绩'
    return [warning, shown, latest && liveMessage({ ...latest, cutoffDate: null,
      state: latest.state === 'CURRENT' ? 'WAITING' : latest.state })].filter(Boolean).join(' · ')
  }
  if (!next || next.month !== month) return own()
  if (next.serverMonth < rows.serverMonth) return own()
  const version = (n: string | null) => BigInt(n ?? '0')
  const sameRevision = next.revision === rows.revision
  const behind = sameRevision ? version(next.periodVersion) < version(rows.periodVersion)
    : version(next.revision) < version(rows.revision)
  const rollover = next.serverMonth !== rows.serverMonth
  if (!rollover && behind) return own()
  if (samePublication(rows, next)) {
    return own(newerLive(live, next.live))
  }
  const shown = rows.revision ? '正在显示第 ' + rows.revision + ' 版 · 截至 ' + rows.cutoffDate : '等待首版成绩'
  const progress = next.roleRefreshPending ? (month < next.serverMonth ? '月末角色变化尚未核对' : '角色变化尚未核对')
    : rollover ? '已跨月' : '最新核算' + (next.revision ? '第 ' + next.revision + ' 版' : '')
    + (next.live ? ' · ' + (next.live.state === 'CURRENT' ? '已完成' : messages[next.live.state]) : '')
  return shown + ' · ' + progress + ' · 待刷新'
}

interface RefreshHandlers {
  read?: typeof monthlyReview.status
  changed: (next: ReviewRefreshStatus) => void
  clear: () => void
  reauthorize: () => Promise<void>
}

/** One in-flight status read per view. Permission invalidation always takes priority over stale edits. */
export function useReviewRefresh(month: () => string, handlers: RefreshHandlers) {
  const status = shallowRef<ReviewRefreshStatus>()
  const failure = ref('')
  // While an editor is open the last poll and the visible source set may be different.
  let displayed: Pick<ReviewRefreshStatus,'revision' | 'accessStamp'> | undefined
  const observed = shallowRef<Publication>()
  let pending: Promise<boolean> | undefined
  let controller: AbortController | undefined
  let generation = 0
  let disposed = false
  let retryAccess = false
  const channel = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel(channelName + ':access')
  function reset() {
    generation++
    controller?.abort()
    pending = undefined
    displayed = undefined
    observed.value = undefined
    status.value = undefined
    retryAccess = false
    failure.value = ''
  }
  function observePublication(rows: Publication) {
    const poll = status.value
    const {serverMonth, revision, periodVersion} = rows
    const prior = observed.value
    const live = prior && samePublication(prior, rows) ? newerLive(prior.live, rows.live) : rows.live
    observed.value = { serverMonth, revision, periodVersion, live, roleRefreshPending: rows.roleRefreshPending }
    if (poll && samePublication(poll, rows)) {
      status.value = { ...poll, live: newerLive(live, poll.live) }
    }
  }
  function trackPublication(rows: Publication & { accessStamp?: string | null }) {
    if (!rows.revision || !rows.accessStamp) {
      observePublication(rows)
      return true
    }
    const base = displayed ?? status.value
    // A same-revision grant change must still invalidate any previously open details.
    const changed = base?.revision === rows.revision && base.accessStamp !== rows.accessStamp
    if (changed) {
      // A page requested before revocation may arrive after the newer status check.
      // Do not render it even briefly while revalidating the two responses.
      handlers.clear()
    } else {
      observePublication(rows)
      displayed = { revision: rows.revision, accessStamp: rows.accessStamp }
    }
    // A pending poll requested the previous version's source set, so repeat it for this one.
    if ((pending && base?.revision !== rows.revision) || changed) {
      retryAccess ||= changed
      generation++
      controller?.abort()
      pending = undefined
      void verify()
    }
    return !changed
  }
  function verify(): Promise<boolean> {
    const target = month()
    if (disposed || !target) return Promise.resolve(false)
    if (pending) return pending
    const seq = generation
    controller = new AbortController()
    const valid = () => seq === generation && target === month() && !disposed
    const read = handlers.read ?? monthlyReview.status
    const base = displayed ?? status.value
    pending = read(target, controller.signal, base?.revision).then(next => {
      if (!valid() || next.month !== target) return false
      const old = status.value
      const compared = base?.revision !== next.revision ? next.previousAccessStamp ?? next.accessStamp : next.accessStamp
      const revoked = base && base.accessStamp !== compared
      const reloadAccess = revoked || retryAccess
      failure.value = ''
      if (reloadAccess) observed.value = undefined
      const latest = !reloadAccess && old && samePublication(old, next) ? newerLive(old.live, next.live) : next.live
      const prior = observed.value
      status.value = prior && samePublication(prior, next)
        ? { ...next, live: newerLive(prior.live, latest) } : { ...next, live: latest }
      retryAccess = false
      if (reloadAccess) {
        displayed = undefined
        handlers.clear()
        if (revoked) channel?.postMessage(target)
        // Allow the reader to reuse this successful check during its initial reload.
        void handlers.reauthorize().catch(error => {
          if (valid()) {
            handlers.clear()
            failure.value = describeError(error)
            retryAccess = true
          }
        })
      } else if (old && !samePublication(old, next)) {
        handlers.changed(next)
      }
      return true
    }).catch(error => {
      if (valid()) {
        handlers.clear()
        failure.value = describeError(error)
        retryAccess = true
      }
      return false
    }).finally(() => { if (seq === generation) pending = undefined })
    return pending
  }
  function poll() {
    if (!document.hidden && month()) void verify()
  }
  function recheck() {
    generation++
    controller?.abort()
    pending = undefined
    poll()
  }
  watch(month, reset, {flush:'sync'})
  const timer = window.setInterval(poll, 10_000)
  window.addEventListener(accessCheck, recheck)
  document.addEventListener('visibilitychange', recheck)
  if (channel) channel.onmessage = recheck
  onScopeDispose(() => {
    disposed = true
    reset()
    channel?.close()
    window.clearInterval(timer)
    window.removeEventListener(accessCheck, recheck)
    document.removeEventListener('visibilitychange', recheck)
  })
  return {status, observed, failure, verify, trackPublication, observePublication}
}
