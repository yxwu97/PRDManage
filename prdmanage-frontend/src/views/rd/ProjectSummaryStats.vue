<script setup lang="ts">
import type { Project } from '../../api/rd'
import { projectTaskMetrics, projectTaskQuery, type ProjectTaskMetric } from './presentation'

const props = defineProps<{
  project: Project
  canViewTasks: boolean
  showActive: boolean
  status: string
  overdue: boolean
}>()
const emit = defineEmits<{ select: [ProjectTaskMetric] }>()
const groups = [projectTaskMetrics.slice(0, 4), projectTaskMetrics.slice(4)]

function active(metric: ProjectTaskMetric) {
  const query = projectTaskQuery(metric)
  return props.showActive && props.status === (query.status ?? '') && props.overdue === (query.overdue === 'true')
}
</script>

<template>
  <section class="project-progress" aria-label="项目任务统计">
    <dl v-for="(group, index) in groups" :key="index" class="progress-group">
      <div v-for="metric in group" :key="metric.key" class="progress-metric">
        <dt>{{ metric.label }}</dt>
        <dd class="mono">
          <button v-if="canViewTasks && project[metric.key] > 0" type="button" class="text-button mono"
            :class="{ current: active(metric), overdue: metric.key === 'overdueCount' }"
            :aria-label="`${metric.label} ${project[metric.key]} 条`" :aria-pressed="active(metric)"
            @click="emit('select', metric)">{{ project[metric.key] }}</button>
          <template v-else>{{ project[metric.key] }}</template>
        </dd>
      </div>
    </dl>
  </section>
</template>

<style scoped>
.project-progress { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 16px; }
.progress-group { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin: 0; padding: 10px 12px; border: 1px solid var(--border); border-radius: 8px; }
.progress-metric { display: grid; gap: 4px; min-width: 0; text-align: center; }
.progress-metric dt { color: var(--muted); font-size: 13px; }
.progress-metric dd { margin: 0; font-weight: 600; }
.progress-metric button { padding-inline: 6px; }
.progress-metric .current { border-radius: 4px; background: var(--subtle); text-decoration: underline; }
.progress-metric .overdue { color: var(--danger); }
@media (max-width: 920px) { .project-progress { grid-template-columns: minmax(0, 1fr); } }
</style>
