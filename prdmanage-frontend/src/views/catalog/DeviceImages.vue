<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { catalogApi, type Device, type ModelImage } from '../../api/catalog'
import { fileApi, MAX_ATTACHMENT_BYTES } from '../../api/file'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import ModalPanel from '../../components/common/ModalPanel.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import BlobThumbnail from './BlobThumbnail.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()
const canEdit = computed(() => session.can('DEVICE_MODEL', 'EDIT'))
const canDelete = computed(() => session.can('DEVICE_MODEL', 'DELETE'))

const props = defineProps<{ device: Device }>()
const emit = defineEmits<{ changed: [Device] }>()
const rows = ref<ModelImage[]>([])
const loading = ref(false)
const loadError = ref('')
const order = ref<Record<string, number>>({})
const staged = ref<{ source: File; id?: string }>()
const input = ref<HTMLInputElement>()
const remove = ref<ModelImage>()
const confirming = ref(false)
const { pending, failure, submit } = useFormFeedback()
const { notify } = useNotice()
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    rows.value = await catalogApi.images(props.device.id)
    order.value = Object.fromEntries(rows.value.map(row => [row.id, row.sortOrder]))
  } catch (error) { loadError.value = describeError(error) }
  finally { loading.value = false }
}
function select(event: Event) {
  const source = (event.target as HTMLInputElement).files?.[0]
  staged.value = source ? { source } : undefined
  failure.value = source && source.size > MAX_ATTACHMENT_BYTES ? '图片不能超过 50 MiB' : ''
}
async function refresh(message: string) {
  emit('changed', await catalogApi.device(props.device.id))
  await load()
  notify(message)
}
function add() {
  return submit(async () => {
    const file = staged.value
    if (!file || file.source.size > MAX_ATTACHMENT_BYTES) {
      failure.value = '请选择不超过 50 MiB 的有效图片'
      return
    }
    file.id ??= (await fileApi.upload(file.source, 'DEVICE_IMAGE')).fileId
    const sortOrder = rows.value.length ? Math.max(...rows.value.map(row => row.sortOrder)) + 1 : 0
    await catalogApi.addImage(props.device.id, { fileId: file.id, sortOrder, version: props.device.version })
    staged.value = undefined
    if (input.value) input.value.value = ''
    await refresh('型号图片已添加')
  })
}
function sort(row: ModelImage) {
  return submit(async () => {
    const sortOrder = order.value[row.id]
    if (!Number.isInteger(sortOrder) || sortOrder < -2147483648 || sortOrder > 2147483647) {
      failure.value = '请输入有效整数顺序'
      return
    }
    await catalogApi.sortImage(props.device.id, row.id, { sortOrder, version: props.device.version })
    await refresh('图片顺序已保存')
  })
}
function thumbnail(imageId: string | null) {
  return submit(async () => {
    const changed = await catalogApi.thumbnail(props.device.id, { imageId, version: props.device.version })
    emit('changed', changed)
    notify(imageId ? '缩略图已设置' : '缩略图已清除')
  })
}
function askRemove(row: ModelImage) {
  failure.value = ''
  remove.value = row
  confirming.value = true
}
function deleteImage() {
  return submit(async () => {
    if (!remove.value) return
    const changed = await catalogApi.removeImage(props.device.id, remove.value.id, props.device.version)
    emit('changed', changed)
    confirming.value = false
    await load()
    notify('图片已移除')
  })
}
onMounted(load)
</script>
<template>
  <section class="surface catalog-panel">
    <div class="catalog-panel-heading"><h2>型号图片</h2>
      <button v-if="device.thumbnailImageId && canEdit" class="button" type="button" :disabled="pending" @click="thumbnail(null)">清除缩略图</button></div>
    <form v-if="session.can('DEVICE_MODEL', 'CREATE')" class="actions image-upload" @submit.prevent="add">
      <input ref="input" type="file" accept="image/png,image/jpeg,image/webp" aria-label="选择型号图片" :disabled="pending" @change="select" />
      <button class="button primary" type="submit" :disabled="!staged || pending">添加图片</button>
    </form>
    <p v-if="failure && !confirming" class="inline-error" role="alert">{{ failure }}</p>
    <LoadFeedback :loading="loading" :failure="loadError" :empty="!rows.length" empty-text="暂无型号图片" @retry="load">
      <table>
        <thead><tr><th>图片</th><th class="table-name">文件名称</th><th>像素尺寸</th><th>显示顺序</th><th v-if="canEdit || canDelete">操作</th></tr></thead>
        <tbody><tr v-for="row in rows" :key="row.id">
          <td><BlobThumbnail :file-id="row.fileId" :alt="row.originalName" /></td>
          <td class="table-name">{{ row.originalName }} <small v-if="row.id === device.thumbnailImageId">缩略图</small></td>
          <td>{{ row.widthPx }} × {{ row.heightPx }}</td>
          <td><div v-if="canEdit" class="actions">
            <input v-model.number="order[row.id]" class="image-order" type="number" :aria-label="'图片顺序 ' + row.originalName" />
            <button class="text-button" type="button" :disabled="pending || order[row.id] === row.sortOrder" @click="sort(row)">保存顺序</button>
          </div><template v-else>{{ row.sortOrder }}</template></td>
          <td v-if="canEdit || canDelete"><div class="actions">
            <button v-if="row.id !== device.thumbnailImageId && canEdit" class="text-button" type="button" :disabled="pending" @click="thumbnail(row.id)">设为缩略图</button>
            <button v-if="canDelete" class="text-button" type="button" :disabled="pending" @click="askRemove(row)">移除</button>
          </div></td>
        </tr></tbody>
      </table>
    </LoadFeedback>
  </section>
  <ModalPanel v-model="confirming" title="移除型号图片" :dismissible="!pending">
    <p>移除图片「{{ remove?.originalName }}」？</p>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <template #footer><button class="button" type="button" :disabled="pending" @click="confirming = false">取消</button>
      <button class="button danger" type="button" :disabled="pending" @click="deleteImage">确认移除</button></template>
  </ModalPanel>
</template>
<style scoped>
.catalog-panel { padding: 16px; overflow: auto; }
.catalog-panel-heading { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.catalog-panel table { width: 100%; }
.image-upload { margin-bottom: 12px; }
.image-order { width: 72px; }
</style>
