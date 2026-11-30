<script setup lang="ts">
import { onScopeDispose, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { IssueRanking, ProductDimension, ProjectDimension, RankingRow, RankingSort } from '../../api/analytics'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError } from '../../composables/useFormFeedback'

const props = defineProps<{
  title: string
  dimensions: Record<string, string>
  dimension: ProjectDimension | ProductDimension
  sortBy: RankingSort
  loadRanking: () => Promise<IssueRanking>
  refreshKey: number
  targetRoute?: 'issues' | 'presales-supports'
}>()
const emit = defineEmits<{ dimension: [value: string]; sort: [value: RankingSort]; loaded: [date: string] }>()
const route = useRoute()
const ranking = ref<IssueRanking>()
const loading = ref(false)
const failure = ref('')
let generation = 0

const columns = [
  { sort: 'TOTAL', field: 'totalCount', label: '历史总数量' },
  { sort: 'LAST_YEAR', field: 'lastYearCount', label: '近一年数量' },
  { sort: 'LAST_3_MONTHS', field: 'last3MonthsCount', label: '近 3 个月数量' },
] as const
const filterNames = {
  INTEGRATION_PROJECT: 'integrationProjectId', RD_PROJECT: 'rdProjectId', HARDWARE_PRODUCT: 'productId',
  SOFTWARE_PRODUCT: 'softwareProductId', DEVICE_MODEL: 'deviceModelId',
} as const
const inactiveLabels = {
  INTEGRATION_PROJECT: '已归档', RD_PROJECT: '已归档', HARDWARE_PRODUCT: '已停用',
  SOFTWARE_PRODUCT: '已停用', DEVICE_MODEL: '已停产或下架',
} as const

async function load() {
  const request = ++generation
  loading.value = true
  failure.value = ''
  try {
    const result = await props.loadRanking()
    if (request !== generation) return
    ranking.value = result
    emit('loaded', result.businessDate)
  } catch (error) {
    if (request === generation) failure.value = describeError(error)
  } finally {
    if (request === generation) loading.value = false
  }
}

function rankingLink(row: RankingRow, data: IssueRanking) {
  const proposedFrom = data.sortBy === 'LAST_YEAR' ? data.lastYearFrom
    : data.sortBy === 'LAST_3_MONTHS' ? data.last3MonthsFrom : undefined
  return { name: props.targetRoute ?? 'issues', query: { [filterNames[props.dimension]]: row.targetId, proposedFrom,
    proposedTo: proposedFrom ? data.businessDate : undefined, from: route.fullPath } }
}

watch(() => [props.dimension, props.sortBy, props.refreshKey], load, { immediate: true })
onScopeDispose(() => { generation++ })
</script>

<template>
  <section class="surface ranking-card" :aria-label="title">
    <header class="ranking-heading">
      <h2>{{ title }}</h2>
      <div class="actions ranking-switches" role="group" aria-label="统计维度">
        <button v-for="(label, option) in dimensions" :key="option" class="button" type="button"
          :aria-pressed="option === dimension" @click="emit('dimension', option)">{{ label }}</button>
      </div>
      <div class="actions ranking-switches" role="group" aria-label="排行排序">
        <button v-for="column in columns" :key="column.sort" class="button" type="button"
          :aria-pressed="column.sort === sortBy" @click="emit('sort', column.sort)">{{ column.label }}</button>
      </div>
    </header>
    <LoadFeedback :loading="loading" :failure="failure" :empty="!ranking?.items.length" @retry="load">
      <div v-if="ranking" class="table-scroll">
        <table :aria-label="title">
          <thead><tr>
            <th class="place" scope="col">排名</th><th class="number" scope="col">编号</th>
            <th class="table-name" scope="col">名称</th>
            <th v-for="column in columns" :key="column.sort" class="metric" scope="col"
              :class="{ ranked: column.sort === sortBy }" :aria-sort="column.sort === sortBy ? 'descending' : undefined">{{ column.label }}</th>
          </tr></thead>
          <tbody><tr v-for="(row, index) in ranking.items" :key="row.targetId">
            <td class="place">{{ index + 1 }}</td><td class="mono number">{{ row.targetNo }}</td>
            <td class="table-name">
              <RouterLink class="text-button" :to="rankingLink(row, ranking)">{{ row.targetName }}</RouterLink>
              <small v-if="row.secondaryLabel || row.archivedOrDisabled">{{
                [row.secondaryLabel, row.archivedOrDisabled ? inactiveLabels[dimension] : null].filter(Boolean).join(' · ')
              }}</small>
            </td>
            <td v-for="column in columns" :key="column.sort" class="metric" :class="{ ranked: column.sort === sortBy }">{{ row[column.field] }}</td>
          </tr></tbody>
        </table>
      </div>
    </LoadFeedback>
  </section>
</template>

<style scoped>
.ranking-card { min-width: 0; max-width: 714px; overflow: hidden; }
.ranking-heading { display: grid; gap: 10px; padding: 14px 16px; }
.ranking-heading h2 { margin: 0; font-size: 15px; }
.ranking-switches { gap: 5px; }
.ranking-switches .button { min-height: 30px; padding: 4px 9px; font-size: 12px; }
.ranking-switches .button[aria-pressed=true] { border-color: var(--accent); color: var(--accent); background: var(--hover); }
table { table-layout: fixed; min-width: 450px; }
th, td { padding: 9px 8px; vertical-align: top; }
.place { width: 48px; text-align: center; }
.number { width: 96px; overflow-wrap: anywhere; }
th.table-name, td.table-name { width: auto; min-width: 0; max-width: 360px; }
.table-name > .text-button, .table-name > small { display: block; max-width: 360px; }
.table-name > small { margin-top: 2px; color: var(--muted); }
.metric { width: 70px; text-align: right; white-space: normal; font-variant-numeric: tabular-nums; }
.ranked { color: var(--accent); font-weight: 650; background: var(--hover); }
tr:hover td.ranked { background: var(--hover); }
</style>
