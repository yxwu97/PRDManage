<script setup lang="ts">
defineEmits<{ query: []; reset: [] }>()
</script>
<template>
  <form class="surface list-filters" @submit.prevent="$emit('query')">
    <slot />
    <div class="actions filter-actions">
      <button class="button primary" type="submit">查询</button>
      <button class="button" type="button" @click="$emit('reset')">重置</button>
    </div>
  </form>
</template>
