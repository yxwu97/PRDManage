<script setup lang="ts">
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import { integrationApi, type IntegrationContact } from '../../api/integration'
import BusinessResults from '../../components/common/BusinessResults.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ projectId: string; writable: boolean }>()
const route = useRoute()
const base = '/integration-projects/' + props.projectId + '/contacts'
const { state, changeSize } = useListState('integration-contacts:' + props.projectId, {})
const { rows, total, loading, failure, load } = useBusinessList(state, ref({}), params => integrationApi.contacts(props.projectId, params))
const chosen = ref<IntegrationContact>()
const showDetails = ref(false)
const showDelete = ref(false)
const { pending, failure: deleteError, submit } = useFormFeedback()
const { notify } = useNotice()

function link(path: string) {
  return { path: base + path, query: { from: route.fullPath } }
}
function open(item: IntegrationContact, remove = false) {
  chosen.value = item
  deleteError.value = ''
  if (remove) showDelete.value = true
  else showDetails.value = true
}
function remove() {
  const item = chosen.value
  if (!item) return
  return submit(async () => {
    await integrationApi.removeContact(props.projectId, item.id, item.version)
    showDelete.value = false
    notify('联系人已删除')
    await load()
  })
}
</script>
<template>
  <BusinessResults title="联系人清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template v-if="writable && session.can('INTEGRATION_PROJECT', 'CREATE')" #actions><RouterLink class="button primary" :to="link('/new')">新建联系人</RouterLink></template>
    <table>
      <thead><tr><th class="table-name">姓名</th><th>职务</th><th class="table-name">部门</th><th>电话</th><th>邮箱</th><th v-if="writable && (session.can('INTEGRATION_PROJECT', 'EDIT') || session.can('INTEGRATION_PROJECT', 'DELETE'))">操作</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td class="table-name"><button class="text-button" type="button" @click="open(item)">{{ item.name }}</button></td>
        <td class="table-summary">{{ item.jobTitle ?? '—' }}</td><td class="table-name">{{ item.departmentName ?? '—' }}</td>
        <td>{{ item.phone ?? '—' }}</td><td>{{ item.email ?? '—' }}</td>
        <td v-if="writable && (session.can('INTEGRATION_PROJECT', 'EDIT') || session.can('INTEGRATION_PROJECT', 'DELETE'))"><div class="actions">
          <RouterLink v-if="session.can('INTEGRATION_PROJECT', 'EDIT')" class="text-button" :to="link('/' + item.id + '/edit')">编辑</RouterLink>
          <button v-if="session.can('INTEGRATION_PROJECT', 'DELETE')" class="text-button" type="button" @click="open(item, true)">删除</button>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="showDetails" title="联系人详情">
    <dl v-if="chosen" class="record-details">
      <dt>姓名</dt><dd>{{ chosen.name }}</dd><dt>职务</dt><dd>{{ chosen.jobTitle ?? '—' }}</dd>
      <dt>部门</dt><dd>{{ chosen.departmentName ?? '—' }}</dd><dt>电话</dt><dd>{{ chosen.phone ?? '—' }}</dd>
      <dt>邮箱</dt><dd>{{ chosen.email ?? '—' }}</dd><dt>办公地址</dt><dd>{{ chosen.officeAddress ?? '—' }}</dd>
      <dt>说明</dt><dd>{{ chosen.description ?? '—' }}</dd>
    </dl>
    <template v-if="writable && chosen && session.can('INTEGRATION_PROJECT', 'EDIT')" #footer><RouterLink class="button" :to="link('/' + chosen.id + '/edit')">编辑联系人</RouterLink></template>
  </DetailsDrawer>
  <ModalPanel v-model="showDelete" title="删除联系人" :dismissible="!pending">
    <p>确定删除「{{ chosen?.name }}」？</p>
    <p v-if="deleteError" class="inline-error" role="alert">{{ deleteError }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="showDelete = false">取消</button>
      <button class="button danger" type="button" :disabled="pending" @click="remove">确认删除</button>
    </template>
  </ModalPanel>
</template>
