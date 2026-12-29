<script setup lang="ts">
import { ref } from 'vue'
import { supportLabels, type SupportWorkflow } from '../../api/supportTypes'
import OaSyncSettingsForm from './OaSyncSettingsForm.vue'
import OaSchedulePanel from './OaSchedulePanel.vue'

const workflow = ref<SupportWorkflow>('SER01')
const options: SupportWorkflow[] = ['COM04', 'SER01', 'BSAL05', 'SER02']
</script>

<template>
  <div class="oa-settings">
    <OaSchedulePanel />
    <OaSyncSettingsForm mode="issue" title="需求与 Bug 同步配置（BSCM04）" />
    <label class="filter-field">技术支持同步类型
      <select v-model="workflow">
        <option v-for="code in options" :key="code" :value="code">{{ supportLabels[code] }}（{{ code }}）</option>
      </select>
    </label>
    <OaSyncSettingsForm :key="workflow" mode="presales" :workflow-type="workflow" :title="supportLabels[workflow] + '同步配置（' + workflow + '）'" />
  </div>
</template>

<style scoped>
.oa-settings { display: grid; grid-template-columns: minmax(0,1fr); gap: 16px; }
</style>
