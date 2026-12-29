<script setup lang="ts">
import { ref, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import { documentApi } from '../../api/document'
import type { PrivateFile } from '../../api/file'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'
import { ApiError } from '../../utils/http'
import DocumentInput from './DocumentInput.vue'
import DocumentTargetFields from './DocumentTargetFields.vue'
import { requestIdForPayload } from './presentation'
import { documentDescription, uploadDocument, useDocumentForm, validateDocumentFile } from './useDocumentForm'

const router = useRouter()
const { from, fixed, target, categories, loadError, loading, load } = useDocumentForm()
const { pending, failure, fields, submit } = useFormFeedback()
const { notify } = useNotice()
const name = ref('')
const category = ref('')
const number = ref('V1')
const description = ref('')
const file = shallowRef<File>()
const uploaded = shallowRef<PrivateFile>()
const fileError = ref('')
const requestId = requestIdForPayload()

function choose(files: File[]) {
  const chosen = files[0]
  if (!chosen || pending.value) return
  fileError.value = ''
  try {
    validateDocumentFile(chosen)
    file.value = chosen
    uploaded.value = undefined
    if (!name.value.trim()) name.value = chosen.name.slice(0, 200)
  } catch (error) {
    fileError.value = describeError(error)
  }
}

async function save() {
  await submit(async () => {
    if (!target.value || target.value.readOnly) throw new Error('请选择可新建文档的关联对象')
    if (!file.value) throw new Error('请选择上传文件')
    if (!name.value.trim() || !number.value.trim()) throw new Error('请填写文档名称和版本号')
    const note = documentDescription(description.value)
    uploaded.value ??= await uploadDocument(file.value)
    const payload = {
      targetType: target.value.targetType, targetId: target.value.targetId, categoryItemId: category.value,
      name: name.value.trim(), versionNo: number.value.trim(), fileId: uploaded.value.fileId, description: note,
    }
    try {
      await documentApi.create({ ...payload, clientRequestId: requestId(payload) })
    } catch (error) {
      if (error instanceof ApiError && error.details.errorCode === 'INVALID_FILE_BINDING') uploaded.value = undefined
      throw error
    }
    notify('文档已保存')
    await router.push(from)
  })
}
</script>
<template>
  <RouterLink class="back-link" :to="from">← 返回来源</RouterLink>
  <section class="surface edit-surface">
    <h2>文档信息</h2>
    <p class="form-context muted">选择业务对象后上传文件，保存为文档的第一个版本。</p>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form @submit.prevent="save">
        <div class="form-grid">
          <DocumentTargetFields v-model="target" :fixed="!!fixed" :disabled="pending" :fields="fields" />
          <FormField label="文档名称" required :error="fields.name" v-slot="{ id }">
            <input :id="id" v-model="name" maxlength="200" placeholder="请输入文档名称" :disabled="pending" required />
          </FormField>
          <FormField label="文档分类" required :error="fields.categoryItemId" v-slot="{ id }">
            <select :id="id" v-model="category" :disabled="pending" required>
              <option value="">请选择分类</option>
              <option v-for="option in categories" :key="option.id" :value="option.id">{{ option.label }}</option>
            </select>
          </FormField>
          <FormField label="版本号" required :error="fields.versionNo" v-slot="{ id }">
            <input :id="id" v-model="number" maxlength="64" :disabled="pending" required />
          </FormField>
          <FormField label="上传文件" required wide :error="fileError || fields.fileId" v-slot="{ id }">
            <DocumentInput :id="id" :disabled="pending" @files="choose" />
            <span v-if="file" class="selected-file">{{ file.name }}</span>
          </FormField>
          <FormField label="版本说明" wide :error="fields.description" v-slot="{ id }">
            <textarea :id="id" v-model="description" rows="3" :disabled="pending" placeholder="请输入版本说明（选填）" />
          </FormField>
        </div>
        <p v-if="target?.readOnly" class="inline-error">
          {{ target.targetType === 'ISSUE' || target.targetType === 'PRESALES_SUPPORT' ? 'OA 同步数据仅可查看' : '此对象已归档，仅可查看文档。' }}
        </p>
        <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
        <div class="form-actions">
          <RouterLink v-if="!pending" class="button" :to="from">取消</RouterLink>
          <button class="button primary" type="submit" :disabled="pending || target?.readOnly">{{ pending ? '保存中…' : '保存文档' }}</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
<style scoped>
.selected-file { overflow-wrap: anywhere; }
</style>
