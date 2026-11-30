<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { databaseApi, type TableListResult } from '../../../api/database'
import DatabaseSchemaPanel from './DatabaseSchemaPanel.vue'
import DatabaseDataPanel from './DatabaseDataPanel.vue'
import DatabaseStatusPanel from './DatabaseStatusPanel.vue'
import { useDatabaseRequest } from './useDatabaseRequest'
import './database.css'

const tabs = [
  { key: 'schema', label: '表结构与说明' },
  { key: 'data', label: '数据查看' },
  { key: 'status', label: '运行状态监测' },
] as const

type ViewerTab = typeof tabs[number]['key']
const route = useRoute()
const router = useRouter()
const { data: tableList, pending, error, load } = useDatabaseRequest<TableListResult>()
const tab = computed(() => tabs.find(item => item.key === route.query.tab)?.key ?? 'schema')
const table = computed(() => typeof route.query.table === 'string' && route.query.table
  ? route.query.table
  : tableList.value?.items[0]?.tableName ?? '')

function loadTables() {
  void load(signal => databaseApi.listTables(undefined, signal))
}

function switchTab(target: ViewerTab, tableName = table.value) {
  if (target === tab.value && tableName === table.value) return
  void router.push({ query: { ...route.query, tab: target, table: tableName || undefined } })
}

function moveTab(event: KeyboardEvent, index: number) {
  const positions: Record<string, number> = {
    ArrowLeft: (index + tabs.length - 1) % tabs.length,
    ArrowRight: (index + 1) % tabs.length,
    Home: 0,
    End: tabs.length - 1,
  }
  const next = positions[event.key]
  if (next === undefined) return
  event.preventDefault()
  switchTab(tabs[next].key)
  const current = event.currentTarget as HTMLButtonElement
  current.parentElement?.querySelectorAll('button')[next]?.focus()
}

watch(tableList, (list) => {
  if (list && table.value && typeof route.query.table !== 'string' && tab.value !== 'status') {
    void router.replace({ query: { ...route.query, tab: tab.value, table: table.value } })
  }
})
onMounted(loadTables)
</script>

<template>
  <div class="db-viewer">
    <header class="surface db-viewer-bar">
      <div class="db-tabs" role="tablist" aria-label="数据库查看视图">
        <button v-for="(item, index) in tabs" :id="'db-tab-' + item.key" :key="item.key"
          type="button" role="tab" aria-controls="db-panel" :aria-selected="tab === item.key"
          :tabindex="tab === item.key ? 0 : -1" @click="switchTab(item.key)" @keydown="moveTab($event, index)">
          {{ item.label }}
        </button>
      </div>
      <span v-if="tableList" class="db-current" aria-label="当前数据库">
        当前库 <code>{{ tableList.databaseName }}</code>
      </span>
    </header>
    <div id="db-panel" role="tabpanel" :aria-labelledby="'db-tab-' + tab">
      <DatabaseStatusPanel v-if="tab === 'status'" @show-schema="switchTab('schema', $event)"
        @show-data="switchTab('data', $event)" />
      <p v-else-if="pending" class="surface db-message" role="status">正在加载数据表…</p>
      <div v-else-if="error" class="surface db-message" role="alert">
        <p class="inline-error">{{ error.message }}</p>
        <button type="button" class="button" @click="loadTables">重试加载数据表</button>
      </div>
      <template v-else-if="tableList">
        <DatabaseSchemaPanel v-if="tab === 'schema'" :tables="tableList" :table="table"
          @select="switchTab('schema', $event)" @show-data="switchTab('data')" />
        <DatabaseDataPanel v-else :tables="tableList.items" :table="table"
          @select="switchTab('data', $event)" @show-schema="switchTab('schema')" />
      </template>
    </div>
  </div>
</template>
