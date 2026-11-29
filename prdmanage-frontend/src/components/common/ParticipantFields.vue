<script setup lang="ts">
import { computed } from 'vue'
import type { Member, Participant, ParticipantWrite, Role } from '../../api/rd'
import FormField from './FormField.vue'
import PersonSelect from './PersonSelect.vue'
import { roleLabels } from '../../views/rd/presentation'

const props = defineProps<{ members?: Member[]; seed?: Participant[]; ownerRequired?: boolean; ownerOnly?: boolean }>()
const values = defineModel<ParticipantWrite[]>({ required: true })
const roles = computed<Role[]>(() => props.ownerOnly ? ['OWNER'] : Object.keys(roleLabels) as Role[])
function change(index: number, id: string | null) {
  values.value = values.value.map((person, position) => position === index ? { ...person, userId: id ?? '' } : person)
}
function options(role: Role, current: string) {
  return props.members?.filter(member =>
    member.userId === current || (member.status === 'ACTIVE' && !values.value.some(person =>
      person.role === role && person.userId === member.userId,
    )),
  )
}
</script>
<template>
  <div class="participant-fields">
    <div v-for="role in roles" :key="role">
      <strong>{{ roleLabels[role] }}<span v-if="role === 'OWNER' && ownerRequired" class="required"> *</span></strong>
      <template v-for="(person, index) in values" :key="index">
        <div v-if="person.role === role" class="participant-input">
          <FormField :label="roleLabels[role]" v-slot="{ id }">
            <select v-if="members" :id="id" :value="person.userId"
              @change="change(index, ($event.target as HTMLSelectElement).value)">
              <option value="">请选择</option>
              <option v-for="member in options(role, person.userId)" :key="member.userId" :value="member.userId">
                {{ member.displayName }} · {{ member.departmentName }} · {{ member.userNo }}
              </option>
            </select>
            <PersonSelect v-else :id="id" :teleported="false" :model-value="person.userId || null"
              :seed="seed?.find(item => item.userId === person.userId)" @update:model-value="change(index, $event)" />
          </FormField>
          <button class="text-button danger" type="button" @click="values = values.filter((_, position) => position !== index)">移除</button>
        </div>
      </template>
      <button class="text-button" type="button" @click="values = [...values, { role, userId: '' }]">添加{{ roleLabels[role] }}</button>
    </div>
  </div>
</template>
<style scoped>
.participant-fields { display: grid; gap: 14px; padding: 12px; background: var(--subtle); border-radius: 6px; }
.participant-input { display: grid; grid-template-columns: 1fr auto; gap: 8px; margin-block: 8px; align-items: end; }
</style>
