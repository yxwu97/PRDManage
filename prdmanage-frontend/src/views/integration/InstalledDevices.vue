<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { integrationApi, type DeviceFilter, type InstalledDevice } from '../../api/integration'
import BusinessResults from '../../components/common/BusinessResults.vue'
import BusinessSelect from '../../components/common/BusinessSelect.vue'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import DetailsDrawer from '../../components/common/DetailsDrawer.vue'
import ListFilters from '../../components/common/ListFilters.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { useFormFeedback } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { useNotice } from '../../composables/useNotice'
import { idFrom } from '../rd/presentation'
import DeviceModelSelect from './DeviceModelSelect.vue'
import { deviceStatuses, warrantyUnits } from './presentation'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ projectId: string; writable: boolean }>()
const route = useRoute()
const base = '/integration-projects/' + props.projectId + '/installed-devices'
function date(value: unknown) {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : ''
}
const initial = {
  q: '', serialNo: '', status: '', deviceModelId: idFrom(route.query.deviceModelId) ?? '',
  warrantyFrom: date(route.query.warrantyFrom), warrantyTo: date(route.query.warrantyTo),
}
const cacheKey = ['installed-devices', props.projectId, initial.deviceModelId, initial.warrantyFrom, initial.warrantyTo].join(':')
const { state, query, reset, changeSize } = useListState(cacheKey, initial)
const filters = computed<DeviceFilter>(() => ({
  q: state.filters.q.trim() || undefined,
  serialNo: state.filters.serialNo.trim() || undefined,
  status: (state.filters.status || undefined) as DeviceFilter['status'],
  deviceModelId: state.filters.deviceModelId || undefined,
  warrantyFrom: state.filters.warrantyFrom || undefined,
  warrantyTo: state.filters.warrantyTo || undefined,
}))
const { rows, total, loading, failure, load } = useBusinessList(state, filters, params => integrationApi.devices(props.projectId, params))
const chosen = ref<InstalledDevice>()
const showDetails = ref(false)
const showDelete = ref(false)
const { pending, failure: deleteError, submit } = useFormFeedback()
const { notify } = useNotice()

function link(path: string) {
  return { path: base + path, query: { from: route.fullPath } }
}
function modelLink(id: string) {
  return { path: '/device-models/' + id, query: { from: route.fullPath } }
}
function open(item: InstalledDevice, remove = false) {
  chosen.value = item
  deleteError.value = ''
  if (remove) showDelete.value = true
  else showDetails.value = true
}
function remove() {
  const item = chosen.value
  if (!item) return
  return submit(async () => {
    await integrationApi.removeDevice(props.projectId, item.id, item.version)
    showDelete.value = false
    notify('部署设备已删除')
    await load()
  })
}
function expiry(item: InstalledDevice) {
  return item.warrantyPending ? '待补' : item.warrantyExpiresOn
}
</script>
<template>
  <ListFilters @query="query" @reset="reset">
    <label class="filter-field">设备名称<input v-model="state.draft.q" placeholder="搜索设备名称或位置" /></label>
    <label class="filter-field">序列号<input v-model="state.draft.serialNo" /></label>
    <div class="filter-field"><label for="deployed-model">设备型号</label><DeviceModelSelect id="deployed-model" v-model="state.draft.deviceModelId" /></div>
    <label class="filter-field">状态<BusinessSelect v-model="state.draft.status" :choices="deviceStatuses" placeholder="全部状态" /></label>
    <label class="filter-field">质保到期起始日期<input v-model="state.draft.warrantyFrom" type="date" /></label>
    <label class="filter-field">质保到期截止日期<input v-model="state.draft.warrantyTo" type="date" /></label>
  </ListFilters>
  <BusinessResults title="部署设备清单" :total="total" :page-num="state.pageNum" :page-size="state.pageSize"
    :loading="loading" :failure="failure" @retry="load" @page="state.pageNum = $event" @size="changeSize">
    <template v-if="writable && session.can('INTEGRATION_PROJECT', 'CREATE')" #actions><RouterLink class="button primary" :to="link('/new')">新增部署设备</RouterLink></template>
    <table>
      <thead><tr><th class="table-name">设备名称</th><th class="table-name">设备型号</th><th class="table-summary">位置</th><th>安装日期</th><th>序列号</th><th>IP 地址</th><th>状态</th><th>质保到期日</th><th v-if="writable && (session.can('INTEGRATION_PROJECT', 'EDIT') || session.can('INTEGRATION_PROJECT', 'DELETE'))">操作</th></tr></thead>
      <tbody><tr v-for="item in rows" :key="item.id">
        <td class="table-name"><button class="text-button" type="button" @click="open(item)">{{ item.name }}</button></td>
        <td class="table-name"><RouterLink class="text-button" :to="modelLink(item.deviceModelId)">{{ item.modelNo }}</RouterLink></td>
        <td class="table-summary">{{ item.location ?? '—' }}</td><td class="table-date">{{ item.installedOn ?? '—' }}</td>
        <td class="mono">{{ item.serialNo ?? '—' }}</td><td class="mono">{{ item.ipAddresses.join(', ') || '—' }}</td>
        <td><BusinessStatus :status="item.status" :labels="deviceStatuses" /></td><td class="table-date">{{ expiry(item) }}</td>
        <td v-if="writable && (session.can('INTEGRATION_PROJECT', 'EDIT') || session.can('INTEGRATION_PROJECT', 'DELETE'))"><div class="actions">
          <RouterLink v-if="session.can('INTEGRATION_PROJECT', 'EDIT')" class="text-button" :to="link('/' + item.id + '/edit')">编辑</RouterLink>
          <button v-if="session.can('INTEGRATION_PROJECT', 'DELETE')" class="text-button" type="button" @click="open(item, true)">删除</button>
        </div></td>
      </tr></tbody>
    </table>
  </BusinessResults>
  <DetailsDrawer v-model="showDetails" title="部署设备详情">
    <dl v-if="chosen" class="record-details">
      <dt>设备名称</dt><dd>{{ chosen.name }}</dd>
      <dt>型号</dt><dd><RouterLink class="text-button" :to="modelLink(chosen.deviceModelId)">{{ chosen.modelName }} · {{ chosen.modelNo }}</RouterLink></dd>
      <dt>位置</dt><dd>{{ chosen.location ?? '—' }}</dd><dt>序列号</dt><dd>{{ chosen.serialNo ?? '—' }}</dd>
      <dt>安装日期</dt><dd>{{ chosen.installedOn ?? '—' }}</dd><dt>IP 地址</dt><dd>{{ chosen.ipAddresses.join(', ') || '—' }}</dd>
      <dt>质保时长</dt><dd>{{ chosen.warrantyDuration && chosen.warrantyUnit ? chosen.warrantyDuration + ' ' + warrantyUnits[chosen.warrantyUnit] : '—' }}</dd>
      <dt>质保到期日</dt><dd>{{ expiry(chosen) }}</dd><dt>质保约定依据</dt><dd>{{ chosen.warrantyRuleSource ?? '—' }}</dd>
      <dt>定制内容</dt><dd>{{ chosen.customization ?? '—' }}</dd><dt>说明</dt><dd>{{ chosen.description ?? '—' }}</dd>
    </dl>
    <template v-if="writable && chosen && session.can('INTEGRATION_PROJECT', 'EDIT')" #footer><RouterLink class="button" :to="link('/' + chosen.id + '/edit')">编辑部署设备</RouterLink></template>
  </DetailsDrawer>
  <ModalPanel v-model="showDelete" title="删除部署设备" :dismissible="!pending">
    <p>确定删除「{{ chosen?.name }}」？</p>
    <p v-if="deleteError" class="inline-error" role="alert">{{ deleteError }}</p>
    <template #footer>
      <button class="button" type="button" :disabled="pending" @click="showDelete = false">取消</button>
      <button class="button danger" type="button" :disabled="pending" @click="remove">确认删除</button>
    </template>
  </ModalPanel>
</template>
