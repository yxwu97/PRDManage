<script setup lang="ts">
import { computed, onMounted, ref, useId } from 'vue'
import { oaSyncApi, supportSyncFor, type OaSettings, type PresalesOaSettings } from '../../api/oaSync'
import { dictionaryApi, type DictionaryItem } from '../../api/system'
import FormField from '../../components/common/FormField.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import { describeError, useFormFeedback } from '../../composables/useFormFeedback'
import { useNotice } from '../../composables/useNotice'

import type { SupportWorkflow } from '../../api/supportTypes'
const props = defineProps<{ mode: 'issue' | 'presales'; title: string; workflowType?: SupportWorkflow }>()
const presalesOaSyncApi = supportSyncFor(props.workflowType ?? 'SER01')
const issueMode = props.mode === 'issue'
const headingId = useId()
const draft = ref<OaSettings | PresalesOaSettings>()
const issueDraft = computed(() => draft.value && 'priorityItemId' in draft.value ? draft.value : undefined)
const priorities = ref<DictionaryItem[]>([])
const loading = ref(true)
const loadError = ref('')
const { failure, fields, pending, submit } = useFormFeedback()
const { notify } = useNotice()

async function load() {
  loading.value = true
  loadError.value = ''
  failure.value = ''
  fields.value = {}
  try {
    if (issueMode) {
      const [settings, items] = await Promise.all([oaSyncApi.settings(), dictionaryApi.options('ISSUE_PRIORITY')])
      draft.value = settings
      priorities.value = items
    } else {
      draft.value = await presalesOaSyncApi.settings()
    }
  } catch (error) {
    loadError.value = describeError(error)
  } finally {
    loading.value = false
  }
}

function save() {
  return submit(async () => {
    if (!draft.value) return
    const { workflowType, ...data } = draft.value
    draft.value = 'priorityItemId' in data ? await oaSyncApi.save(data) : await presalesOaSyncApi.save(data)
    notify(issueMode ? '工单 OA 同步配置已保存' : '技术支持 OA 同步配置已保存')
  })
}

onMounted(load)
</script>

<template>
  <section class="surface edit-surface" :aria-labelledby="headingId">
    <h2 :id="headingId">{{ title }}</h2>
    <LoadFeedback :loading="loading" :failure="loadError" @retry="load">
      <form v-if="draft" @submit.prevent="save">
        <div class="form-grid">
          <label class="form-check wide"><input v-model="draft.enabled" type="checkbox" />启用 OA 同步</label>
          <FormField label="OA 接口地址" required wide :error="fields.endpointUrl" v-slot="{ id }">
            <input :id="id" v-model.trim="draft.endpointUrl" required type="url" maxlength="2048" />
          </FormField>
          <FormField label="流程类型" v-slot="{ id }"><input :id="id" :value="draft.workflowType" readonly /></FormField>
          <FormField :label="workflowType === 'BSAL05' ? '申请查询起始日期' : '归档查询起始日期'" required :error="fields.startDate" v-slot="{ id }">
            <input :id="id" v-model="draft.startDate" required type="date" min="1000-01-01" max="9999-12-31" />
          </FormField>
          <FormField label="请求超时（秒）" required :error="fields.timeoutSeconds" v-slot="{ id }">
            <input :id="id" v-model.number="draft.timeoutSeconds" required type="number" min="5" max="600" />
          </FormField>
          <FormField v-if="issueDraft" label="默认工单优先级" required :error="fields.priorityItemId" v-slot="{ id }">
            <select :id="id" v-model="issueDraft.priorityItemId" required>
              <option :value="null" disabled>请选择优先级</option>
              <option v-if="issueDraft.priorityItemId && !priorities.some(item => item.id === issueDraft?.priorityItemId)"
                :value="issueDraft.priorityItemId" disabled>当前选项已停用</option>
              <option v-for="item in priorities" :key="item.id" :value="item.id">{{ item.label }}</option>
            </select>
          </FormField>
        </div>
        <p v-if="failure" role="alert" class="inline-error">{{ failure }}</p>
        <div class="form-actions">
          <button type="button" class="button" :disabled="pending" @click="load">重新读取</button>
          <button type="submit" class="button primary" :disabled="pending">保存配置</button>
        </div>
      </form>
    </LoadFeedback>
  </section>
</template>
