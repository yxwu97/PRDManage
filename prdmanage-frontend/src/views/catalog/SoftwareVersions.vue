<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { catalogApi, type Product, type SoftwareVersion, type VersionWrite } from '../../api/catalog'
import FormField from '../../components/common/FormField.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { useFormFeedback, describeError } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()

const props = defineProps<{ product: Product }>()
const emit = defineEmits<{ published: [Product] }>()
const rows = ref<SoftwareVersion[]>([])
const loading = ref(false)
const loadError = ref('')
const open = ref(false)
const publishing = ref<SoftwareVersion>()
const editing = ref<SoftwareVersion>()
const draft = reactive<VersionWrite>({ versionNo: '', releasedOn: null, changes: '', importantNotice: '', databaseRequirement: '', description: '' })
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
async function load() {
  loading.value = true
  loadError.value = ''
  try { rows.value = await catalogApi.versions(props.product.id) }
  catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}
function select(item?: SoftwareVersion, publish = false) {
  editing.value = publish ? undefined : item
  publishing.value = publish ? item : undefined
  Object.assign(draft, { versionNo: item?.versionNo ?? '', releasedOn: item?.releasedOn ?? null,
    changes: item?.changes ?? '', importantNotice: item?.importantNotice ?? '',
    databaseRequirement: item?.databaseRequirement ?? '', description: item?.description ?? '', version: item?.version })
  failure.value = ''
  fields.value = {}
  open.value = true
}
function save() {
  return submit(async () => {
    if (publishing.value) {
      if (!draft.releasedOn) {
        fields.value.releasedOn = '请选择发布日期'
        return
      }
      const updated = await catalogApi.publish(props.product.id, publishing.value.id,
        { version: props.product.version, releasedOn: draft.releasedOn })
      emit('published', updated)
      notify('当前版本已更新')
    } else {
      await catalogApi.saveVersion(props.product.id, { ...draft, releasedOn: draft.releasedOn || null }, editing.value?.id)
      notify('软件版本已保存')
    }
    open.value = false
    await load()
  })
}
onMounted(load)
</script>
<template>
  <section class="surface catalog-panel">
    <div class="catalog-panel-heading"><h2>版本管理</h2>
      <button v-if="session.can('PRODUCT', 'CREATE')" class="button primary" type="button" @click="select()">新建版本</button></div>
    <LoadFeedback :loading="loading" :failure="loadError" :empty="!rows.length" empty-text="暂无软件版本" @retry="load">
      <table>
        <thead><tr><th class="table-name">版本号</th><th>发布日期</th><th class="table-summary">版本变更</th><th class="table-summary">重要提示</th><th class="table-summary">数据库要求</th><th>操作</th></tr></thead>
        <tbody><tr v-for="item in rows" :key="item.id">
          <td class="mono table-name">{{ item.versionNo }} <small v-if="item.id === product.currentVersionId">当前版本</small></td>
          <td class="table-date">{{ item.releasedOn ?? '—' }}</td><td class="table-summary">{{ item.changes ?? '—' }}</td><td class="table-summary">{{ item.importantNotice ?? '—' }}</td>
          <td class="table-summary">{{ item.databaseRequirement ?? '—' }}</td>
          <td><div class="actions"><button v-if="session.can('PRODUCT', 'EDIT')" class="text-button" type="button" @click="select(item)">编辑</button>
            <button v-if="session.can('PRODUCT', 'EDIT')" class="text-button" type="button" @click="select(item, true)">{{ item.id === product.currentVersionId ? '更正发布日期' : '发布为当前版' }}</button></div></td>
        </tr></tbody>
      </table>
    </LoadFeedback>
  </section>
  <ModalPanel v-model="open" :dismissible="!pending" :title="publishing ? '发布为当前版本' : editing ? '编辑软件版本' : '新建软件版本'">
    <form id="catalog-version-form" class="form-grid" @submit.prevent="save">
      <FormField label="版本号" required :error="fields.versionNo" v-slot="{ id }"><input :id="id" v-model="draft.versionNo" :readonly="!!publishing" required maxlength="64" /></FormField>
      <FormField label="发布日期" :required="!!publishing" :error="fields.releasedOn" v-slot="{ id }"><input :id="id" v-model="draft.releasedOn" type="date" :required="!!publishing" /></FormField>
      <template v-if="!publishing">
        <FormField label="版本变更" wide v-slot="{ id }"><textarea :id="id" v-model="draft.changes" rows="2" maxlength="12000" /></FormField>
        <FormField label="重要提示" wide v-slot="{ id }"><textarea :id="id" v-model="draft.importantNotice" rows="2" maxlength="12000" /></FormField>
        <FormField label="数据库要求" wide v-slot="{ id }"><input :id="id" v-model="draft.databaseRequirement" maxlength="255" /></FormField>
        <FormField label="说明" wide v-slot="{ id }"><textarea :id="id" v-model="draft.description" rows="2" maxlength="12000" /></FormField>
      </template>
    </form>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer><button class="button" type="button" @click="open = false" :disabled="pending">取消</button>
      <button class="button primary" form="catalog-version-form" :disabled="pending">{{ publishing ? '确认发布' : '保存版本' }}</button></template>
  </ModalPanel>
</template>
<style scoped>
.catalog-panel { padding: 16px; overflow: auto; }
.catalog-panel-heading { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.catalog-panel table { width: 100%; }
.catalog-panel td { overflow-wrap: anywhere; }
</style>
