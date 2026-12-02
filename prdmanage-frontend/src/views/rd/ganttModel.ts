import type { RdGanttGraph, Task, TaskPackage } from '../../api/rd'
import { taskStatuses } from './presentation'

export type GanttMode = 'PROJECT' | 'PACKAGE'
export type GanttScale = 'DAY' | 'WEEK' | 'MONTH'

export const ganttColumns = [
  { name: '序号', width: 60 }, { name: '任务包 / 任务', width: 204 },
  { name: '责任人', width: 104 }, { name: '状态', width: 76 },
  { name: '开始日期', width: 98 }, { name: '完成日期', width: 98 },
] as const
export const ganttTableWidth = ganttColumns.reduce((width, column) => width + column.width, 0)
export const ganttHeaderHeight = 36
export const ganttLineHeight = 17
export const ganttFontFamily = 'system-ui, "PingFang SC", "Microsoft YaHei", sans-serif'

const daysInMs = 86_400_000
const axisPadding = 16
const barHeight = 15

type Tone = 'accent' | 'muted' | 'success' | 'warning' | 'danger'
const taskTone = {
  NOT_STARTED: 'muted', IN_PROGRESS: 'accent', ON_HOLD: 'warning', COMPLETED: 'success', CANCELLED: 'danger',
} as const

interface Dates { start: number | null; end: number | null }
interface GanttBar { x: number; y: number; width: number; height: number }
interface RowSource extends Dates {
  key: string
  name: string
  owner: string
  status: string
  order: number | null
  tone: Tone
  progress: number
  task?: Task
  item?: TaskPackage
}
export interface GanttRow extends RowSource {
  y: number
  height: number
  nameLines: string[]
  ownerLines: string[]
  bar: GanttBar | null
}
export interface GanttArrow {
  key: string
  from: string
  to: string
  points: string
  head: string
}
export interface GanttTick { key: number; x: number; label: string }
export interface GanttModel {
  title: string
  width: number
  height: number
  ticks: GanttTick[]
  rows: GanttRow[]
  arrows: GanttArrow[]
}

function day(value: string | null) {
  if (!value) return null
  const time = Date.parse(value + 'T00:00:00Z')
  return Number.isFinite(time) ? time / daysInMs : null
}

export function ganttDate(value: number | null) {
  return value === null ? '—' : new Date(value * daysInMs).toISOString().slice(0, 10)
}

function predecessors(task: Task) {
  return task.predecessorTaskIds === '0' ? [] : task.predecessorTaskIds.split(',')
}

function taskDates(task: Task, tasks: Map<string, Task>, projectStart: number | null): Dates {
  let precedingEnd = -Infinity
  for (const id of predecessors(task)) {
    const preceding = tasks.get(id)
    if (!preceding) continue
    precedingEnd = Math.max(precedingEnd, day(preceding.plannedEndDate) ?? -Infinity, day(preceding.actualEndDate) ?? -Infinity)
  }
  const end = day(task.plannedEndDate) ?? day(task.actualEndDate)
  const start = day(task.plannedStartDate) ?? day(task.actualStartDate)
    ?? (Number.isFinite(precedingEnd) ? precedingEnd : null) ?? end ?? projectStart
  return { start, end: end ?? start }
}

function taskRow(task: Task, dates: Dates): RowSource {
  return {
    ...dates, key: `task-${task.id}`, name: task.name, owner: task.ownerNames || '—',
    status: taskStatuses[task.status], order: task.sortOrder, tone: taskTone[task.status], progress: 1, task,
  }
}

function dateExtent(rows: Dates[]) {
  let first = Infinity
  let last = -Infinity
  for (const row of rows) {
    for (const value of [row.start, row.end]) {
      if (value === null) continue
      first = Math.min(first, value)
      last = Math.max(last, value)
    }
  }
  return { start: first === Infinity ? null : first, end: last === -Infinity ? null : last }
}

function packageRow(item: TaskPackage, children: RowSource[]): RowSource {
  const extent = dateExtent(children)
  return {
    key: `package-${item.id}`, name: item.name, owner: item.issuedByName || '—', status: `${item.completedCount} / ${item.taskCount}`,
    order: null, tone: 'accent', progress: item.taskCount ? item.completedCount / item.taskCount : 0, item,
    start: extent.start ?? day(item.issuedOn), end: extent.end ?? day(item.dueDate) ?? day(item.issuedOn),
  }
}

function graphRows(graph: RdGanttGraph, singlePackage?: TaskPackage) {
  const tasks = new Map(graph.tasks.map(task => [task.id, task]))
  const packets = new Map<string | null, RowSource[]>()
  const visiblePackages = new Set(graph.packages.map(item => item.id))
  const projectStart = day(graph.project.startDate)
  for (const task of graph.tasks) {
    if (singlePackage && task.packageId !== singlePackage.id) continue
    const packageId = task.packageId && visiblePackages.has(task.packageId) ? task.packageId : null
    const rows = packets.get(packageId) ?? []
    rows.push(taskRow(task, taskDates(task, tasks, projectStart)))
    packets.set(packageId, rows)
  }
  const rows: RowSource[] = []
  for (const item of singlePackage ? [singlePackage] : graph.packages) {
    const children = packets.get(item.id) ?? []
    rows.push(packageRow(item, children))
    for (const child of children) rows.push(child)
  }
  const looseTasks = packets.get(null) ?? []
  if (looseTasks.length) {
    rows.push({ key: 'independent', name: '独立任务', owner: '—', status: '—', order: null, tone: 'muted', progress: 0, start: null, end: null })
    for (const task of looseTasks) rows.push(task)
  }
  return rows
}

function firstTick(start: number, scale: GanttScale) {
  if (scale === 'DAY') return start
  const date = new Date(start * daysInMs)
  if (scale === 'WEEK') return start - (date.getUTCDay() + 6) % 7
  date.setUTCDate(1)
  return date.getTime() / daysInMs
}

function nextTick(start: number, scale: GanttScale, count: number) {
  if (scale !== 'MONTH') return start + count * (scale === 'WEEK' ? 7 : 1)
  const date = new Date(start * daysInMs)
  date.setUTCMonth(date.getUTCMonth() + count)
  return date.getTime() / daysInMs
}

function timeline(rows: RowSource[], scale: GanttScale) {
  const extent = dateExtent(rows)
  if (extent.start === null || extent.end === null) return { width: 480, ticks: [], x: () => axisPadding }
  const unitDays = { DAY: 1, WEEK: 7, MONTH: 30 }[scale]
  const start = firstTick(extent.start, scale)
  const stride = Math.max(1, Math.ceil((extent.end - start + 1) / (unitDays * 150)))
  const starts: number[] = []
  let end = start
  while (end <= extent.end) {
    starts.push(end)
    end = nextTick(end, scale, stride)
  }
  const width = Math.max(480, starts.length * 80 + 2 * axisPadding)
  const x = (value: number) => axisPadding + (value - start) / (end - start) * (width - 2 * axisPadding)
  const ticks = starts.map(value => ({
    key: value, x: x(value), label: scale === 'MONTH' ? ganttDate(value).slice(0, 7) : ganttDate(value).slice(5),
  }))
  return { width, ticks, x }
}

function wrapLabel(value: string, available: number, measure: (text: string) => number) {
  const lines: string[] = []
  for (const paragraph of value.split(/\r?\n/)) {
    let line = ''
    for (const char of paragraph) {
      if (line && measure(line + char) > available) {
        lines.push(line)
        line = ''
      }
      line += char
    }
    lines.push(line)
  }
  return lines
}

function positionRows(source: RowSource[], x: (value: number) => number, measure: (text: string) => number) {
  let y = ganttHeaderHeight
  return source.map(row => {
    const nameLines = wrapLabel(row.name, ganttColumns[1].width - (row.task ? 34 : 20), measure)
    const ownerLines = wrapLabel(row.owner, ganttColumns[2].width - 20, measure)
    const height = Math.max(36, Math.max(nameLines.length, ownerLines.length) * ganttLineHeight + 12)
    const bar = row.start === null ? null : {
      x: x(row.start), y: y + (height - barHeight) / 2,
      width: Math.max(4, x(Math.max(row.start, row.end ?? row.start) + 1) - x(row.start)), height: barHeight,
    }
    const result = { ...row, y, height, nameLines, ownerLines, bar }
    y += height
    return result
  })
}

function arrow(from: GanttRow, to: GanttRow, width: number): GanttArrow | null {
  if (!from.bar || !to.bar) return null
  const x1 = from.bar.x + from.bar.width
  const x2 = to.bar.x
  const y1 = from.bar.y + from.bar.height / 2
  const y2 = to.bar.y + to.bar.height / 2
  const turn = Math.min(width - 3, x1 + Math.max(8, (x2 - x1) / 2))
  const headBase = x2 - Math.sign(x2 - turn || 1) * 6
  return {
    key: `${from.key}-${to.key}`, from: from.key, to: to.key,
    points: `${x1},${y1} ${turn},${y1} ${turn},${y2} ${x2},${y2}`,
    head: `${x2},${y2} ${headBase},${y2 - 3} ${headBase},${y2 + 3}`,
  }
}

function dependencyArrows(rows: GanttRow[], width: number) {
  const tasks = new Map(rows.flatMap(row => row.task ? [[row.task.id, row] as const] : []))
  return rows.flatMap(row => row.task ? predecessors(row.task).flatMap(id => {
    const previous = tasks.get(id)
    const path = previous && arrow(previous, row, width)
    return path ? [path] : []
  }) : [])
}

export function buildGanttModel(graph: RdGanttGraph, scale: GanttScale, measure: (text: string) => number,
  singlePackage?: TaskPackage): GanttModel {
  const source = graphRows(graph, singlePackage)
  const { width, ticks, x } = timeline(source, scale)
  const rows = positionRows(source, x, measure)
  const last = rows.at(-1)
  return {
    title: `${graph.project.name}${singlePackage ? ' · ' + singlePackage.name : ''} 研发任务甘特图`,
    height: last ? last.y + last.height : ganttHeaderHeight,
    width, ticks, rows, arrows: dependencyArrows(rows, width),
  }
}
