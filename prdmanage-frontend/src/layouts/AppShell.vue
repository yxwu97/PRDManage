<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationNormalized } from 'vue-router'
import { authApi } from '../api/auth'
import { useSessionStore } from '../stores/session'
import { themes, useThemeStore } from '../stores/theme'
import { clearListStates } from '../composables/useListState'
import { useNotice } from '../composables/useNotice'
import { useInboxCount } from '../composables/useInboxCount'
import ReleaseInfo from '../components/common/ReleaseInfo.vue'
import DetailsDrawer from '../components/common/DetailsDrawer.vue'
import { clearKnownPeople } from '../components/common/personOptionCache'
import InboxList from '../views/inbox/InboxList.vue'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const appearance = useThemeStore()
const { notify } = useNotice()
const { unread, refresh: refreshInbox, reset: resetInbox } = useInboxCount()
const inboxOpen = ref(false)
let inboxPoll: number | undefined
const projectLinks = computed(() => [
  { to: '/rd-projects', module: 'RD_PROJECT', title: '研发项目', icon: '◇' },
  { to: '/integration-projects', module: 'INTEGRATION_PROJECT', title: '集成项目', icon: '◫' },
  { to: '/tasks', module: 'RD_TASK', title: '研发任务', icon: '▤' },
  { to: '/integration-tasks', module: 'INTEGRATION_TASK', title: '交付任务', icon: '▱' },
  { to: '/issues', module: 'ISSUE', title: '需求与 Bug', icon: '◈' },
  { to: '/presales-supports', module: 'PRESALES_SUPPORT', title: '技术支持', icon: '◈' },
].filter(link => session.canSeeMenu(link.module)))
const catalogLinks = computed(() => [
  { to: '/products', module: 'PRODUCT', title: '产品管理', icon: '◫', active: /^\/(?:products|software-products)(?:\/|$)/ },
  { to: '/device-models', module: 'DEVICE_MODEL', title: '设备管理', icon: '◇', active: /^\/device-models(?:\/|$)/ },
].filter(link => session.canSeeMenu(link.module)))
const collaborationLinks = computed(() => [
  { to: '/documents', module: 'DOCUMENT', title: '文档中心', icon: '▤' },
  { to: '/comment-center', module: 'COMMENT', title: '评论中心', icon: '▱' },
].filter(link => session.canSeeMenu(link.module)))
const systemLinks = [
  { to: '/system/departments', title: '部门管理', icon: '⌘' },
  { to: '/system/users', title: '用户管理', icon: '♙' },
  { to: '/system/roles', title: '角色管理', icon: '◇' },
  { to: '/system/permissions', title: '权限管理', icon: '▤' },
  { to: '/system/dictionaries', title: '数据字典', icon: '▤' },
  { to: '/system/oa-sync', title: 'OA 同步配置', icon: '↻' },
  { to: '/system/file-cleanup', title: '文件清理', icon: '▱' },
  { to: '/system/database', title: '数据库查看', icon: '◰' },
  { to: '/system/security-audit', title: '安全审核日志', icon: '☷' },
]
const nickname = computed(() => session.user?.displayName ?? session.user?.userNo ?? '')
const sectionTitle = computed(() => typeof route.meta.section === 'string' ? route.meta.section : '')
const viewTitle = computed(() => typeof route.meta.title === 'string' ? route.meta.title : '')

function viewKey(child: RouteLocationNormalized) {
  if (child.name === 'rd-project-detail') return child.path
  if (child.name === 'system-database' || child.name === 'analytics' || child.name === 'cockpit') return child.name
  return child.fullPath
}

// Duties may change within the same business month. The server owns eligibility.
function verifyEntry() {
  if (!document.hidden) void session.verify(true).catch(() => {})
}
watch(() => session.user, account => {
  if (!account) return
  if ((route.name === 'performance-adjustments' && !session.canReadAdjustments())
      || (route.name === 'monthly-review' && (!account.monthlyReviewEnabled || !session.can('PERFORMANCE', 'VIEW')))) {
    void router.replace({ name: 'forbidden' })
  }
})
onMounted(() => {
  void refreshInbox()
  document.addEventListener('visibilitychange', verifyEntry)
  inboxPoll = window.setInterval(() => {
    verifyEntry()
    void refreshInbox()
  }, 30_000)
})
onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', verifyEntry)
  if (inboxPoll !== undefined) window.clearInterval(inboxPoll)
  resetInbox()
  clearKnownPeople()
})

async function logout() {
  try {
    await authApi.logout()
  } catch {
    notify('已退出本机，服务端会话暂未确认撤销')
  } finally {
    session.clear()
    clearListStates()
    clearKnownPeople()
    await router.replace({ name: 'login' })
  }
}
</script>

<template>
  <div class="workspace">
    <aside class="sidebar">
      <RouterLink class="brand" to="/">
        <span class="brand-mark" aria-hidden="true">P</span>
        <span>项目协作台 <small>PRDManage</small></span>
      </RouterLink>
      <nav aria-label="主导航">
        <RouterLink class="nav-link" to="/" exact-active-class="selected"><span aria-hidden="true">⌂</span>工作台</RouterLink>
        <RouterLink v-if="session.canSeeMenu('COCKPIT')" class="nav-link"
          to="/cockpit" exact-active-class="selected"><span aria-hidden="true">◫</span>管理驾驶舱</RouterLink>
        <RouterLink v-if="session.canSeeMenu('ANALYTICS')" class="nav-link" to="/analytics" exact-active-class="selected"><span aria-hidden="true">▥</span>统计分析</RouterLink>
        <RouterLink v-if="session.canSeeMenu('PERFORMANCE')" class="nav-link" to="/performance"
          exact-active-class="selected"><span aria-hidden="true">▤</span>绩效考核{{ session.user?.legacyLastMonth ? ' · 历史只读' : '' }}</RouterLink>
        <RouterLink v-if="session.user?.monthlyReviewEnabled && session.canSeeMenu('PERFORMANCE') && session.can('PERFORMANCE','VIEW')" class="nav-link" to="/performance/reviews"
          exact-active-class="selected"><span aria-hidden="true">▦</span>月度考核</RouterLink>
        <RouterLink v-if="session.canEnterAdjustments()" class="nav-link" to="/performance-adjustments"
          :class="{ selected: route.path.startsWith('/performance-adjustments') }"><span aria-hidden="true">±</span>绩效调整</RouterLink>
        <section v-if="projectLinks.length" class="nav-group">
          <h2>项目工作区</h2>
          <RouterLink v-for="link in projectLinks" :key="link.to" :to="link.to === '/presales-supports' ? link.to + '?tab=COM04' : link.to" class="nav-link"
            :class="{ selected: route.query.workflowType === 'BSCM04' && route.path.startsWith('/issues/')
              ? link.to === '/presales-supports' : route.path.startsWith(link.to) }">
            <span aria-hidden="true">{{ link.icon }}</span>{{ link.title }}
          </RouterLink>
        </section>
        <section v-if="catalogLinks.length" class="nav-group">
          <h2>产品与设备</h2>
          <RouterLink v-for="link in catalogLinks" :key="link.to" :to="link.to" class="nav-link"
            :class="{ selected: link.active.test(route.path) }">
            <span aria-hidden="true">{{ link.icon }}</span>{{ link.title }}
          </RouterLink>
        </section>
        <section v-if="collaborationLinks.length" class="nav-group">
          <h2>协作中心</h2>
          <RouterLink v-for="link in collaborationLinks" :key="link.to" :to="link.to" class="nav-link"
            :class="{ selected: route.path.startsWith(link.to) }">
            <span aria-hidden="true">{{ link.icon }}</span>{{ link.title }}
          </RouterLink>
        </section>
        <section v-if="session.user?.systemAdmin" class="nav-group">
          <h2>系统管理</h2>
          <RouterLink v-for="link in systemLinks" :key="link.to" :to="link.to" class="nav-link"
            :class="{ selected: route.path.startsWith(link.to) }">
            <span aria-hidden="true">{{ link.icon }}</span>{{ link.title }}
          </RouterLink>
        </section>
      </nav>
    </aside>
    <div class="workspace-main">
      <header class="topbar">
        <nav class="breadcrumbs" aria-label="面包屑">
          <RouterLink to="/">工作台</RouterLink>
          <template v-if="sectionTitle"><span aria-hidden="true">/</span><span>{{ sectionTitle }}</span></template>
          <template v-if="viewTitle && route.path !== '/'"><span aria-hidden="true">/</span><span aria-current="page">{{ viewTitle }}</span></template>
        </nav>
        <div class="top-actions">
          <ReleaseInfo />
          <button type="button" class="text-button inbox-entry" @click="inboxOpen = true">
            收件箱 <span v-if="unread" class="inbox-badge" :aria-label="unread + ' 条未读'">{{ unread > 99 ? '99+' : unread }}</span>
          </button>
          <label class="appearance"><span>外观</span>
            <select v-model="appearance.theme" aria-label="外观">
              <option v-for="(label, name) in themes" :key="name" :value="name">{{ label }}</option>
            </select>
          </label>
          <RouterLink class="text-button" to="/password">修改密码</RouterLink>
          <div class="profile"><span aria-hidden="true" class="avatar">{{ nickname.slice(0, 1) }}</span><span>{{ nickname }}</span></div>
          <button class="button" type="button" @click="logout">退出</button>
        </div>
      </header>
      <main class="workspace-content" :aria-label="viewTitle">
        <RouterView v-slot="{ Component, route: child }">
          <component :is="Component" :key="viewKey(child)" />
        </RouterView>
      </main>
    </div>
  </div>
  <DetailsDrawer v-model="inboxOpen" title="站内收件箱">
    <InboxList v-if="inboxOpen" compact @opened="inboxOpen = false" />
    <template #footer>
      <RouterLink class="button" :to="{ name: 'inbox' }" @click="inboxOpen = false">查看全部消息</RouterLink>
    </template>
  </DetailsDrawer>
</template>

<style scoped>
.inbox-entry { display: inline-flex; align-items: center; gap: 5px; }
.inbox-badge {
  padding: 2px 6px; border-radius: 12px; font-size: 11px;
  background: var(--accent); color: var(--on-accent);
}
</style>
