<script setup lang="ts">
import { computed } from 'vue'
import { PAGE_SIZES } from '../../composables/useListState'

const props = defineProps<{ total: number | string; pageNum: number; pageSize: number; disabled?: boolean }>()
const emit = defineEmits<{ page: [number]; size: [number] }>()
const count = computed(() => {
  if (typeof props.total === 'number') return Math.max(1, Math.ceil(props.total / props.pageSize))
  const pageSize = BigInt(props.pageSize)
  const last = (BigInt(props.total) + pageSize - 1n) / pageSize
  // The database viewer API accepts signed int page numbers.
  return Math.max(1, Number(last > 2147483647n ? 2147483647n : last))
})
const current = computed(() => Math.min(count.value, Math.max(1, props.pageNum)))
const pages = computed(() => {
  const last = count.value
  const page = current.value
  if (last <= 7) return Array.from({ length: last }, (_, index) => index + 1)
  const start = page <= 4 ? 2 : Math.min(page - 1, last - 4)
  const end = page >= last - 3 ? last - 1 : Math.max(page + 1, 5)
  return [
    1,
    ...(start > 2 ? ['before'] : []),
    ...Array.from({ length: end - start + 1 }, (_, index) => start + index),
    ...(end < last - 1 ? ['after'] : []),
    last,
  ]
})
</script>
<template>
  <footer class="list-pager">
    <div class="list-pager-summary">
      <span>共 {{ total }} 条</span>
      <select class="page-size" :value="pageSize" :disabled="disabled" aria-label="每页数量"
        @change="emit('size', Number(($event.target as HTMLSelectElement).value))">
        <option v-for="size in PAGE_SIZES" :key="size" :value="size">{{ size }} 条/页</option>
      </select>
    </div>
    <nav class="list-pager-pages" aria-label="分页">
      <button type="button" class="button icon-button" title="上一页" aria-label="上一页"
        :disabled="disabled || current === 1" @click="emit('page', current - 1)">‹</button>
      <template v-for="page in pages" :key="page">
        <button v-if="typeof page === 'number'" type="button" class="button icon-button"
          :class="{ active: page === current }" :aria-current="page === current ? 'page' : undefined"
          :disabled="disabled" @click="emit('page', page)">{{ page }}</button>
        <span v-else class="list-pager-gap" aria-hidden="true">…</span>
      </template>
      <button type="button" class="button icon-button" title="末页" aria-label="末页"
        :disabled="disabled || current === count" @click="emit('page', count)">›</button>
    </nav>
  </footer>
</template>
