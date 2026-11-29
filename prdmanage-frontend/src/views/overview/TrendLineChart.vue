<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'

interface Series {
  key: string
  label: string
  values: number[]
  details?: string[]
}

const props = defineProps<{
  caption: string
  labels: { label: string; axisLabel: string }[]
  series: Series[]
  unit: string
  showLatest?: boolean
}>()

const colors = ['--accent', '--success', '--warning', '--danger', '--muted', '--text']
const strokes = ['none', '8 4', '2 4', '10 4 2 4']
const chartHeight = 202
const top = 12
const bottom = 172
const plot = ref<HTMLElement>()
const width = ref(720)
const pointerIndex = ref<number>()
const keyboardIndex = ref<number>()
const keyboardHint = useId()
let observer: ResizeObserver | undefined

const scale = computed(() => {
  const largest = Math.max(1, ...props.series.flatMap(line => line.values))
  const idealStep = largest / 4
  const magnitude = 10 ** Math.max(0, Math.floor(Math.log10(idealStep)))
  const step = ([1, 2, 5, 10].find(value => value * magnitude >= idealStep) ?? 10) * magnitude
  const ceiling = Math.ceil(largest / step) * step
  return { ceiling, ticks: Array.from({ length: ceiling / step + 1 }, (_, index) => index * step) }
})
const left = computed(() => Math.max(32, String(scale.value.ceiling).length * 7 + 12))
const plotWidth = computed(() => Math.max(1, width.value - left.value - 12))
const last = computed(() => Math.max(0, props.labels.length - 1))
const active = computed(() => Math.min(last.value, pointerIndex.value ?? keyboardIndex.value ?? last.value))
const labelIndexes = computed(() => {
  if (!last.value) return [0]
  const intervals = Math.min(last.value, Math.max(1, Math.floor(plotWidth.value / 72)))
  return Array.from({ length: intervals + 1 }, (_, index) => Math.round(index * last.value / intervals))
})
const lines = computed(() => props.series.map((series, index) => {
  const points = series.values.map((value, period) => [x(period), y(value)])
  const colorIndex = index % colors.length
  const strokeIndex = (Math.floor(index / colors.length) + (colorIndex === 1 ? 1 : 0)) % strokes.length
  return {
    ...series,
    points: points.map(point => point.join(',')).join(' '),
    color: `var(${colors[colorIndex]})`,
    dash: strokes[strokeIndex],
  }
}))

function x(index: number) {
  return left.value + plotWidth.value * (last.value ? index / last.value : .5)
}
function y(value: number) {
  return bottom - (bottom - top) * value / scale.value.ceiling
}
function readPoint(line: Series, index: number) {
  const detail = line.details?.[index]
  return [detail, line.values[index] + ' ' + props.unit].filter(Boolean).join(' · ')
}
function movePointer(event: PointerEvent) {
  if (event.pointerType === 'touch' || !last.value) return
  const bounds = (event.currentTarget as SVGSVGElement).getBoundingClientRect()
  const position = (event.clientX - bounds.left) * width.value / bounds.width
  const index = Math.round((position - left.value) / plotWidth.value * last.value)
  pointerIndex.value = Math.max(0, Math.min(last.value, index))
}
function moveFocus(event: KeyboardEvent) {
  const index = active.value
  const directions: Record<string, number> = { ArrowLeft: index - 1, ArrowRight: index + 1, Home: 0, End: last.value }
  if (!Object.hasOwn(directions, event.key)) return
  event.preventDefault()
  pointerIndex.value = undefined
  keyboardIndex.value = Math.max(0, Math.min(last.value, directions[event.key]))
}

onMounted(() => {
  observer = new ResizeObserver(([entry]) => {
    const measured = Math.floor(entry.contentRect.width)
    if (measured > 0) width.value = measured
  })
  if (plot.value) observer.observe(plot.value)
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <div v-if="labels.length" class="trend-line-chart">
    <ul class="trend-legend" aria-label="图例">
      <li v-for="line in lines" :key="line.key">
        <svg width="24" height="12" aria-hidden="true">
          <line x1="1" x2="23" y1="6" y2="6" :stroke="line.color" :stroke-dasharray="line.dash" stroke-width="2" />
          <circle cx="12" cy="6" r="2.5" :fill="line.color" />
        </svg>
        <span>{{ line.label }}</span>
        <strong v-if="showLatest">{{ line.values[last] }} {{ unit }}</strong>
      </li>
    </ul>
    <div class="trend-current">
      <strong>{{ labels[active].label }}</strong>
      <dl>
        <div v-for="line in lines" :key="line.key">
          <dt>{{ line.label }}</dt>
          <dd>{{ readPoint(line, active) }}</dd>
        </div>
      </dl>
    </div>
    <div ref="plot" class="trend-plot" role="group" :aria-label="caption" :aria-describedby="keyboardHint" tabindex="0"
      @keydown="moveFocus">
      <svg :viewBox="`0 0 ${width} ${chartHeight}`" aria-hidden="true"
        @pointermove="movePointer" @pointerleave="pointerIndex = undefined">
        <g v-for="tick in scale.ticks" :key="tick">
          <line class="trend-grid" :x1="left" :x2="left + plotWidth" :y1="y(tick)" :y2="y(tick)" />
          <text :x="left - 8" :y="y(tick)" text-anchor="end" dominant-baseline="middle">{{ tick }}</text>
        </g>
        <line class="trend-indicator" :x1="x(active)" :x2="x(active)" :y1="top" :y2="bottom" />
        <g v-for="line in lines" :key="line.key">
          <polyline class="trend-line" :data-series-key="line.key" :points="line.points" :stroke="line.color"
            :stroke-dasharray="line.dash" />
          <circle v-for="(value, index) in line.values" :key="index" :cx="x(index)" :cy="y(value)"
            :r="index === active ? 4 : 2" :fill="index === active ? 'var(--surface)' : line.color"
            :stroke="line.color" :stroke-width="index === active ? 2 : 0" />
        </g>
        <text v-for="index in labelIndexes" :key="index" :x="x(index)" :y="bottom + 22"
          :text-anchor="last === 0 ? 'middle' : index === 0 ? 'start' : index === last ? 'end' : 'middle'">
          {{ labels[index].axisLabel }}
        </text>
      </svg>
    </div>
    <div class="chart-sr-only">
      <p :id="keyboardHint">使用左右方向键查看相邻日期，Home 和 End 键跳到首尾。</p>
      <p aria-live="polite" aria-atomic="true">
        <template v-if="keyboardIndex !== undefined">
          {{ labels[Math.min(last, keyboardIndex)].label }}
          <span v-for="line in lines" :key="line.key">{{ line.label }}，{{ readPoint(line, Math.min(last, keyboardIndex)) }}。</span>
        </template>
      </p>
      <table>
        <caption>{{ caption }}（单位为{{ unit }}）</caption>
        <thead><tr><th scope="col">日期</th><th v-for="line in lines" :key="line.key" scope="col">{{ line.label }}</th></tr></thead>
        <tbody>
          <tr v-for="(label, index) in labels" :key="label.label">
            <th scope="row">{{ label.label }}</th>
            <td v-for="line in lines" :key="line.key">{{ readPoint(line, index) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>

<style scoped>
.chart-sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
.trend-legend, .trend-current dl { margin: 0; padding: 0; }
.trend-legend { display: flex; flex-wrap: wrap; gap: 6px 16px; color: var(--muted); margin-block: 8px; }
.trend-legend li { display: flex; align-items: center; gap: 6px; min-width: 0; }
.trend-legend svg { flex: none; }
.trend-legend span, .trend-current dt { overflow-wrap: anywhere; }
.trend-legend strong, .trend-current dd { font-variant-numeric: tabular-nums; color: var(--text); }
.trend-legend strong { white-space: nowrap; }
.trend-current { padding: 8px 10px; background: var(--subtle); border-radius: 4px; font-size: 12px; }
.trend-current dl { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 250px), 1fr)); gap: 3px 14px; margin-top: 4px; }
.trend-current dl > div { display: flex; flex-wrap: wrap; align-items: baseline; gap: 3px 6px; min-width: 0; }
.trend-current dt { color: var(--muted); }
.trend-current dd { margin: 0; overflow-wrap: anywhere; }
.trend-plot { margin-top: 5px; border-radius: 4px; }
.trend-plot:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
.trend-plot svg { width: 100%; height: 202px; display: block; }
.trend-plot text { fill: var(--muted); font-size: 11px; font-variant-numeric: tabular-nums; }
.trend-grid { stroke: var(--border); }
.trend-indicator { stroke: var(--muted); stroke-dasharray: 2 4; }
.trend-line { fill: none; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
</style>
