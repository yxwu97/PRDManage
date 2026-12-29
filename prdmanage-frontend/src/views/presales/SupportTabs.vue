<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { supportLabels, supportTab } from '../../api/supportTypes'

const route = useRoute()
const current = supportTab(route.query.tab)
const nav = ref<HTMLElement>()

onMounted(() => {
  const selected = nav.value?.querySelector<HTMLElement>('.chosen')
  if (nav.value && selected && nav.value.scrollWidth > nav.value.clientWidth) {
    nav.value.scrollLeft = selected.offsetLeft - (nav.value.clientWidth - selected.offsetWidth) / 2
  }
})
</script>

<template>
  <nav ref="nav" class="support-tabs" aria-label="技术支持分类">
    <RouterLink v-for="(label, key) in supportLabels" :key="key" custom v-slot="{ href, navigate }"
      :to="{ name: 'presales-supports', query: { tab: key, from: route.query.from } }"
    >
      <a :href="href" :aria-current="current === key ? 'page' : undefined" :class="{ chosen: current === key }"
        @click="navigate">{{ label }}</a>
    </RouterLink>
  </nav>
</template>

<style scoped>
.support-tabs {
  position: relative;
  display: flex;
  overflow-x: auto;
  border-bottom: 1px solid var(--border);
  margin: 12px 0;
}
.support-tabs a {
  flex: none;
  padding: 10px 18px;
  color: inherit;
  text-decoration: none;
  border-bottom: 3px solid transparent;
}
.support-tabs .chosen, .support-tabs a:hover {
  color: var(--accent);
  border-bottom-color: currentColor;
}
.support-tabs .chosen { font-weight: 600; }
.support-tabs a:focus-visible { outline: 2px solid var(--accent); outline-offset: -2px; }
</style>
