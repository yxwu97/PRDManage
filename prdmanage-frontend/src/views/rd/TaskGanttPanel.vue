<script setup lang="ts">
import { computed, onMounted, onScopeDispose, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { allPages, projectApi, type Project, type RdGanttGraph, type Task, type TaskPackage } from '../../api/rd'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'
import { exportGanttPdf, exportGanttPng, ganttPalette, printGantt } from './ganttExport'
import { buildGanttModel, ganttColumns, ganttDate, ganttFontFamily, ganttHeaderHeight, ganttTableWidth } from './ganttModel'
import type { GanttMode, GanttRow, GanttScale } from './ganttModel'

const props = defineProps<{ mode: GanttMode; projectId?: string | null; packageId?: string | null; lockedProjectId?: string | null }>()
const emit = defineEmits<{
  'update:mode': [GanttMode]
  'update:projectId': [string | null]
  'update:packageId': [string | null]
  'select-task': [Task]
  'select-package': [TaskPackage]
}>()

const scales: Record<GanttScale, string> = { DAY: '日', WEEK: '周', MONTH: '月' }
const scale = ref<GanttScale>('WEEK')
const projects = shallowRef<Project[]>([])
const graph = shallowRef<RdGanttGraph | null>(null)
const projectFailure = ref('')
const graphFailure = ref('')
const loadingProjects = ref(false)
const loadingGraph = ref(false)
const retry = ref(0)
const exporting = ref(false)
const exportFailure = ref('')
const panel = useTemplateRef('panel')
const measurement = document.createElement('canvas').getContext('2d')
if (measurement) measurement.font = `13px ${ganttFontFamily}`
let disposed = false

const displayMode = computed({ get: () => props.mode, set: value => emit('update:mode', value) })
const currentProjectId = computed(() => props.lockedProjectId || props.projectId)
const projectSelection = computed({ get: () => props.projectId || '', set: value => emit('update:projectId', value || null) })
const packageSelection = computed({ get: () => props.packageId || '', set: value => emit('update:packageId', value || null) })
const projectOptions = computed(() => {
  const selected = graph.value?.project
  if (!selected || projects.value.some(item => item.id === selected.id)) return projects.value
  return [selected, ...projects.value]
})
const packages = computed(() => graph.value?.packages ?? [])
const selectedPackage = computed(() => props.mode === 'PACKAGE' ? packages.value.find(item => item.id === props.packageId) : undefined)
const model = computed(() => {
  if (!graph.value || (props.mode === 'PACKAGE' && !selectedPackage.value)) return null
  return buildGanttModel(graph.value, scale.value, text => measurement?.measureText(text).width ?? text.length * 13, selectedPackage.value)
})
const emptyText = computed(() => {
  if (!currentProjectId.value) return '请选择研发项目。'
  if (props.mode === 'PROJECT') return '该项目暂无可展示的研发任务或任务包。'
  if (!packages.value.length) return '该项目暂无可展示的任务包。'
  return props.packageId ? '当前项目没有所选任务包。' : '请选择研发任务包。'
})

async function loadProjects() {
  loadingProjects.value = true
  projectFailure.value = ''
  try {
    const options = await allPages(params => projectApi.list(params))
    if (!disposed) projects.value = options
  } catch (error) {
    if (!disposed) projectFailure.value = describeError(error)
  } finally {
    if (!disposed) loadingProjects.value = false
  }
}

async function loadGraph(projectId: string, signal: AbortSignal) {
  loadingGraph.value = true
  try {
    const value = await projectApi.gantt(projectId, undefined, signal)
    if (!signal.aborted) graph.value = value
  } catch (error) {
    if (!signal.aborted) graphFailure.value = describeError(error)
  } finally {
    if (!signal.aborted) loadingGraph.value = false
  }
}

function selectRow(row: GanttRow) {
  if (row.task) emit('select-task', row.task)
  else if (row.item) emit('select-package', row.item)
}

async function output(format: 'png' | 'pdf' | 'print') {
  const current = model.value
  if (!current || !panel.value || exporting.value) return
  const palette = ganttPalette(panel.value)
  const filename = current.title.replace(/[<>:"/\\|?*]/g, ' ').slice(0, 120)
  exporting.value = true
  exportFailure.value = ''
  try {
    if (format === 'print') printGantt(current, palette)
    else if (format === 'png') await exportGanttPng(current, palette, filename)
    else await exportGanttPdf(current, palette, filename)
  } catch (error) {
    exportFailure.value = describeError(error)
  } finally {
    exporting.value = false
  }
}

watch([currentProjectId, retry], ([id], _, onCleanup) => {
  const context = new AbortController()
  onCleanup(() => context.abort())
  graph.value = null
  graphFailure.value = ''
  exportFailure.value = ''
  loadingGraph.value = false
  if (id) void loadGraph(id, context.signal)
}, { immediate: true })
onMounted(() => {
  if (!props.lockedProjectId) void loadProjects()
})
onScopeDispose(() => { disposed = true })
</script>

<template>
  <section ref="panel" class="surface gantt-panel" aria-label="研发任务甘特图">
    <div class="actions gantt-toolbar">
      <label class="gantt-control">展示方式
        <select v-model="displayMode">
          <option value="PROJECT">按研发项目</option><option value="PACKAGE">按单个任务包</option>
        </select>
      </label>
      <label v-if="!lockedProjectId" class="gantt-control">研发项目
        <select v-model="projectSelection" :aria-busy="loadingProjects">
          <option value="">{{ loadingProjects ? '正在加载研发项目…' : '请选择研发项目' }}</option>
          <option v-for="project in projectOptions" :key="project.id" :value="project.id">{{ project.name }} · {{ project.projectNo }}</option>
        </select>
      </label>
      <label v-if="mode === 'PACKAGE'" class="gantt-control">研发任务包
        <select v-model="packageSelection" :disabled="!currentProjectId || loadingGraph">
          <option value="">请选择研发任务包</option>
          <option v-for="item in packages" :key="item.id" :value="item.id">{{ item.name }} · {{ item.packageNo }}</option>
        </select>
      </label>
      <label class="gantt-control">时间刻度
        <select v-model="scale">
          <option v-for="(label, value) in scales" :key="value" :value="value">{{ label }}</option>
        </select>
      </label>
      <div class="actions gantt-output">
        <button class="button" type="button" :disabled="!model?.rows.length || exporting" @click="output('print')">打印</button>
        <button class="button" type="button" :disabled="!model?.rows.length || exporting" @click="output('pdf')">导出 PDF</button>
        <button class="button" type="button" :disabled="!model?.rows.length || exporting" @click="output('png')">导出图片</button>
      </div>
    </div>
    <p v-if="projectFailure" class="inline-error gantt-feedback" role="alert">
      {{ projectFailure }} <button class="text-button" type="button" @click="loadProjects">重新加载项目</button>
    </p>
    <p v-if="exportFailure" class="inline-error gantt-feedback" role="alert">{{ exportFailure }}</p>
    <LoadFeedback :loading="loadingGraph" :failure="graphFailure" :empty="!model?.rows.length" :empty-text="emptyText" @retry="retry++">
      <div v-if="model" class="gantt-scroll" tabindex="0" :aria-label="model.title">
        <div class="gantt-chart" :style="{ gridTemplateColumns: `${ganttTableWidth}px ${model.width}px` }">
          <table class="gantt-table" :style="{ width: `${ganttTableWidth}px` }">
            <colgroup><col v-for="column in ganttColumns" :key="column.name" :style="{ width: `${column.width}px` }" /></colgroup>
            <thead><tr :style="{ height: `${ganttHeaderHeight}px` }"><th v-for="column in ganttColumns" :key="column.name" scope="col">{{ column.name }}</th></tr></thead>
            <tbody>
              <tr v-for="row in model.rows" :key="row.key" :class="{ 'gantt-group': !row.task }" :style="{ height: `${row.height}px` }">
                <td class="mono">{{ row.order ?? '—' }}</td>
                <td class="table-name gantt-name" :class="{ 'gantt-child': row.task }">
                  <button v-if="row.task || row.item" class="text-button" type="button" @click="selectRow(row)">
                    <span v-for="(line, index) in row.nameLines" :key="index" class="gantt-line">{{ line }}</span>
                  </button>
                  <span v-else>{{ row.name }}</span>
                </td>
                <td><span v-for="(line, index) in row.ownerLines" :key="index" class="gantt-line">{{ line }}</span></td>
                <td :style="{ color: `var(--${row.tone})` }">{{ row.status }}</td>
                <td class="table-date">{{ row.task && row.start === null ? '待排期' : ganttDate(row.start) }}</td>
                <td class="table-date">{{ ganttDate(row.end) }}</td>
              </tr>
            </tbody>
          </table>
          <svg :width="model.width" :height="model.height" :viewBox="`0 0 ${model.width} ${model.height}`" class="gantt-axis"
            role="group" aria-label="研发任务时间轴">
            <rect class="axis-shade" :width="model.width" :height="ganttHeaderHeight" />
            <g v-for="row in model.rows" :key="row.key">
              <rect v-if="!row.task" class="axis-shade" :y="row.y" :width="model.width" :height="row.height" />
              <line class="axis-grid" :x2="model.width" :y1="row.y" :y2="row.y" />
            </g>
            <g v-for="tick in model.ticks" :key="tick.key">
              <line class="axis-grid" :x1="tick.x" :x2="tick.x" :y2="model.height" />
              <text class="axis-label" :x="tick.x + 5" y="23">{{ tick.label }}</text>
            </g>
            <text v-if="!model.ticks.length" class="axis-label" x="16" y="23">待排期</text>
            <g v-for="row in model.rows" :key="row.key">
              <g v-if="row.bar" class="gantt-bar" role="button" tabindex="0" :aria-label="row.name"
                :style="{ fill: `var(--${row.tone})` }" @click="selectRow(row)" @keydown.enter.prevent="selectRow(row)" @keydown.space.prevent="selectRow(row)">
                <title>{{ row.name }} · {{ ganttDate(row.start) }} 至 {{ ganttDate(row.end) }}</title>
                <rect :x="row.bar.x" :y="row.bar.y" :width="row.bar.width" :height="row.bar.height" rx="3" :opacity="row.item ? .32 : 1" />
                <rect v-if="row.item && row.progress > 0" :x="row.bar.x" :y="row.bar.y" :width="row.bar.width * row.progress" :height="row.bar.height" rx="3" />
              </g>
            </g>
            <g v-for="arrow in model.arrows" :key="arrow.key" class="gantt-arrow" aria-hidden="true">
              <polyline :points="arrow.points" /><polygon :points="arrow.head" />
            </g>
          </svg>
        </div>
      </div>
    </LoadFeedback>
  </section>
</template>

<style scoped>
.gantt-panel { min-width: 0; container-type: inline-size; }
.gantt-toolbar { padding: 14px 16px; align-items: end; }
.gantt-control { display: grid; gap: 5px; min-width: 0; font-size: 13px; }
.gantt-control select { max-width: min(265px, 75vw); text-overflow: ellipsis; }
.gantt-output { margin-inline-start: auto; }
.gantt-feedback { margin: 0 16px 12px; }
.gantt-scroll { overflow: auto; border-top: 1px solid var(--border); }
.gantt-chart { display: grid; width: max-content; }
.gantt-table { table-layout: fixed; background: var(--surface); border-inline-end: 1px solid var(--border); }
@container (min-width: 900px) { .gantt-table { position: sticky; left: 0; z-index: 1; } }
.gantt-table th, .gantt-table td { padding: 0 9px; line-height: 17px; }
.gantt-table td { overflow-wrap: anywhere; }
.gantt-table .gantt-name { width: auto; min-width: 0; max-width: 204px; }
.gantt-name .text-button { line-height: inherit; padding: 0; }
.gantt-table td.gantt-child { padding-inline-start: 23px; }
.gantt-line { display: block; min-height: 17px; }
.gantt-group { background: var(--subtle); }
.gantt-group .gantt-name { font-weight: 600; }
.gantt-axis { display: block; background: var(--surface); }
.axis-grid { stroke: var(--border); }
.axis-shade { fill: var(--subtle); }
.axis-label { fill: var(--muted); font-size: 12px; }
.gantt-bar { cursor: pointer; }
.gantt-bar:focus-visible rect, .gantt-bar:hover rect { stroke: var(--text); }
.gantt-arrow { pointer-events: none; }
.gantt-arrow polyline { stroke: var(--muted); stroke-width: 1.25; fill: none; }
.gantt-arrow polygon { fill: var(--muted); }
</style>
