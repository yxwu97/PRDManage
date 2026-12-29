<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { monthlyReview, type ReviewRole } from '../../../api/monthlyReview'
import LoadFeedback from '../../../components/common/LoadFeedback.vue'
import { describeError } from '../../../composables/useFormFeedback'
import ReviewMembers from './ReviewMembers.vue'

const roles = ref<ReviewRole[]>([])
const loading = ref(false)
const failure = ref('')
const selected = ref<ReviewRole>()
async function load() {
  loading.value = true
  failure.value = ''
  try { roles.value = await monthlyReview.roles() }
  catch (e) { failure.value = describeError(e) }
  finally { loading.value = false }
}
onMounted(load)
</script>
<template>
  <p class="muted">每人限选一个绩效角色，决定考核模板和统计范围。组长可办理同类组员的绩效调整。绩效角色单独分配，不随部门继承。</p>
  <LoadFeedback :loading="loading" :failure="failure" @retry="load">
    <section class="surface table-surface">
      <div class="table-scroll">
        <table class="list-table">
          <thead><tr><th class="table-name">角色名称</th><th>所属部门</th><th>映射月表</th><th>统计范围</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="role in roles" :key="role.code">
              <td class="table-name">{{ role.name }}</td><td>{{ role.department }}</td><td>{{ role.template }}</td>
              <td>{{ role.scopeKind === 'GROUP' ? '同组组员及本人' : '本人' }}</td>
              <td><button type="button" class="text-button" :aria-expanded="selected === role" @click="selected = selected === role ? undefined : role">
                {{ selected === role ? '收起' : '详情与成员' }}
              </button></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
    <ReviewMembers v-if="selected" :key="selected.code" :role="selected" />
  </LoadFeedback>
</template>
<style scoped>
.table-name, td, .text-button { max-width: 230px; overflow-wrap: anywhere; white-space: normal; }
.text-button { max-width: 100%; }
</style>
