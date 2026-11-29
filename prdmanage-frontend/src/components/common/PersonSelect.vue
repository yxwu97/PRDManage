<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { computed, ref } from 'vue'
import { userApi, type UserOption } from '../../api/system'
import { describeError } from '../../composables/useFormFeedback'

type PersonOption = UserOption & { status?: string }
const props = defineProps<{
  id?: string; seed?: PersonOption; descriptionId?: string; teleported?: boolean; includeInactive?: boolean
}>()
const selection = defineModel<string | null>({ required: true })
const loaded = ref<PersonOption[]>([])
const error = ref('')
const pending = ref(false)
let request = 0
const options = computed(() => {
  const combined = new Map(loaded.value.map(person => [person.userId, person]))
  if (props.seed && !combined.has(props.seed.userId)) combined.set(props.seed.userId, props.seed)
  return [...combined.values()]
})
function label(person: PersonOption) {
  const status = person.status === 'DISABLED' ? '已停用' : ''
  return [person.displayName, person.departmentName, person.userNo, props.includeInactive ? status : ''].filter(Boolean).join(' · ')
}
async function search(term: string) {
  const sequence = ++request
  pending.value = true
  error.value = ''
  try {
    const data = await userApi.options(term, props.includeInactive)
    if (request === sequence) loaded.value = data.items
  } catch (failure) {
    if (request === sequence) error.value = describeError(failure)
  } finally {
    if (request === sequence) pending.value = false
  }
}
</script>

<template>
  <ElSelect :id="id" :model-value="selection ?? ''" clearable filterable remote :remote-method="search"
    :teleported="teleported ?? true" :loading="pending" :no-data-text="error || '没有找到匹配人员'" placeholder="搜索姓名或用户号"
    :aria-describedby="descriptionId"
    @update:model-value="value => { selection = value || null }">
    <ElOption v-for="person in options" :key="person.userId" :label="label(person)" :value="person.userId" />
  </ElSelect>
</template>
