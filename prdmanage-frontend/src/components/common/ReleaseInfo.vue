<script setup lang="ts">
import { ref } from 'vue'
import { version, releaseInfo } from '../../../package.json'
import { formatTime } from '../../utils/format'
import ModalPanel from './ModalPanel.vue'

const open = ref(false)
</script>

<template>
  <button type="button" class="text-button release-link" aria-haspopup="dialog"
    :aria-label="'查看 v' + version + ' 版本说明'" @click="open = true">v{{ version }}</button>
  <ModalPanel v-model="open" :title="'PRDManage v' + version">
    <p class="release-date">发布时间 <time :datetime="releaseInfo.releasedAt">{{ formatTime(releaseInfo.releasedAt) }}（北京时间）</time></p>
    <h3>更新内容</h3>
    <ul class="release-notes"><li v-for="change in releaseInfo.changes" :key="change">{{ change }}</li></ul>
  </ModalPanel>
</template>

<style scoped>
.release-link { font-size: 12px; white-space: nowrap; font-variant-numeric: tabular-nums; }
.release-date { color: var(--muted); font-weight: normal; }
.release-notes { padding-inline-start: 1.5em; line-height: 1.7; font-weight: normal; }
</style>
