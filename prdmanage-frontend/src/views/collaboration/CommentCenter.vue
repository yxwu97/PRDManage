<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { commentCenterApi, type CollaborationGroup, type CollaborationTarget } from '../../api/commentCenter'
import ListPager from '../../components/common/ListPager.vue'
import LoadFeedback from '../../components/common/LoadFeedback.vue'
import CommentPanel from '../../components/comment/CommentPanel.vue'
import { useBusinessList } from '../../composables/useBusinessList'
import { describeError } from '../../composables/useFormFeedback'
import { useListState } from '../../composables/useListState'
import { idFrom } from '../rd/presentation'
import { groupLabels, objectPath, targetFrom, targetKey, typeLabels } from './presentation'

const route = useRoute()
const router = useRouter()
const selection = targetFrom(route.query)
const anchor = idFrom(route.query.commentId)
const { state, query, reset, changeSize } = useListState('comment-center', { q: '', objectType: '' })
const filters = computed(() => ({
  q: state.filters.q.trim() || undefined,
  objectType: (state.filters.objectType as CollaborationGroup) || undefined,
}))
const { rows, loading, total, failure, load } = useBusinessList(state, filters, commentCenterApi.list)
const picked = ref<CollaborationTarget>()
const loadingTarget = ref(false)
const targetError = ref('')
const visibleSelection = computed(() => selection && rows.value.find(row => row.targetType === selection.type && row.targetId === selection.id))
const active = computed(() => selection ? visibleSelection.value ?? picked.value : rows.value[0])

async function loadTarget() {
  if (!selection) return
  loadingTarget.value = true
  targetError.value = ''
  try {
    picked.value = await commentCenterApi.get(selection.type, selection.id)
    if (!picked.value) targetError.value = '讨论对象已失效或无权访问'
  } catch (error) {
    targetError.value = describeError(error)
  } finally {
    loadingTarget.value = false
  }
}
watch(() => route.fullPath, loadTarget, { immediate: true })

function select(row: CollaborationTarget) {
  if (selection?.type === row.targetType && selection.id === row.targetId) return
  void router.replace({ path: route.path, query: { targetType: row.targetType, targetId: row.targetId } })
}
</script>
<template>
  <div class="discussion-layout">
    <aside class="surface discussion-options" aria-label="讨论对象">
      <h2>讨论对象</h2>
      <form class="discussion-filters" @submit.prevent="query">
        <label class="filter-field">对象类型
          <select v-model="state.draft.objectType">
            <option value="">全部类型</option>
            <option v-for="(label, key) in groupLabels" :key="key" :value="key">{{ label }}</option>
          </select>
        </label>
        <label class="filter-field">对象名称
          <input v-model="state.draft.q" type="search" maxlength="200" placeholder="输入对象名称或编号" />
        </label>
        <div class="actions">
          <button class="button primary" type="submit">查询</button>
          <button class="button" type="button" @click="reset">重置</button>
        </div>
      </form>
      <LoadFeedback :loading="loading" :failure="failure" :empty="total === 0" @retry="load">
        <ul class="discussion-targets">
          <li v-for="row in rows" :key="targetKey(row)">
            <button type="button" class="discussion-choice"
              :class="{ selected: active && targetKey(row) === targetKey(active) }"
              :aria-pressed="!!active && targetKey(row) === targetKey(active)" @click="select(row)">
              <span class="muted">{{ typeLabels[row.targetType] }}{{ row.readOnly ? ' · 已归档' : '' }}</span>
              <strong>{{ row.name }}</strong>
            </button>
          </li>
        </ul>
      </LoadFeedback>
      <ListPager :total="total" :page-num="state.pageNum" :page-size="state.pageSize" @page="state.pageNum = $event" @size="changeSize" />
    </aside>
    <div class="discussion-thread">
      <template v-if="active">
        <section class="surface discussion-heading">
          <div>
            <h2>{{ active.name }}</h2>
            <p class="muted">{{ typeLabels[active.targetType] }}{{ active.number ? ' · ' + active.number : '' }}</p>
          </div>
          <RouterLink class="button"
            :to="{ path: objectPath(active.targetType, active.targetId), query: { tab: 'comments', from: route.fullPath } }">查看关联对象</RouterLink>
        </section>
        <CommentPanel :key="targetKey(active)" :target="active.targetType" :target-id="active.targetId"
          :read-only="active.readOnly" :anchor-id="anchor" />
      </template>
      <section v-else class="surface">
        <LoadFeedback :loading="loadingTarget || loading" :failure="targetError" :empty="true"
          empty-text="请选择讨论对象。" @retry="loadTarget" />
      </section>
    </div>
  </div>
</template>
<style scoped>
.discussion-layout { display: grid; grid-template-columns: minmax(280px, 355px) minmax(0, 1fr); gap: 18px; align-items: start; }
.discussion-options { min-width: 0; }
.discussion-options > h2 { padding: 16px 17px 0; }
.discussion-filters { display: grid; gap: 10px; padding: 13px 17px; }
.discussion-filters input { width: 100%; }
.discussion-targets { list-style: none; margin: 0; padding: 0; }
.discussion-choice { display: grid; gap: 3px; width: 100%; padding: 10px 17px; border: 0; border-top: 1px solid var(--border); background: transparent; color: var(--text); text-align: start; cursor: pointer; }
.discussion-choice strong { overflow-wrap: anywhere; }
.discussion-choice:hover, .discussion-choice.selected { background: var(--subtle); }
.discussion-choice.selected { box-shadow: inset 3px 0 var(--accent); }
.discussion-options :deep(.list-pager-pages) { flex-basis: 100%; gap: 5px; }
.discussion-heading { display: flex; justify-content: space-between; gap: 12px; align-items: center; padding: 16px 20px; }
.discussion-heading h2 { overflow-wrap: anywhere; }
.discussion-heading p { margin-top: 5px; }
@media (max-width: 1000px) { .discussion-layout { grid-template-columns: minmax(0, 1fr); } }
</style>
