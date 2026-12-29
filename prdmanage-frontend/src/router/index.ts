import { clearSupportStates } from '../composables/useListState'
import { lookupWorkflow } from '../api/presales'
import { supportLabels, supportTab } from '../api/supportTypes'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import type { Pinia } from 'pinia'
import { useSessionStore } from '../stores/session'
import { installPageReturn, usePageReturnStore } from '../stores/pageReturn'
import { isDecimalString } from '../utils/decimalString'
import { useNotice } from '../composables/useNotice'

const auth = () => import('../views/auth/AuthView.vue')
const systemList = () => import('../views/system/SystemList.vue')
const systemForm = () => import('../views/system/SystemForm.vue')
const systemDetail = () => import('../views/system/SystemDetail.vue')
const message = () => import('../views/MessageView.vue')

function system(resourcePath: string, resource: string, title: string, singular: string): RouteRecordRaw[] {
  const item = resource === 'items'
  const idSegment = item ? 'itemId' : 'id'
  const meta = { admin: true, section: '系统管理', resource }
  return [
    { path: resourcePath, component: systemList, meta: { ...meta, title } },
    { path: resourcePath + '/new', component: systemForm, meta: { ...meta, title: '新建' + singular } },
    { path: resourcePath + '/:' + idSegment, component: systemDetail, meta: { ...meta, title: singular + '详情' } },
    { path: resourcePath + '/:' + idSegment + '/edit', component: systemForm, meta: { ...meta, title: '编辑' + singular } },
  ]
}

export function makeRouter(pinia: Pinia) {
  const pageReturn = usePageReturnStore(pinia)
  const router = createRouter({
    history: createWebHistory(),
    scrollBehavior(to, _from, saved) {
      if (saved) pageReturn.restoreHistory(to, saved)
      if (saved || pageReturn.preserves(to.fullPath)) return false
      return { top: 0, left: 0 }
    },
    routes: [
      { path: '/login', name: 'login', component: auth, meta: { public: true, title: '登录' } },
      { path: '/activate', redirect: { name: 'login', query: {}, hash: '' } },
      { path: '/', component: () => import('../layouts/AppShell.vue'), children: [
        { path: '', alias: '/workbench', name: 'workspace', component: () => import('../views/overview/WorkbenchView.vue'), meta: { title: '工作台' } },
        { path: 'cockpit', name: 'cockpit', component: () => import('../views/overview/CockpitView.vue'), meta: { module: 'COCKPIT', title: '管理驾驶舱' } },
        { path: 'analytics', name: 'analytics', component: () => import('../views/analytics/AnalyticsView.vue'), meta: { module: 'ANALYTICS', title: '统计分析' } },
        { path: 'performance/reviews', name: 'monthly-review', component: () => import('../views/performance/review/MonthlyReviewView.vue'), meta: { module: 'PERFORMANCE', title: '月度考核' } },
        { path: 'performance', name: 'performance', component: () => import('../views/performance/PerformanceView.vue'), meta: { module: 'PERFORMANCE', title: '绩效考核' } },
        { path: 'performance-adjustments', name: 'performance-adjustments', component: () => import('../views/performanceAdjustment/PerformanceAdjustmentList.vue'),
          meta: { module: 'PERFORMANCE_ADJUSTMENT', title: '绩效调整' } },
        { path: 'performance-adjustments/new', name: 'performance-adjustment-new', component: () => import('../views/performanceAdjustment/PerformanceAdjustmentForm.vue'),
          meta: { module: 'PERFORMANCE_ADJUSTMENT', action: 'CREATE', title: '新建绩效调整' } },
        { path: 'performance-adjustments/:id', name: 'performance-adjustment-detail', component: () => import('../views/performanceAdjustment/PerformanceAdjustmentDetail.vue'),
          meta: { module: 'PERFORMANCE_ADJUSTMENT', title: '绩效调整详情' } },
        { path: 'performance-adjustments/:id/edit', name: 'performance-adjustment-edit', component: () => import('../views/performanceAdjustment/PerformanceAdjustmentForm.vue'),
          meta: { module: 'PERFORMANCE_ADJUSTMENT', action: 'EDIT', title: '编辑绩效调整' } },
        { path: 'inbox', name: 'inbox', component: () => import('../views/inbox/InboxView.vue'), meta: { title: '收件箱' } },
        { path: 'password', component: auth, meta: { title: '修改密码', authMode: 'password' } },
        { path: 'rd-projects', name: 'rd-projects', component: () => import('../views/rd/ProjectList.vue'), meta: { module: 'RD_PROJECT', title: '研发项目管理', section: '项目工作区' } },
        { path: 'rd-projects/new', component: () => import('../views/rd/ProjectForm.vue'), meta: { module: 'RD_PROJECT', action: 'CREATE', title: '新建研发项目', section: '研发项目' } },
        { path: 'rd-projects/:id', name: 'rd-project-detail', component: () => import('../views/rd/ProjectDetail.vue'), meta: { module: 'RD_PROJECT', title: '研发项目详情', section: '研发项目' } },
        { path: 'rd-projects/:id/edit', component: () => import('../views/rd/ProjectForm.vue'), meta: { module: 'RD_PROJECT', action: 'EDIT', title: '编辑研发项目', section: '研发项目' } },
        { path: 'tasks', name: 'tasks', component: () => import('../views/rd/TaskList.vue'), meta: { module: 'RD_TASK', title: '研发任务', section: '项目工作区' } },
        { path: 'tasks/new', component: () => import('../views/rd/TaskForm.vue'), meta: { module: 'RD_TASK', action: 'CREATE', title: '新建任务', section: '研发任务' } },
        { path: 'tasks/:id', name: 'task-detail', component: () => import('../views/rd/TaskDetail.vue'), meta: { module: 'RD_TASK', title: '任务详情', section: '研发任务' } },
        { path: 'tasks/:id/edit', component: () => import('../views/rd/TaskForm.vue'), meta: { module: 'RD_TASK', action: 'EDIT', title: '编辑任务', section: '研发任务' } },
        { path: 'issues', name: 'issues', component: () => import('../views/issue/IssueList.vue'), meta: { module: 'ISSUE', title: '需求与 Bug', section: '项目工作区' } },
        { path: 'issues/new', component: () => import('../views/issue/IssueForm.vue'), meta: { module: 'ISSUE', action: 'CREATE', title: '新建需求 / Bug', section: '需求与 Bug' } },
        { path: 'issues/:id', name: 'issue-detail', component: () => import('../views/issue/IssueDetail.vue'), meta: { module: 'ISSUE', title: '需求与 Bug 详情', section: '需求与 Bug' } },
        { path: 'issues/:id/edit', component: () => import('../views/issue/IssueForm.vue'), meta: { module: 'ISSUE', action: 'EDIT', title: '编辑需求 / Bug', section: '需求与 Bug' } },
        { path: 'presales-supports', name: 'presales-supports', component: () => import('../views/presales/SupportWorkspace.vue'), meta: { module: 'PRESALES_SUPPORT', title: '技术支持', section: '项目工作区' } },
        { path: 'presales-supports/new', component: () => import('../views/presales/PresalesForm.vue'), meta: { module: 'PRESALES_SUPPORT', action: 'CREATE', title: '新建售前支持', section: '技术支持' } },
        { path: 'presales-supports/:id', name: 'presales-support-detail', component: () => import('../views/presales/PresalesDetail.vue'), meta: { module: 'PRESALES_SUPPORT', title: '技术支持详情', section: '技术支持' } },
        { path: 'presales-supports/:id/edit', component: () => import('../views/presales/PresalesForm.vue'), meta: { module: 'PRESALES_SUPPORT', action: 'EDIT', title: '编辑售前支持', section: '技术支持' } },
        { path: 'products', name: 'products', component: () => import('../views/catalog/ProductList.vue'), meta: { module: 'PRODUCT', title: '产品管理', section: '产品与设备' } },
        { path: 'products/new', component: () => import('../views/catalog/ProductForm.vue'), meta: { module: 'PRODUCT', action: 'CREATE', title: '新建产品', section: '产品管理' } },
        { path: 'products/hardware/:id', name: 'hardware-product-detail', component: () => import('../views/catalog/ProductDetail.vue'), meta: { module: 'PRODUCT', title: '硬件产品详情', section: '产品管理' } },
        { path: 'products/hardware/:id/edit', component: () => import('../views/catalog/ProductForm.vue'), meta: { module: 'PRODUCT', action: 'EDIT', title: '编辑硬件产品', section: '产品管理' } },
        { path: 'software-products/:id', name: 'software-product-detail', component: () => import('../views/catalog/ProductDetail.vue'), meta: { module: 'PRODUCT', title: '软件产品详情', section: '产品管理' } },
        { path: 'software-products/:id/edit', component: () => import('../views/catalog/ProductForm.vue'), meta: { module: 'PRODUCT', action: 'EDIT', title: '编辑软件产品', section: '产品管理' } },
        { path: 'device-models', name: 'device-models', component: () => import('../views/catalog/DeviceList.vue'), meta: { module: 'DEVICE_MODEL', title: '设备管理', section: '产品与设备' } },
        { path: 'device-models/new', component: () => import('../views/catalog/DeviceForm.vue'), meta: { module: 'DEVICE_MODEL', action: 'CREATE', title: '新建设备型号', section: '设备管理' } },
        { path: 'device-models/:id', name: 'device-model-detail', component: () => import('../views/catalog/DeviceDetail.vue'), meta: { module: 'DEVICE_MODEL', title: '设备型号详情', section: '设备管理' } },
        { path: 'device-models/:id/edit', component: () => import('../views/catalog/DeviceForm.vue'), meta: { module: 'DEVICE_MODEL', action: 'EDIT', title: '编辑设备型号', section: '设备管理' } },
        { path: 'integration-projects', name: 'integration-projects', component: () => import('../views/integration/IntegrationProjectList.vue'), meta: { module: 'INTEGRATION_PROJECT', title: '集成项目', section: '项目工作区' } },
        { path: 'integration-projects/new', component: () => import('../views/integration/IntegrationProjectForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'CREATE', title: '新建集成项目', section: '集成项目' } },
        { path: 'integration-projects/:id', name: 'integration-project-detail', component: () => import('../views/integration/IntegrationProjectDetail.vue'), meta: { module: 'INTEGRATION_PROJECT', title: '集成项目详情', section: '集成项目' } },
        { path: 'integration-projects/:id/edit', component: () => import('../views/integration/IntegrationProjectForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'EDIT', title: '编辑集成项目', section: '集成项目' } },
        { path: 'integration-projects/:id/contacts/new', component: () => import('../views/integration/IntegrationContactForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'CREATE', title: '新建联系人', section: '集成项目' } },
        { path: 'integration-projects/:id/contacts/:contactId/edit', component: () => import('../views/integration/IntegrationContactForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'EDIT', title: '编辑联系人', section: '集成项目' } },
        { path: 'integration-projects/:id/installed-devices/new', component: () => import('../views/integration/InstalledDeviceForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'CREATE', title: '部署设备', section: '集成项目' } },
        { path: 'integration-projects/:id/installed-devices/:deviceId/edit', component: () => import('../views/integration/InstalledDeviceForm.vue'), meta: { module: 'INTEGRATION_PROJECT', action: 'EDIT', title: '编辑部署设备', section: '集成项目' } },
        { path: 'integration-tasks', name: 'integration-tasks', component: () => import('../views/integration/DeliveryProjectTasks.vue'), meta: { module: 'INTEGRATION_TASK', title: '交付任务', section: '项目工作区' } },
        { path: 'integration-tasks/new', component: () => import('../views/integration/DeliveryTaskForm.vue'), meta: { module: 'INTEGRATION_TASK', action: 'CREATE', title: '新建交付任务', section: '交付任务' } },
        { path: 'integration-tasks/:id', name: 'integration-task-detail', component: () => import('../views/integration/DeliveryTaskDetail.vue'), meta: { module: 'INTEGRATION_TASK', title: '交付任务详情', section: '交付任务' } },
        { path: 'integration-tasks/:id/edit', component: () => import('../views/integration/DeliveryTaskForm.vue'), meta: { module: 'INTEGRATION_TASK', action: 'EDIT', title: '编辑交付任务', section: '交付任务' } },
        { path: 'documents', name: 'documents', component: () => import('../views/collaboration/DocumentList.vue'), meta: { module: 'DOCUMENT', title: '文档中心', section: '协作中心' } },
        { path: 'documents/new', name: 'document-new', component: () => import('../views/collaboration/DocumentForm.vue'), meta: { module: 'DOCUMENT', action: 'CREATE', title: '新建文档', section: '文档中心' } },
        { path: 'documents/batch', name: 'document-batch', component: () => import('../views/collaboration/DocumentBatch.vue'), meta: { module: 'DOCUMENT', action: 'CREATE', title: '批量导入文档', section: '文档中心' } },
        { path: 'comment-center', name: 'comment-center', component: () => import('../views/collaboration/CommentCenter.vue'), meta: { module: 'COMMENT', title: '评论中心', section: '协作中心' } },
        ...system('system/departments', 'departments', '部门管理', '部门'),
        ...system('system/users', 'users', '用户管理', '用户'),
        ...system('system/dictionaries', 'dictionaries', '数据字典', '字典'),
        ...system('system/dictionaries/:id/items', 'items', '字典项管理', '字典项'),
        { path: 'system/roles', component: () => import('../views/system/role/RoleList.vue'),
          meta: { admin: true, section: '系统管理', title: '角色管理' } },
        { path: 'system/roles/new', component: () => import('../views/system/role/RoleForm.vue'),
          meta: { admin: true, section: '系统管理', title: '新建角色' } },
        { path: 'system/roles/:id', component: () => import('../views/system/role/RoleDetail.vue'),
          meta: { admin: true, section: '系统管理', title: '角色详情' } },
        { path: 'system/roles/:id/edit', component: () => import('../views/system/role/RoleForm.vue'),
          meta: { admin: true, section: '系统管理', title: '编辑角色' } },
        { path: 'system/roles/:id/members', component: () => import('../views/system/role/RoleMembers.vue'),
          meta: { admin: true, section: '系统管理', title: '分配角色成员' } },
        { path: 'system/permissions', component: () => import('../views/system/permission/PermissionList.vue'),
          meta: { admin: true, section: '系统管理', title: '权限管理' } },
        { path: 'system/permissions/:roleId/:moduleCode', component: () => import('../views/system/permission/PermissionConfig.vue'),
          meta: { admin: true, section: '系统管理', title: '配置角色权限' } },
        { path: 'system/oa-sync', component: () => import('../views/system/OaSyncSettings.vue'),
          meta: { admin: true, section: '系统管理', title: 'OA 同步配置' } },
        { path: 'system/file-cleanup', component: () => import('../views/system/FileCleanup.vue'),
          meta: { title: '文件清理', admin: true, section: '系统管理' } },
        { path: 'system/database', name: 'system-database', component: () => import('../views/system/database/DatabaseViewer.vue'),
          meta: { title: '数据库查看', admin: true, section: '系统管理' } },
        { path: 'system/security-audit', name: 'system-security-audit', component: () => import('../views/system/SecurityAuditList.vue'),
          meta: { title: '安全审核日志', admin: true, section: '系统管理' } },
        { path: 'forbidden', name: 'forbidden', component: message, meta: { title: '无操作权限', message: '当前账号没有访问此页面所需的权限。' } },
        { path: ':pathMatch(.*)*', name: 'not-found', component: message, meta: { title: '页面不存在', message: '请从导航继续访问。' } },
      ] },
    ],
  })
  document.addEventListener('click', installPageReturn(router, pageReturn), true)
  const session = useSessionStore(pinia)
  router.beforeEach(async to => {
    if (to.meta.public && !session.user) return
    try {
      await session.verify(to.name === 'performance-adjustments' || to.name === 'monthly-review')
    } catch (error) {
      useNotice().notify(error instanceof Error ? error.message : '会话暂时无法验证')
    }
    if (to.meta.public) return to.name === 'login' && session.user ? { name: 'workspace' } : undefined
    if (!session.user) return { name: 'login', query: { next: to.fullPath } }
    if (to.name === 'performance-adjustment-new' || to.name === 'performance-adjustment-edit') {
      try {
        const { performanceAdjustmentApi } = await import('../api/performanceAdjustment')
        if ((await performanceAdjustmentApi.context()).cutoverState !== 'DISABLED') {
          return { name: 'performance-adjustments' }
        }
      } catch {
        return { name: 'performance-adjustments' }
      }
    }
    if (to.name === 'monthly-review' && !session.user.monthlyReviewEnabled) return { name: 'forbidden' }
    if (to.meta.admin && !session.user.systemAdmin) return { name: 'forbidden' }
    if (to.path.startsWith('/issues/') && to.query.workflowType === 'BSCM04') {
      if (!to.params.id || !session.can('PRESALES_SUPPORT', 'VIEW') || !session.can('ISSUE', 'VIEW')) {
        return { name: 'forbidden' }
      }
      to.meta.section = '技术支持'
      to.meta.title = to.path.endsWith('/edit') ? '编辑运维支持' : '运维支持详情'
    }
    if (to.path === '/presales-supports/new' && session.can('PRESALES_SUPPORT', 'VIEW')) {
      useNotice().notify('技术支持单仅通过 OA 同步新增')
      return { name: 'presales-supports', query: { tab: supportTab(to.query.workflowType) || 'SER01' } }
    }
    if (to.path.startsWith('/presales-supports/')) {
      if (to.params.id && isDecimalString(to.params.id) && to.query.workflowType === undefined && session.can('PRESALES_SUPPORT', 'VIEW')) {
        try {
          const workflowType = await lookupWorkflow(to.params.id)
          if (workflowType !== 'SER01') return { path: to.path, query: { ...to.query, workflowType }, hash: to.hash }
        } catch {
          // 原售前链接仍交给详情页展示加载失败或权限提示。
        }
      }
      const type = supportTab(to.query.workflowType)
      if (!type || type === 'BSCM04') return { name: 'not-found', params: { pathMatch: ['not-found'] } }
      const label = supportLabels[type]
      to.meta.title = to.path.endsWith('/new') ? '新建' + label : to.path.endsWith('/edit') ? '编辑' + label : label + '详情'
    }
    if (typeof to.meta.module === 'string') {
      const action = typeof to.meta.action === 'string' ? to.meta.action : 'VIEW'
      const allowed = to.name === 'performance-adjustments' ? session.canReadAdjustments() : session.can(to.meta.module, action)
      if (!allowed) return { name: 'forbidden' }
    }
    for (const key of ['id', 'itemId', 'contactId', 'deviceId', 'roleId']) {
      const value = to.params[key]
      if (value !== undefined && (!isDecimalString(value) || value === '0')) {
        return { name: 'not-found', params: { pathMatch: ['not-found'] } }
      }
    }
  })
  router.afterEach((to, from, failure) => {
    if (!failure && to.name === 'presales-supports' && from.name !== to.name
        && !pageReturn.isRestoring(to.fullPath) && from.name !== 'presales-support-detail'
        && !from.path.startsWith('/issues/') && !from.path.startsWith('/presales-supports/')) {
      clearSupportStates()
    }
  })
  router.afterEach(to => { document.title = `${to.meta.title ?? '工作台'} · PRDManage` })
  return router
}
