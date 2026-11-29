<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { commentApi, type CommentSegment, type CommentTarget } from '../../api/comment'
import type { UserOption } from '../../api/system'
import { isDecimalString } from '../../utils/decimalString'

const props = defineProps<{ target: CommentTarget; targetId: string; disabled: boolean }>()
const model = defineModel<CommentSegment[]>({ required: true })
const editor = ref<HTMLElement>()
const candidates = ref<UserOption[]>([])
const menu = ref(false)
const searching = ref(false)
const failed = ref(false)
const selected = ref(0)
let mention: Range | undefined
let lookup: ReturnType<typeof setTimeout> | undefined
let generation = 0

function read() {
  const result: CommentSegment[] = []
  const append = (text: string) => {
    if (!text) return
    const last = result.at(-1)
    if (last?.type === 'text') last.text += text
    else result.push({ type: 'text', text })
  }
  const visit = (node: Node) => {
    if (node instanceof Text) return append(node.data)
    if (!(node instanceof HTMLElement)) return
    if (isDecimalString(node.dataset.mention)) {
      result.push({ type: 'mention', userId: node.dataset.mention, displayName: node.textContent?.slice(1) })
      return
    }
    if (node.tagName === 'BR') return append('\n')
    if (node.tagName === 'DIV' && result.length) append('\n')
    node.childNodes.forEach(visit)
  }
  editor.value?.childNodes.forEach(visit)
  return result
}

function mentionElement(userId: string, name: string) {
  const element = document.createElement('span')
  element.dataset.mention = userId
  element.className = 'composer-mention'
  element.contentEditable = 'false'
  element.textContent = `@${name}`
  return element
}

function render() {
  if (!editor.value || JSON.stringify(read()) === JSON.stringify(model.value)) return
  const nodes = model.value.map(segment => segment.type === 'text' ? document.createTextNode(segment.text) :
    mentionElement(segment.userId, segment.displayName ?? segment.userId))
  editor.value.replaceChildren(...nodes)
}

function dismiss() {
  generation++
  if (lookup !== undefined) clearTimeout(lookup)
  lookup = undefined
  mention = undefined
  menu.value = false
  searching.value = false
  candidates.value = []
}

function changed() {
  model.value = read()
  const selection = window.getSelection()
  const node = selection?.anchorNode
  const offset = selection?.anchorOffset ?? 0
  if (!selection?.isCollapsed || !(node instanceof Text) || !editor.value?.contains(node)) return dismiss()
  const prefix = node.data.slice(0, offset)
  const match = /@([^\s@]{0,32})$/.exec(prefix)
  if (!match) return dismiss()
  const range = document.createRange()
  range.setStart(node, prefix.lastIndexOf('@'))
  range.setEnd(node, offset)
  mention = range
  menu.value = true
  searching.value = true
  failed.value = false
  candidates.value = []
  selected.value = 0
  if (lookup !== undefined) clearTimeout(lookup)
  const current = ++generation
  lookup = setTimeout(async () => {
    try {
      const result = await commentApi.mentions(props.target, props.targetId, match[1] ?? '')
      if (current === generation) candidates.value = result.items
    } catch {
      if (current === generation) failed.value = true
    } finally {
      if (current === generation) searching.value = false
    }
  }, 180)
}

function placeAfter(node: Node) {
  const cursor = document.createRange()
  cursor.setStartAfter(node)
  cursor.collapse(true)
  const selection = window.getSelection()
  selection?.removeAllRanges()
  selection?.addRange(cursor)
}

function choose(person: UserOption) {
  if (!mention || !editor.value?.contains(mention.startContainer)) return dismiss()
  const node = mentionElement(person.userId, person.displayName)
  const space = document.createTextNode(' ')
  const phrase = document.createDocumentFragment()
  phrase.append(node, space)
  mention.deleteContents()
  mention.insertNode(phrase)
  placeAfter(space)
  model.value = read()
  dismiss()
  editor.value.focus()
}

function paste(event: ClipboardEvent) {
  const selection = window.getSelection()
  if (!selection?.rangeCount) return
  const range = selection.getRangeAt(0)
  if (!editor.value?.contains(range.startContainer) || !editor.value.contains(range.endContainer)) return
  const text = document.createTextNode(event.clipboardData?.getData('text/plain') ?? '')
  range.deleteContents()
  range.insertNode(text)
  placeAfter(text)
  changed()
}

function keyboard(event: KeyboardEvent) {
  if (!menu.value || event.isComposing) return
  if (event.key === 'Escape') {
    event.preventDefault()
    dismiss()
  } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    const count = candidates.value.length
    if (count) selected.value = (selected.value + (event.key === 'ArrowDown' ? 1 : count - 1)) % count
  } else if (event.key === 'Enter' && candidates.value[selected.value]) {
    event.preventDefault()
    choose(candidates.value[selected.value])
  }
}

watch(model, () => { void nextTick(render) })
onMounted(render)
onBeforeUnmount(dismiss)
</script>

<template>
  <div class="comment-composer">
    <div ref="editor" class="comment-editor" :contenteditable="!disabled" role="textbox"
      aria-label="评论内容" aria-multiline="true" aria-placeholder="输入评论，使用 @ 提及成员"
      data-placeholder="输入评论，使用 @ 提及成员" @input="changed" @paste.prevent="paste" @drop.prevent
      @keydown="keyboard" @blur="dismiss" />
    <div v-if="menu" class="mention-menu" aria-label="提及候选">
      <span v-if="searching" class="muted">正在查找人员</span>
      <span v-else-if="failed" class="muted">人员查询失败，重新输入 @ 可重试</span>
      <span v-else-if="!candidates.length" class="muted">未找到匹配的人员</span>
      <button v-for="(person, index) in candidates" :key="person.userId" type="button"
        :class="{ active: index === selected }" @mousedown.prevent @click="choose(person)">
        <strong>{{ person.displayName }}</strong>
        <small>{{ person.departmentName }} · {{ person.userNo }}</small>
      </button>
    </div>
  </div>
</template>

<style scoped>
.comment-composer { position: relative; }
.comment-editor {
  min-height: 86px; padding: 11px 12px; border: 1px solid var(--border); border-radius: 6px;
  background: var(--surface); color: var(--text); white-space: pre-wrap; overflow-wrap: anywhere;
}
.comment-editor:empty::before { content: attr(data-placeholder); color: var(--muted); pointer-events: none; }
.comment-editor:focus { outline: 2px solid var(--accent); outline-offset: 1px; }
.comment-editor :deep(.composer-mention) { color: var(--accent); font-weight: 650; white-space: nowrap; }
.mention-menu {
  position: absolute; inset-block-start: 100%; z-index: 3; margin-block-start: 6px;
  min-width: min(320px, 100%); padding: 6px; border: 1px solid var(--border);
  border-radius: 6px; background: var(--surface); box-shadow: 0 6px 18px #07152922;
}
.mention-menu > span { display: block; padding: 8px; }
.mention-menu button {
  width: 100%; display: flex; justify-content: space-between; align-items: center; gap: 12px;
  padding: 8px; border: none; border-radius: 4px; text-align: left; color: var(--text); background: transparent;
}
.mention-menu button:hover, .mention-menu button.active { background: var(--hover); }
.mention-menu small { color: var(--muted); }
</style>
