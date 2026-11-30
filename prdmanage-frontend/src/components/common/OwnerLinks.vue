<script setup lang="ts">
import type { EntityId } from '../../utils/decimalString'

defineProps<{ owners: { userId: EntityId; displayName: string }[] }>()
defineEmits<{ select: [id: EntityId] }>()
</script>

<template>
  <template v-if="owners.length">
    <template v-for="(owner, index) in owners" :key="owner.userId">
      <span v-if="index > 0" aria-hidden="true">、</span><button class="text-button owner-link" type="button"
        @click="$emit('select', owner.userId)">{{ owner.displayName }}</button>
    </template>
  </template>
  <template v-else>—</template>
</template>

<style scoped>
.owner-link { max-width: 100%; white-space: normal; overflow-wrap: anywhere; text-align: start; }
</style>
