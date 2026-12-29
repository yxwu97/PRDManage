<script setup lang="ts">
import { computed } from 'vue'
import type { Indicator, ReviewEvent } from '../../../api/monthlyReview'
import { eventChanged, eventKinds } from './reviewEvents'

const props = defineProps<{ indicator: Indicator; original?: ReviewEvent; disabled?: boolean; requireDescription?: boolean }>()
const event = defineModel<ReviewEvent>({ required: true })
const single = computed(() => props.indicator === 'PROPOSAL' || event.value.kind === 'PRAISE')
const needsDescription = computed(() => props.requireDescription || eventChanged(event.value, props.original))
</script>

<template>
  <fieldset class="event-fields" :disabled="disabled">
    <label class="form-field">事件类型
      <select v-model="event.kind" required @change="event.recognizedPoints = null; event.quantity = 1">
        <option v-for="(name, key) in eventKinds[indicator]" :value="key" :key="key">{{ name }}</option>
      </select>
    </label>
    <label class="form-field">次数
      <input v-model.number="event.quantity" type="number" required min="1" step="1" max="2147483647" :readonly="single" />
    </label>
    <label v-if="single" class="form-field">认定分值
      <input v-model.number="event.recognizedPoints" type="number" step="0.01" :min="indicator === 'PROPOSAL' ? 0 : 2" max="5" required />
    </label>
    <label class="form-field">提供部门
      <input v-model="event.provider" :maxlength="Math.max(100, original?.provider.length ?? 0)" required />
    </label>
    <label class="form-field">依据编号
      <input v-model="event.evidenceRef" :maxlength="Math.max(200, original?.evidenceRef.length ?? 0)" required />
    </label>
    <label class="form-field wide">事项说明
      <textarea v-model="event.description" rows="2" maxlength="500" :required="needsDescription" :placeholder="event.kind === 'PRAISE' ? '请填写书面表扬的加分原因' : '新增或修改时请填写说明'" />
    </label>
  </fieldset>
</template>

<style scoped>
.event-fields { border: 0; margin: 0; padding: 0; min-width: 0; display: grid; gap: 12px; grid-template-columns: repeat(auto-fit, minmax(min(205px, 100%), 1fr)); }
.form-field { min-width: 0; }
.form-field > * { width: 100%; min-width: 0; }
.wide { grid-column: 1 / -1; }
</style>
