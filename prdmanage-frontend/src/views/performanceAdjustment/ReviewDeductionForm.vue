<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import type { ReviewAdjustmentDetail, AdjustmentReceipt } from '../../api/monthlyReview'
import { deduction } from './adjustments'
import { useAdjustmentChange } from './useAdjustmentChange'

const props = defineProps<{
  stale?: boolean; row: ReviewAdjustmentDetail; operation: 'SET' | 'RESTORE'; revision: string; periodVersion: string
}>()
const emit = defineEmits<{ saved: [AdjustmentReceipt]; cancel: []; refresh: []; busy: [boolean] }>()
const description = ref('')
const amount = ref(String(props.row.effectiveDeduction ?? ''))
const field = ref<HTMLElement>()
const { pending, conflict, failure, save } = useAdjustmentChange(props.row.month,
  result => emit('saved', result), busy => emit('busy', busy))

function submit() {
  const { row, operation, revision, periodVersion } = props
  if (props.stale || !row.inputId || row.originalDeduction == null || !row.actions?.includes(operation)) return
  const command = { userId: row.userId, indicator: row.indicator, version: row.version, revision, periodVersion,
    inputId: row.inputId, description: description.value.trim() }
  if (!command.description) {
    failure.value = '请填写调整说明'
    return
  }
  if (operation === 'RESTORE') return save({ ...command, operation })
  const fixedDeduction = Number(amount.value)
  if (!/^\d+(?:\.\d{1,2})?$/.test(amount.value.trim()) || fixedDeduction > row.originalDeduction) {
    failure.value = '最终扣分须在 0 至 ' + row.originalDeduction + ' 分之间，最多两位小数'
    return
  }
  return save({ ...command, operation, fixedDeduction })
}
onMounted(() => nextTick(() => field.value?.querySelector<HTMLElement>('input, textarea')?.focus()))
</script>
<template>
  <form @submit.prevent="submit">
    <fieldset ref="field" :disabled="pending || conflict || stale">
      <legend>{{ operation === 'RESTORE' ? '恢复规则值' : '修改最终扣分' }}</legend>
      <p v-if="operation === 'RESTORE'">取消本条核定，本版将按规则{{ deduction(row.originalDeduction) }}，后续核算随逾期天数更新。</p>
      <template v-else>
        <label class="form-field">最终扣分
          <input v-model="amount" inputmode="decimal" required maxlength="12" placeholder="请输入非负数" />
        </label>
        <p class="muted">可填 0 至 {{ row.originalDeduction }} 分，最多两位小数。0 表示免扣，后续核算保留核定值。</p>
      </template>
      <label class="form-field">调整说明
        <textarea v-model="description" required rows="3" maxlength="500" placeholder="填写本次调整原因" />
      </label>
    </fieldset>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <footer class="form-actions">
      <button type="button" class="button" :disabled="pending" @click="emit('cancel')">取消</button>
      <button v-if="conflict" type="button" class="button primary" @click="emit('refresh')">刷新清单</button>
      <button v-else class="button primary" :disabled="pending || stale">{{ operation === 'RESTORE' ? '确认恢复' : '保存调整' }}</button>
    </footer>
  </form>
</template>
<style scoped>
fieldset { min-width: 0; display: grid; gap: 10px; padding: 14px; border: 1px solid var(--border); }
p { margin: 0; }
</style>
