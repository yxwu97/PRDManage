<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import 'element-plus/es/components/select/style/css'
import 'element-plus/es/components/option/style/css'
import { computed, onScopeDispose, ref, watch } from 'vue'
import { userApi, type UserOption } from '../../api/system'
import { describeError } from '../../composables/useFormFeedback'
import { useSessionStore } from '../../stores/session'
import { getKnownPerson, rememberPeople } from './personOptionCache'

type PersonOption = UserOption & { status?: string }
const props = defineProps<{
  id?: string; seed?: PersonOption; descriptionId?: string; teleported?: boolean; includeInactive?: boolean
}>()
const selection = defineModel<string | null>({ required: true })
const session = useSessionStore()
const loaded = ref<PersonOption[]>([])
const exact = ref<PersonOption>()
const error = ref('')
const resolving = ref(false)
const searching = ref(false)
const unavailable = ref(false)
let searchSequence = 0
let exactSequence = 0

const options = computed(() => {
  const combined = new Map<string, PersonOption>()
  if (props.seed) combined.set(props.seed.userId, props.seed)
  const id = selection.value
  const cached = id ? getKnownPerson(id) : undefined
  if (exact.value && exact.value.userId === id) combined.set(id, exact.value)
  if (cached) combined.set(cached.userId, cached)
  for (const person of loaded.value) {
    if (person.userNo || !combined.get(person.userId)?.userNo) combined.set(person.userId, person)
  }
  return [...combined.values()]
})

const selectedLabel = computed(() => {
  const person = options.value.find(option => option.userId === selection.value)
  if (person && (person.userNo || !unavailable.value)) return label(person)
  return unavailable.value ? '人员不可用' : '正在加载人员…'
})

function label(person: PersonOption) {
  const status = person.status === 'DISABLED' ? '已停用' : ''
  return [person.displayName, person.departmentName, person.userNo, props.includeInactive ? status : ''].filter(Boolean).join(' · ')
}

async function resolveSelection(id: string | null) {
  const sequence = ++exactSequence
  const generation = session.generation
  const current = () => sequence === exactSequence && generation === session.generation
  resolving.value = false
  unavailable.value = false
  exact.value = undefined
  if (!id || options.value.some(person => person.userId === id && person.userNo)) return
  resolving.value = true
  try {
    const data = await userApi.optionById(id)
    if (!current()) return
    const person = data.items.find(item => item.userId === id && item.userNo)
    if (!person) {
      unavailable.value = true
      return
    }
    rememberPeople([person])
    exact.value = person
  } catch {
    if (current()) unavailable.value = true
  } finally {
    if (current()) resolving.value = false
  }
}

async function search(term: string) {
  const sequence = ++searchSequence
  const generation = session.generation
  const current = () => sequence === searchSequence && generation === session.generation
  searching.value = true
  error.value = ''
  try {
    const data = await userApi.options(term, props.includeInactive)
    if (!current()) return
    rememberPeople(data.items)
    loaded.value = data.items
  } catch (failure) {
    if (current()) error.value = describeError(failure)
  } finally {
    if (current()) searching.value = false
  }
}

watch([selection, () => props.seed?.userId, () => props.seed?.userNo],
  ([id]) => void resolveSelection(id), { immediate: true })
onScopeDispose(() => { exactSequence++; searchSequence++ })
</script>

<template>
  <ElSelect :id="id" :model-value="selection ?? ''" clearable filterable remote :remote-method="search"
    :teleported="teleported ?? true" :loading="searching || resolving" :no-data-text="error || '没有找到匹配人员'" placeholder="搜索姓名或用户号"
    :aria-describedby="descriptionId"
    @update:model-value="value => { selection = value || null }">
    <template #label>{{ selectedLabel }}</template>
    <ElOption v-for="person in options" :key="person.userId" :label="label(person)" :value="person.userId" />
  </ElSelect>
</template>
