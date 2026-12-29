<script setup lang="ts">
import ListPager from './ListPager.vue'
import LoadFeedback from './LoadFeedback.vue'
defineProps<{ title: string; headingId?: string; total: number; pageNum: number; pageSize: number; loading?: boolean; failure?: string; alwaysShowTable?: boolean; emptyText?: string }>()
defineEmits<{ retry: []; page: [number]; size: [number] }>()
</script>
<template>
  <section class="surface table-surface">
    <header class="table-heading">
      <h2 :id="headingId" :tabindex="headingId ? -1 : undefined">{{ title }}</h2>
      <div v-if="$slots.actions" class="actions"><slot name="actions" /></div>
    </header>
    <LoadFeedback preserve :loading="loading" :failure="failure" :empty="!alwaysShowTable && total === 0" :empty-text="emptyText" @retry="$emit('retry')">
      <div class="table-scroll"><slot /></div>
    </LoadFeedback>
    <ListPager :total="total" :page-num="pageNum" :page-size="pageSize" @page="$emit('page', $event)" @size="$emit('size', $event)" />
  </section>
</template>
