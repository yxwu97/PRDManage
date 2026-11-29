<script setup lang="ts">
defineProps<{ loading?: boolean; failure?: string; empty?: boolean; emptyText?: string }>()
defineEmits<{ retry: [] }>()
</script>
<template>
  <div v-if="loading" class="load-feedback" role="status">正在加载…</div>
  <div v-else-if="failure" class="load-feedback">
    <p role="alert">{{ failure }}</p>
    <button type="button" class="button" @click="$emit('retry')">重试</button>
  </div>
  <div v-else-if="empty" class="load-feedback">{{ emptyText ?? '暂无匹配记录' }}</div>
  <slot v-else />
</template>
