<script setup lang="ts">
import OaSyncSettingsForm from './OaSyncSettingsForm.vue'
</script>

<template>
  <div class="oa-settings">
    <OaSyncSettingsForm mode="issue" title="需求与 Bug 同步配置（BSCM04）" />
    <OaSyncSettingsForm mode="presales" title="售前技术支持同步配置（SER01）" />
  </div>
</template>

<style scoped>
.oa-settings { display: grid; gap: 16px; }
</style>
