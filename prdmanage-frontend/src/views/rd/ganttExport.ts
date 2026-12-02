import { downloadBlob } from '../../utils/blob'
import { ganttColumns, ganttDate, ganttFontFamily, ganttHeaderHeight, ganttLineHeight, ganttTableWidth } from './ganttModel'
import type { GanttModel, GanttRow } from './ganttModel'

const tones = ['surface', 'text', 'muted', 'accent', 'border', 'subtle', 'success', 'warning', 'danger'] as const
type Palette = Record<typeof tones[number], string>
const titleHeight = 48
const pageMargin = 24
const ns = 'http://www.w3.org/2000/svg'

interface Painter {
  box(x: number, y: number, width: number, height: number, color: string, opacity?: number): void
  path(points: string, color: string, filled?: boolean): void
  text(text: string, x: number, y: number, color: string, bold?: boolean, size?: number): void
  withinRows(offset: number, width: number, height: number, paint: (target: Painter) => void): void
}

const size = (model: GanttModel) => ganttTableWidth + model.width

export function ganttPalette(element: HTMLElement): Palette {
  const style = getComputedStyle(element)
  return Object.fromEntries(tones.map(tone => [tone, style.getPropertyValue(`--${tone}`).trim()])) as Palette
}

function pageHeight(rows: GanttRow[]) {
  return titleHeight + ganttHeaderHeight + rows.reduce((sum, row) => sum + row.height, 0)
}

function pages(model: GanttModel, pageWidth: number, height: number) {
  const chartHeightOnPage = size(model) * (height - 2 * pageMargin) / (pageWidth - 2 * pageMargin)
  const limit = chartHeightOnPage - titleHeight - ganttHeaderHeight - 2
  const result: GanttRow[][] = []
  let current: GanttRow[] = []
  let used = 0
  for (const row of model.rows) {
    if (current.length && used + row.height > limit) {
      result.push(current)
      current = []
      used = 0
    }
    current.push(row)
    used += row.height
  }
  if (current.length || !result.length) result.push(current)
  return result
}

function paintHeader(painter: Painter, model: GanttModel, palette: Palette) {
  painter.text(model.title, 12, 30, palette.text, true, 17)
  painter.box(0, titleHeight, size(model), ganttHeaderHeight, palette.subtle)
  let left = 0
  for (const col of ganttColumns) {
    painter.text(col.name, left + 10, titleHeight + 23, palette.muted, true)
    left += col.width
  }
  for (const tick of model.ticks) {
    painter.text(tick.label, ganttTableWidth + tick.x + 5, titleHeight + 23, palette.muted)
  }
  if (!model.ticks.length) painter.text('待排期', ganttTableWidth + 16, titleHeight + 23, palette.muted)
}

function paintGrid(painter: Painter, model: GanttModel, palette: Palette, rows: GanttRow[], height: number) {
  for (const row of rows) {
    if (!row.task) painter.box(0, row.y, size(model), row.height, palette.subtle)
    painter.box(0, row.y, size(model), 1, palette.border)
  }
  let x = 0
  for (const column of ganttColumns) {
    x += column.width
    painter.box(x, ganttHeaderHeight, 1, height, palette.border)
  }
  for (const tick of model.ticks) painter.box(ganttTableWidth + tick.x, ganttHeaderHeight, 1, height, palette.border)
}

function paintRow(painter: Painter, row: GanttRow, palette: Palette) {
  let x = 10
  const cells = [
    [row.order?.toString() ?? '—'], row.nameLines, row.ownerLines, [row.status],
    [row.task && row.start === null ? '待排期' : ganttDate(row.start)], [ganttDate(row.end)],
  ]
  for (const [index, cell] of cells.entries()) {
    let y = row.y + (row.height - cell.length * ganttLineHeight) / 2 + 13
    const indent = index === 1 && row.task ? 14 : 0
    for (const line of cell) {
      painter.text(line, x + indent, y, index === 3 ? palette[row.tone] : palette.text, !row.task && index === 1, 12)
      y += ganttLineHeight
    }
    x += ganttColumns[index]?.width ?? 0
  }
  if (!row.bar) return
  const barX = ganttTableWidth + row.bar.x
  const tone = palette[row.tone]
  painter.box(barX, row.bar.y, row.bar.width, row.bar.height, tone, row.item ? 0.32 : 1)
  if (row.item && row.progress > 0) painter.box(barX, row.bar.y, row.bar.width * row.progress, row.bar.height, tone)
}

function paintArrows(painter: Painter, model: GanttModel, palette: Palette, rows: GanttRow[]) {
  const first = rows[0]?.y ?? 0
  const last = rows.at(-1)?.y ?? 0
  const positions = new Map(model.rows.map(row => [row.key, row.y]))
  const shift = (points: string) => points.split(' ').map(point => {
    const [x, y] = point.split(',')
    return `${ganttTableWidth + Number(x)},${y}`
  }).join(' ')
  for (const arrow of model.arrows) {
    const from = positions.get(arrow.from) ?? 0
    const to = positions.get(arrow.to) ?? 0
    if (Math.max(from, to) < first || Math.min(from, to) > last) continue
    painter.path(shift(arrow.points), palette.muted)
    painter.path(shift(arrow.head), palette.muted, true)
  }
}

function paintPage(painter: Painter, model: GanttModel, palette: Palette, rows: GanttRow[]) {
  const height = pageHeight(rows)
  painter.box(0, 0, size(model), height, palette.surface)
  paintHeader(painter, model, palette)
  const offset = (rows[0]?.y ?? ganttHeaderHeight) - ganttHeaderHeight
  painter.withinRows(offset, size(model), height, body => {
    paintGrid(body, model, palette, rows, height)
    for (const row of rows) paintRow(body, row, palette)
    paintArrows(body, model, palette, rows)
  })
}

function canvasPainter(ctx: CanvasRenderingContext2D): Painter {
  return {
    box(x, y, width, height, color, opacity = 1) {
      ctx.fillStyle = color
      ctx.globalAlpha = opacity
      ctx.fillRect(x, y, width, height)
      ctx.globalAlpha = 1
    },
    path(points, color, filled = false) {
      ctx.beginPath()
      points.split(' ').forEach((point, index) => {
        const [x, y] = point.split(',').map(Number)
        if (index) ctx.lineTo(x ?? 0, y ?? 0)
        else ctx.moveTo(x ?? 0, y ?? 0)
      })
      ctx.fillStyle = ctx.strokeStyle = color
      ctx.lineWidth = 1.25
      if (filled) ctx.fill()
      else ctx.stroke()
    },
    text(text, x, y, color, bold = false, fontSize = 12) {
      ctx.font = `${bold ? '600 ' : ''}${fontSize}px ${ganttFontFamily}`
      ctx.fillStyle = color
      ctx.fillText(text, x, y)
    },
    withinRows(offset, width, height, paint) {
      ctx.save()
      ctx.beginPath()
      ctx.rect(0, titleHeight + ganttHeaderHeight, width, height - titleHeight - ganttHeaderHeight)
      ctx.clip()
      ctx.translate(0, titleHeight - offset)
      paint(canvasPainter(ctx))
      ctx.restore()
    },
  }
}

function renderCanvas(model: GanttModel, palette: Palette, rows: GanttRow[]) {
  const canvas = document.createElement('canvas')
  const width = size(model)
  const height = pageHeight(rows)
  const ratio = Math.min(2, 16384 / width, 16384 / height, Math.sqrt(16_000_000 / (width * height)))
  canvas.width = Math.ceil(width * ratio)
  canvas.height = Math.ceil(height * ratio)
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('无法生成甘特图，当前浏览器不支持图像渲染。')
  ctx.scale(ratio, ratio)
  paintPage(canvasPainter(ctx), model, palette, rows)
  return canvas
}

function blobFromCanvas(canvas: HTMLCanvasElement, type: 'image/png' | 'image/jpeg'): Promise<Blob> {
  return new Promise((resolve, reject) => canvas.toBlob(blob => {
    if (blob) resolve(blob)
    else reject(new Error('甘特图文件生成失败。'))
  }, type, 0.95))
}

export async function exportGanttPng(model: GanttModel, palette: Palette, filename: string) {
  const image = await blobFromCanvas(renderCanvas(model, palette, model.rows), 'image/png')
  downloadBlob(image, `${filename}.png`)
}

interface PageImage {
  width: number
  height: number
  image: ArrayBuffer
}

function pdfPage(writer: PdfWriter, image: PageImage, pageNumber: number, width: number, height: number) {
  const page = 3 + pageNumber * 3
  const scale = Math.min((width - 2 * pageMargin) / image.width, (height - 2 * pageMargin) / image.height)
  const w = image.width * scale
  const h = image.height * scale
  const transform = `${w.toFixed(3)} 0 0 ${h.toFixed(3)} ${pageMargin} ${(height - pageMargin - h).toFixed(3)}`
  const content = `q\n${transform} cm\n/Chart Do\nQ\n`
  writer.object(page, `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${width} ${height}] /Resources << /XObject << /Chart ${page + 2} 0 R >> >> /Contents ${page + 1} 0 R >>`)
  writer.object(page + 1, `<< /Length ${content.length} >>\nstream\n${content}endstream`)
  writer.object(page + 2, `<< /Type /XObject /Subtype /Image /Width ${image.width} /Height ${image.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${image.image.byteLength} >>\nstream\n`,
    image.image)
}

class PdfWriter {
  private readonly encoder = new TextEncoder()
  private readonly parts: ArrayBuffer[] = []
  private readonly offsets = [0]
  private length = 0

  constructor() {
    this.append('%PDF-1.4\n')
    this.append(new Uint8Array([37, 226, 227, 207, 211, 10]).buffer)
  }

  private append(value: string | ArrayBuffer) {
    const bytes = typeof value === 'string' ? this.encoder.encode(value).buffer : value
    this.parts.push(bytes)
    this.length += bytes.byteLength
  }

  object(index: number, body: string, image?: ArrayBuffer) {
    this.offsets[index] = this.length
    this.append(`${index} 0 obj\n${body}`)
    if (image) {
      this.append(image)
      this.append('\nendstream')
    }
    this.append('\nendobj\n')
  }

  finish() {
    const start = this.length
    this.append(`xref\n0 ${this.offsets.length}\n0000000000 65535 f \n`)
    for (const offset of this.offsets.slice(1)) this.append(`${String(offset).padStart(10, '0')} 00000 n \n`)
    this.append(`trailer\n<< /Size ${this.offsets.length} /Root 1 0 R >>\nstartxref\n${start}\n%%EOF\n`)
    return new Blob(this.parts, { type: 'application/pdf' })
  }
}

export async function exportGanttPdf(model: GanttModel, palette: Palette, filename: string) {
  const width = Math.max(842, Math.min(1728, Math.ceil(size(model) * 0.8)))
  const height = Math.round(width * 595 / 842)
  const sections = pages(model, width, height)
  const writer = new PdfWriter()
  writer.object(1, '<< /Type /Catalog /Pages 2 0 R >>')
  const children = sections.map((_, index) => `${3 + index * 3} 0 R`).join(' ')
  writer.object(2, `<< /Type /Pages /Kids [${children}] /Count ${sections.length} >>`)
  for (const [index, rows] of sections.entries()) {
    const canvas = renderCanvas(model, palette, rows)
    const { width: imageWidth, height: imageHeight } = canvas
    const blob = await blobFromCanvas(canvas, 'image/jpeg')
    canvas.width = 0
    pdfPage(writer, { width: imageWidth, height: imageHeight, image: await blob.arrayBuffer() }, index, width, height)
  }
  downloadBlob(writer.finish(), `${filename}.pdf`)
}

function svgElement<K extends keyof SVGElementTagNameMap>(parent: SVGElement, tag: K, attributes: Record<string, string | number>) {
  const element = parent.ownerDocument.createElementNS(ns, tag)
  for (const [name, value] of Object.entries(attributes)) element.setAttribute(name, String(value))
  parent.appendChild(element)
  return element
}

function svgPainter(parent: SVGElement, identifier: string): Painter {
  return {
    box(x, y, width, height, color, opacity = 1) {
      svgElement(parent, 'rect', { x, y, width, height, fill: color, opacity })
    },
    path(points, color, filled = false) {
      if (filled) svgElement(parent, 'polygon', { points, fill: color })
      else svgElement(parent, 'polyline', { points, fill: 'none', stroke: color, 'stroke-width': 1.25 })
    },
    text(text, x, y, color, bold = false, fontSize = 12) {
      const element = svgElement(parent, 'text', { x, y, fill: color, 'font-size': fontSize, 'font-weight': bold ? 600 : 400 })
      element.textContent = text
    },
    withinRows(offset, width, height, paint) {
      const clip = svgElement(parent, 'clipPath', { id: identifier })
      const y = titleHeight + ganttHeaderHeight
      svgElement(clip, 'rect', { x: 0, y, width, height: height - y })
      const viewport = svgElement(parent, 'g', { 'clip-path': `url(#${identifier})` })
      const body = svgElement(viewport, 'g', { transform: `translate(0 ${titleHeight - offset})` })
      paint(svgPainter(body, identifier))
    },
  }
}

function setupPrint(printDocument: Document, model: GanttModel, palette: Palette) {
  printDocument.title = model.title
  const styles = printDocument.createElement('style')
  styles.textContent = `@page { size: A4 landscape; margin: 10mm; }
    body { margin: 0; print-color-adjust: exact; -webkit-print-color-adjust: exact; }
    svg { display: block; width: 100%; height: auto; font-family: ${ganttFontFamily}; break-inside: avoid; }
    svg + svg { break-before: page; }`
  printDocument.head.append(styles)
  for (const [index, rows] of pages(model, 842, 595).entries()) {
    const svg = printDocument.createElementNS(ns, 'svg')
    svg.setAttribute('viewBox', `0 0 ${size(model)} ${pageHeight(rows)}`)
    printDocument.body.append(svg)
    paintPage(svgPainter(svg, `gantt-page-${index}`), model, palette, rows)
  }
}

export function printGantt(model: GanttModel, palette: Palette) {
  const frame = document.createElement('iframe')
  frame.title = '甘特图打印'
  frame.style.cssText = 'position:fixed;left:-9999px;top:0;width:1px;height:1px;border:0'
  document.body.append(frame)
  const printWindow = frame.contentWindow
  const printDocument = frame.contentDocument
  if (!printWindow || !printDocument) {
    frame.remove()
    throw new Error('无法打开打印预览。')
  }
  try {
    setupPrint(printDocument, model, palette)
    printWindow.addEventListener('afterprint', () => frame.remove(), { once: true })
    printWindow.print()
  } catch (error) {
    frame.remove()
    throw error
  }
}
