import { onBeforeUnmount, ref } from 'vue'
import { fileApi } from '../../api/file'

export function useRichImages() {
  const failed = ref(false)
  let host: HTMLElement | null = null
  const images = new Map<string, { controller: AbortController; url?: string }>()
  function refresh(element: HTMLElement) {
    host = element
    const nodes = [...element.querySelectorAll<HTMLImageElement>('img[data-file-id]')]
    const ids = new Set(nodes.map(node => node.dataset.fileId!))
    for (const [id, image] of images) {
      if (!ids.has(id)) {
        image.controller.abort()
        if (image.url) URL.revokeObjectURL(image.url)
        images.delete(id)
      }
    }
    for (const node of nodes) {
      const id = node.dataset.fileId!
      const image = images.get(id)
      if (image?.url) node.src = image.url
      if (image) continue
      const controller = new AbortController()
      const next: { controller: AbortController; url?: string } = { controller }
      images.set(id, next)
      void fileApi.preview(id, controller.signal).then(blob => {
        if (controller.signal.aborted) return
        next.url = URL.createObjectURL(blob)
        for (const current of host?.querySelectorAll<HTMLImageElement>('img[data-file-id]') ?? []) {
          if (current.dataset.fileId === id) current.src = next.url
        }
      }).catch(() => {
        if (!controller.signal.aborted) failed.value = true
      })
    }
  }
  onBeforeUnmount(() => {
    for (const image of images.values()) {
      image.controller.abort()
      if (image.url) URL.revokeObjectURL(image.url)
    }
    images.clear()
    host = null
  })
  return { failed, refresh }
}
