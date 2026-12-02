<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import type { Member, Project } from '../../api/rd'
import { memberApi } from '../../api/rd'
import BusinessResults from '../../components/common/BusinessResults.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import FormField from '../../components/common/FormField.vue'
import PersonDetailDrawer from '../../components/common/PersonDetailDrawer.vue'
import PersonSelect from '../../components/common/PersonSelect.vue'
import { useListState } from '../../composables/useListState'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()
const route = useRoute()
const props = defineProps<{ project: Project }>()
const taskCounts = [
  { key: 'taskCount', label: '任务数量' }, { key: 'notStartedCount', label: '待启动' },
  { key: 'inProgressCount', label: '研发中' }, { key: 'onHoldCount', label: '已暂停' },
  { key: 'completedCount', label: '完成数量' }, { key: 'overdueCount', label: '逾期数量' },
] as const
const { state, changeSize } = useListState('rd-members-' + props.project.id, {})
const { rows, total, loading, failure: loadError, load } = useBusinessList(state, computed(() => ({})),
  params => memberApi.list(props.project.id, params))
const writable = computed(() => !props.project.archived && props.project.status !== 'CLOSED')
const open = ref(false)
const detailOpen = ref(false)
const detailUserId = ref<string | null>(null)
const editing = ref<Member>()
const removing = ref(false)
const userId = ref<string | null>(null)
const responsibility = ref('')
const description = ref('')
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
function showPerson(id: string) {
  detailUserId.value = id
  detailOpen.value = true
}
function prepare(item?: Member, remove = false) {
  editing.value = item
  removing.value = remove
  userId.value = item?.userId ?? null
  responsibility.value = item?.responsibility ?? ''
  description.value = item?.description ?? ''
  failure.value = ''
  fields.value = {}
  open.value = true
}
function save() {
  return submit(async () => {
    const user = userId.value
    if (!user) {
      fields.value.userId = '请选择成员'
      return
    }
    if (removing.value) {
      await memberApi.remove(props.project.id, user)
    } else {
      await memberApi.save(props.project.id, { userId: user, responsibility: responsibility.value.trim(), description: description.value }, !!editing.value)
    }
    open.value = false
    notify(removing.value ? '成员已移除' : '成员已保存')
    await load()
  })
}
</script>
<template>
  <BusinessResults title="项目成员" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="loadError" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template #actions><button v-if="writable && session.can('RD_PROJECT', 'CREATE')" class="button primary" type="button" @click="prepare()">新建成员</button></template>
    <table>
      <thead><tr><th class="table-name member-name">姓名</th><th class="table-name member-name">部门</th><th class="table-summary">职责</th>
        <th v-for="entry in taskCounts" :key="entry.key" scope="col" class="member-count">{{ entry.label }}</th><th>操作</th></tr></thead>
      <tbody><tr v-for="person in rows" :key="person.userId">
        <td class="table-name member-name">
          <button type="button" class="text-button" @click="showPerson(person.userId)">{{ person.displayName }}</button>
          <span v-if="person.status !== 'ACTIVE'" class="muted">（非启用）</span>
        </td>
        <td class="table-name member-name">{{ person.departmentName }}</td><td class="table-summary">{{ person.responsibility || '—' }}</td>
        <td v-for="entry in taskCounts" :key="entry.key" class="member-count mono"
          :class="{ overdue: entry.key === 'overdueCount' && person[entry.key] > 0 }">{{ person[entry.key] }}</td>
        <td><div class="actions member-actions">
          <button type="button" class="text-button" @click="showPerson(person.userId)">详情</button>
          <button v-if="writable && session.can('RD_PROJECT', 'EDIT')" type="button" class="text-button" @click="prepare(person)">编辑</button>
          <button v-if="writable && session.can('RD_PROJECT', 'DELETE')" type="button" class="text-button danger" @click="prepare(person, true)">移除</button>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <PersonDetailDrawer v-model="detailOpen" :user-id="detailUserId" :from="route.fullPath" />
  <ModalPanel v-model="open" :title="removing ? '移除成员' : editing ? '编辑成员' : '新建成员'" :dismissible="!pending">
    <p v-if="removing">确认将「{{ editing?.displayName }}」从项目成员中移除？</p>
    <form v-else id="member-form" class="form-grid" @submit.prevent="save">
      <FormField label="成员" wide required :error="fields.userId" v-slot="{ id }">
        <input v-if="editing" :id="id" :value="editing.displayName" readonly />
        <PersonSelect v-else :id="id" v-model="userId" :teleported="false" />
      </FormField>
      <FormField label="项目职责" wide :error="fields.responsibility" v-slot="{ id }"><input :id="id" v-model="responsibility" maxlength="120" /></FormField>
      <FormField label="工作说明" wide :error="fields.description" v-slot="{ id }"><textarea :id="id" v-model="description" rows="3" /></FormField>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="open = false">取消</button>
      <button v-if="removing" class="button primary" type="button" :disabled="pending" @click="save">确认移除</button>
      <button v-else class="button primary" form="member-form" :disabled="pending">保存</button>
    </template>
  </ModalPanel>
</template>
<style scoped>
.member-name { width: 150px; min-width: 96px; max-width: 150px; }
.member-count { text-align: right; white-space: nowrap; }
.member-count.overdue { color: var(--danger); }
.member-actions { flex-wrap: nowrap; white-space: nowrap; }
</style>
