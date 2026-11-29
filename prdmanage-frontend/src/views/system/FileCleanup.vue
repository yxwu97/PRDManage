<script setup lang="ts">
import { ref } from 'vue'
import { fileApi, type CleanupResult } from '../../api/file'
import { useFormFeedback } from '../../composables/useFormFeedback'

const result = ref<CleanupResult>()
const { pending, failure, submit } = useFormFeedback()

function clean() {
  return submit(async () => {
    result.value = undefined
    result.value = await fileApi.cleanup()
  })
}
</script>

<template>
  <section class="surface home-panel">
    <h2>过期文件</h2>
    <p>每次处理一批到期文件。系统会保留有效的临时文件和业务仍在使用的文件。</p>
    <div class="actions">
      <button class="button primary" type="button" :disabled="pending" @click="clean">
        {{ pending ? '正在清理…' : '清理过期文件' }}
      </button>
    </div>
    <p v-if="failure" class="inline-error" role="alert">{{ failure }}</p>
    <dl v-else-if="result" class="record-details" role="status">
      <dt>成功清理</dt><dd>{{ result.cleanedCount }} 个</dd>
      <dt>清理失败</dt><dd>{{ result.failedCount }} 个</dd>
    </dl>
  </section>
</template>
