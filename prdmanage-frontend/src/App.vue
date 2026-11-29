<script setup lang="ts">
import { RouterView } from 'vue-router'
import { useNotice } from './composables/useNotice'
const { notice, dismiss } = useNotice()
</script>
<template>
  <RouterView v-slot="{ Component, route }">
    <component :is="Component" :key="route.meta.public ? route.path : 'workspace'" />
  </RouterView>
  <div v-if="notice" class="toast" role="status">
    <span>{{ notice }}</span>
    <button class="text-button" aria-label="关闭提示" @click="dismiss">×</button>
  </div>
</template>
