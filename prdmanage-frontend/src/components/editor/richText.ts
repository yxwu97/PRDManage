import { isDecimalString } from '../../utils/decimalString'

const allowed = new Set([
  'a', 'b', 'blockquote', 'br', 'code', 'dd', 'div', 'dl', 'dt', 'em', 'h1', 'h2', 'h3', 'hr',
  'i', 'img', 'li', 'ol', 'p', 'pre', 'q', 's', 'small', 'span', 'strike', 'strong', 'sub', 'sup',
  'u', 'ul',
])
const dropped = new Set(['script', 'style', 'iframe', 'object', 'embed', 'svg', 'math', 'template', 'form', 'textarea', 'noscript', 'link', 'meta'])
const previewPath = /^\/api\/files\/([1-9][0-9]{0,18})\/preview$/

function imageId(node: Element) {
  const value = node.getAttribute('data-file-id') ?? previewPath.exec(node.getAttribute('src') ?? '')?.[1]
  return isDecimalString(value) && value !== '0' ? value : undefined
}

function clean(node: Node, target: Node, mode: 'storage' | 'display') {
  const owner = target.ownerDocument ?? document
  if (node.nodeType === Node.TEXT_NODE) {
    target.appendChild(owner.createTextNode(node.textContent ?? ''))
    return
  }
  if (!(node instanceof Element) || node.namespaceURI !== 'http://www.w3.org/1999/xhtml') return
  const tag = node.localName
  if (dropped.has(tag)) return
  if (!allowed.has(tag)) {
    for (const child of node.childNodes) clean(child, target, mode)
    return
  }
  const element = owner.createElement(tag)
  if (tag === 'img') {
    const id = imageId(node)
    if (!id) return
    for (const key of ['alt', 'title']) {
      const text = node.getAttribute(key)
      if (text) element.setAttribute(key, text)
    }
    if (mode === 'storage') element.setAttribute('src', `/api/files/${id}/preview`)
    else element.dataset.fileId = id
  } else if (tag === 'a') {
    const href = node.getAttribute('href')
    if (href && /^(?:https?:\/\/|mailto:)/i.test(href)) {
      element.setAttribute('href', href)
      element.setAttribute('rel', 'nofollow noopener noreferrer')
      if (mode === 'display') element.setAttribute('target', '_blank')
    }
  }
  target.appendChild(element)
  for (const child of node.childNodes) clean(child, element, mode)
}

function parse(html: string) {
  const template = document.createElement('template')
  template.innerHTML = html
  return template.content
}

export function displayFragment(html: string) {
  const fragment = document.createDocumentFragment()
  for (const child of parse(html).childNodes) clean(child, fragment, 'display')
  return fragment
}

export function serializeRichText(element: HTMLElement) {
  const template = document.createElement('template')
  for (const child of element.childNodes) clean(child, template.content, 'storage')
  return template.innerHTML
}

export function richImageIds(html: string): string[] {
  const ids = [...parse(html).querySelectorAll('img')].map(imageId)
  return [...new Set(ids.filter((id): id is string => !!id))]
}
