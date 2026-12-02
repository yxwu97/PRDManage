<script setup lang="ts">
import ListPager from './ListPager.vue'
import LoadFeedback from './LoadFeedback.vue'
defineProps<{ title: string; total: number; pageNum: number; pageSize: number; loading?: boolean; failure?: string; alwaysShowTable?: boolean }>()
defineEmits<{ retry: []; page: [number]; size: [number] }>()
</script>
<template>
  <section class="surface table-surface">
    <header class="table-heading">
      <h2>{{ title }}</h2>
      <div v-if="$slots.actions" class="actions"><slot name="actions" /></div>
    </header>
    <LoadFeedback :loading="loading" :failure="failure" :empty="!alwaysShowTable && total === 0" @retry="$emit('retry')">
      <div class="table-scroll"><slot /></div>
    </LoadFeedback>
    <ListPager :total="total" :page-num="pageNum" :page-size="pageSize" @page="$emit('page', $event)" @size="$emit('size', $event)" />
  </section>
</template>
