<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { taskApi, type ActiveTaskSummary } from '../../api/rd'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'

const props = defineProps<{ refreshKey: number; active?: keyof ActiveTaskSummary }>()
const emit = defineEmits<{ apply: [keyof ActiveTaskSummary] }>()
const stats = ref<ActiveTaskSummary>()
const loading = ref(false)
const failure = ref('')
const cards = [
  { key: 'activeProjectCount', label: '在研发项目数量' },
  { key: 'activeTaskCount', label: '在研任务数量' },
  { key: 'completedTaskCount', label: '任务完成数量' },
  { key: 'uncompletedTaskCount', label: '未完成数量' },
  { key: 'overdueTaskCount', label: '超期数量' },
] as const
let sequence = 0

async function load() {
  const request = ++sequence
  failure.value = ''
  loading.value = true
  try {
    const data = await taskApi.summary()
    if (request === sequence) stats.value = data
  } catch (error) {
    if (request === sequence) failure.value = describeError(error)
  } finally {
    if (request === sequence) loading.value = false
  }
}

watch(() => props.refreshKey, load, { immediate: true })
onScopeDispose(() => { sequence++ })
</script>

<template>
  <section aria-label="在研统计" :aria-busy="loading">
    <LoadFeedback :loading="loading" :failure="failure" @retry="load">
      <div v-if="stats" class="overview-cards">
        <button v-for="card in cards" :key="card.key" class="surface overview-card" type="button"
          :aria-pressed="active === card.key" @click="emit('apply', card.key)">
          <span>{{ card.label }}</span>
          <strong :class="{ late: card.key === 'overdueTaskCount' && stats[card.key] > 0 }">{{ stats[card.key] }}</strong>
        </button>
      </div>
    </LoadFeedback>
  </section>
</template>

<style scoped src="../overview/overview.css"></style>
