import { reactive } from 'vue'
import type { CommentSegment } from '../../api/comment'
import type { PrivateFile } from '../../api/file'

interface Draft {
  body: CommentSegment[]
  files: PrivateFile[]
  fingerprint?: string
  requestId?: string
}

const drafts = new Map<string, Draft>()

export function commentDraft(key: string, initial: CommentSegment[] = []) {
  let draft = drafts.get(key)
  if (!draft) {
    draft = reactive<Draft>({ body: initial.map(segment => ({ ...segment })), files: [] })
    drafts.set(key, draft)
  }
  return draft
}

export function discardCommentDraft(key: string) {
  drafts.delete(key)
}
