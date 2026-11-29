<script setup lang="ts">
import { useRoute } from 'vue-router'
const route = useRoute()
</script>
<template>
  <div class="surface home-panel">
    <h2>{{ route.meta.title }}</h2>
    <p>{{ route.meta.message }}</p>
    <RouterLink class="button" to="/">返回工作台</RouterLink>
  </div>
</template>
