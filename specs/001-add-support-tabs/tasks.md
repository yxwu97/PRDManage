# Tasks: 项目工作区技术支持五页签

**输入** [规格](spec.md) · [技术计划](plan.md) · [调研](research.md) · [数据模型](data-model.md) · [Web 契约](contracts/web.md) · [OA 契约](contracts/oa.md) · [验收指南](quickstart.md)

**执行范围** 基线 main / e479312。执行记录见[验收结果](acceptance.md)。按规格的独立验证场景配置回归样本与验收工作。进度同步到[项目计划](../../plan/plan-20261222-01-技术支持五页签.md)。

## Format

T 编号为执行顺序。[P] 仅在下文指定的同批任务中并行。US1、US2、US3 对应规格中的三个故事。每项有关约束以所引数据模型为准。

## Path Conventions

任务内代码路径相对于仓库根目录，文档链接相对于本文件。acceptance.md、query-review.md 为本次实施新增的脱敏记录，首次创建建立 1.0.0 和修订表，后续修订按项目规范维护。T004 的 V23 是本地 V22 基线下的文件名，若目标分支已占用，依 T001 调整并更新任务路径。

## Phase 1: Setup

**目标** 在隔离副本确认现状、数据和角色，保护正在使用的调试工作区。


- [X] T001 核对目标提交、Flyway 最新序号、更新方法与工作区端口，按隔离指南记录版本、原售前及工单数量、旧链接、导出样本和回退位置。`plan/plan-20261222-01-技术支持五页签.md`、`specs/001-add-support-tabs/quickstart.md`
- [X] T002 [P] 准备可重复运行的五类 OA 样本，覆盖跨类同号、同单多行、日期边界、缺字段及原手工对照，不使用真实凭据。`prdmanage-backend/src/test/resources/support-tabs/oa-samples.json`
- [X] T003 [P] 按 Web 契约登记菜单、路由、下钻、权限、列表和导出调用方，记录仅查看、编辑、无工单查看权及无菜单权的隔离账号角色。`specs/001-add-support-tabs/acceptance.md`

## Phase 2: Foundational

**目标** 建立类型、归属、版本和恢复基础。完成 T008 后再进入故事阶段。

- [X] T004 按 T001 核准的下一空号建立迁移，基线 V22 时采用所列文件。分步回填、核验孤儿和重号、调整两组唯一键与复合外键、解除配置单例、保留快照并评估索引。禁止写入工单表。`prdmanage-backend/src/main/resources/db/migration/V23__support_workflow_types.sql`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)、[data-model.md · `t_presales_oa_source.support_id`、`t_presales_oa_source.workflow_type`、`t_presales_oa_source.danh`](data-model.md#fields-6)、[data-model.md · `t_presales_oa_sync_config.id`、`t_presales_oa_sync_config.workflow_type`、`t_presales_oa_sync_config.enabled`、`t_presales_oa_sync_config.endpoint_url`、`t_presales_oa_sync_config.start_date`、`t_presales_oa_sync_config.timeout_seconds`、`t_presales_oa_sync_config.version`](data-model.md#fields-8)、[data-model.md · `t_presales_oa_sync_run.id`、`t_presales_oa_sync_run.workflow_type`、`t_presales_oa_sync_run.config_snapshot`、`t_presales_oa_sync_run.started_by`、`t_presales_oa_sync_run.status`、`t_presales_oa_sync_run.stage`](data-model.md#fields-9)
- [X] T005 [P] 更新对象、同步关系、升级和回退设计及各自修订记录，登记字段元数据。`design/model.md`、`design/数据库设计.md`、`prdmanage-backend/src/main/resources/db/schema-descriptions.json`
- [X] T006 [P] 定义支持类型及兼容解析，区分缺省与非法输入，扩展创建、更新校验和摘要详情序列化。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesRules.java`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)
- [X] T007 将支持读写、编号占用检查、重复键识别、来源定位和旧调用默认归属接入 T006 类型，保留全局主键与原手工编号逻辑。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncApplier.java`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)、[data-model.md · `t_presales_oa_source.support_id`、`t_presales_oa_source.workflow_type`、`t_presales_oa_source.danh`](data-model.md#fields-6)
- [X] T008 在隔离空库与 V22 副本执行迁移，核对历史类型、约束、快照及工单零改动；按恢复方案演练还原并登记差异和证据。`specs/001-add-support-tabs/acceptance.md`

## Phase 3: US1 从统一入口继续处理售前支持（P1，MVP）

**目标** FR-001–004、FR-007。独立验收新菜单、旧链接与售前清单。  
**独立验收** 一条历史手工单、一条 SER01 和原统计链接即可执行。新入口选工作任务，原链接选售前支持。详情返回、记录编号、附件、筛选和导出与基线一致。其他四页完整办理在 US2 验收。

### 回归准备

- [X] T009 [P] [US1] 按 SC-003 扩展售前指标及驾驶舱回归样本，固定手工记录、来源记录和其他类型同时存在时的下钻编号集合。`prdmanage-backend/src/test/java/com/prdmanage/module/analytics/PresalesAnalyticsTest.java`、`prdmanage-backend/src/test/java/com/prdmanage/module/overview/PresalesCockpitIntegrationTest.java`

### 实施与验收

- [X] T010 [P] [US1] 建立菜单与旧链接入口，区分显式页签、无类型旧路径及非法参数，保留路由守卫和菜单高亮。`prdmanage-frontend/src/layouts/AppShell.vue`、`prdmanage-frontend/src/router/index.ts`
- [X] T011 [P] [US1] 为原售前指标、工作台及驾驶舱查询限定 SER01，核对历史区间和钻取总数。`prdmanage-backend/src/main/java/com/prdmanage/module/analytics/AnalyticsMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/overview/CockpitSql.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/overview/PresalesCockpitReader.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/overview/WorkbenchPresalesReader.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/overview/WorkbenchPeriodReader.java`
- [X] T012 [P] [US1] 核对项目关联、人员档案和绩效的售前查询，仅限制原售前统计及选择器，保留通用关联及合并能力。`prdmanage-backend/src/main/java/com/prdmanage/module/system/PersonProfileMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationProjectMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentWizardMapper.java`
- [X] T013 [US1] 实现支持列表、计数和原导出同条件过滤，原历史状态修正只处理售前，补齐默认类型与拒绝非法值。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesFilter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesExportAdapter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesHistoricalStatusService.java`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)
- [X] T014 [US1] 按契约传递页签、筛选及安全返回地址，兼容原售前调用、项目抽屉、详情返回和旧统计下钻。`prdmanage-frontend/src/api/presales.ts`、`prdmanage-frontend/src/composables/useListReturn.ts`、`prdmanage-frontend/src/views/presales/PresalesDetail.vue`
- [X] T015 [US1] 提取横向五页签壳，公共筛选和新建区仅一份，售前结果区保留原列序、排序、批量、分页、概览和操作；其他类型未就绪时禁止回落显示售前数据。`prdmanage-frontend/src/views/presales/PresalesList.vue`、`prdmanage-frontend/src/views/presales/SupportTabs.vue`
- [X] T016 [US1] 按 SC-001、SC-003 从新菜单和旧下钻分别验收默认选中、售前新建编辑、详情返回、统计和导出，记录改版前后编号集合与差异。`specs/001-add-support-tabs/acceptance.md`

## Phase 4: US2 用相同操作处理四类新增业务（P1）

**目标** FR-004–011 中的分类办理、来源同步与工单复用。  
**独立验收** 每类至少两单，含同号、重复、日期边界和普通工单。三类新增支持各自完成新建到关闭。运维与工单双向各改一次且历史只增加对应操作，过期写入拒绝，非来源工单不可见。无需先完成 US3 的跨页恢复。

### 回归准备

- [X] T017 [P] [US2] 扩展来源解析和支持同步集成场景，验证取数日期、跨类同号、重放、停止隔离、手工保护和摘要兼容。`prdmanage-backend/src/test/java/com/prdmanage/module/presales/OaPresalesBatchTest.java`、`prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesOaSyncIntegrationTest.java`
- [X] T018 [P] [US2] 扩展工单同源场景，验证非待维护来源、手工单排除、双向修改、只读拒绝、无权不泄露数量和过期冲突。`prdmanage-backend/src/test/java/com/prdmanage/module/issue/OaSyncRunIntegrationTest.java`

### 实施与验收

- [X] T019 [P] [US2] 接通支持创建、编辑、详情、分派、解决、退回、关闭和历史展示；按真实类型核验对象、参与人、图片及附件归属，事务内处理版本和审计。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesTransitions.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesContent.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesRelations.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesAccessAdapter.java`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)、[data-model.md · `t_presales_support_participant.support_id`、`t_presales_support_participant.role`](data-model.md#fields-3)、[data-model.md · `t_presales_support_transition.support_id`](data-model.md#fields-4)、[data-model.md · `t_presales_support_attachment.support_id`、`t_presales_support_attachment.purpose`](data-model.md#fields-5)
- [X] T020 [P] [US2] 按 OA 契约拆分字段规范化、分组及日期解释，保留 SER01 摘要；为新增三类实现标题、人员、客户、正文、处理结果和冲突映射。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesBatch.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesMerge.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesLifecycle.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesCustomers.java`。约束见 [data-model.md · `t_presales_support.required_completion_date`、`t_presales_support.expected_completion_date`、`t_presales_support.actual_completion_date`、`t_presales_support.update_time`](data-model.md#fields-2)、[data-model.md · `t_presales_oa_source.raw_rows`、`t_presales_oa_source.content_hash`、`t_presales_oa_source.applied_values`、`t_presales_oa_source.mapping_version`、`t_presales_oa_source.mapping_values`、`t_presales_oa_source.pending_customer`、`t_presales_oa_source.pending_conflict`、`t_presales_oa_source.reviewed_hash`](data-model.md#fields-7)
- [X] T021 [P] [US2] 扩展同步配置的分类型读取、校验与保存；核准 wftype 和增量日期，区分运行覆盖、配置默认与明确全量，保留原工单调用行为。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSettingsService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaWorkflowClient.java`。约束见 [data-model.md · `t_presales_oa_sync_config.id`、`t_presales_oa_sync_config.workflow_type`、`t_presales_oa_sync_config.enabled`、`t_presales_oa_sync_config.endpoint_url`、`t_presales_oa_sync_config.start_date`、`t_presales_oa_sync_config.timeout_seconds`、`t_presales_oa_sync_config.version`](data-model.md#fields-8)
- [X] T022 [P] [US2] 为工单查询增加运维限定模式，在数据库中组合原授权范围与来源存在条件，统一列表和计数，保留普通工单路径。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueFilter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueMapper.java`。约束见 [data-model.md · `t_issue.id`、`t_issue.version`、`t_issue.status`](data-model.md#fields-12)、[data-model.md · `t_issue_oa_source.issue_id`](data-model.md#fields-13)
- [X] T023 [US2] 按类型隔离活动批次、配置快照、恢复、停止、失败明细与统计；排查共享批次映射，保持原工单批次行为。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncRunService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncFailureExport.java`。约束见 [data-model.md · `t_presales_oa_sync_run.id`、`t_presales_oa_sync_run.workflow_type`、`t_presales_oa_sync_run.config_snapshot`、`t_presales_oa_sync_run.started_by`、`t_presales_oa_sync_run.status`、`t_presales_oa_sync_run.stage`](data-model.md#fields-9)、[data-model.md · `t_presales_oa_sync_run.raw_row_count`、`t_presales_oa_sync_run.total_count`、`t_presales_oa_sync_run.created_count`、`t_presales_oa_sync_run.updated_count`、`t_presales_oa_sync_run.unchanged_count`、`t_presales_oa_sync_run.failed_count`、`t_presales_oa_sync_run.pending_count`](data-model.md#fields-10)、[data-model.md · `t_presales_oa_sync_failure.run_id`](data-model.md#fields-11)
- [X] T024 [US2] 按类型和单号完成单笔事务、失败另记、人工差异保护、摘要重放与冲突重读，更新补充来源字段及待维护原因。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncApplier.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceService.java`。约束见 [data-model.md · `t_presales_oa_source.support_id`、`t_presales_oa_source.workflow_type`、`t_presales_oa_source.danh`](data-model.md#fields-6)、[data-model.md · `t_presales_oa_source.raw_rows`、`t_presales_oa_source.content_hash`、`t_presales_oa_source.applied_values`、`t_presales_oa_source.mapping_version`、`t_presales_oa_source.mapping_values`、`t_presales_oa_source.pending_customer`、`t_presales_oa_source.pending_conflict`、`t_presales_oa_source.reviewed_hash`](data-model.md#fields-7)
- [X] T025 [US2] 接入四类支持的详情、创建、更新、流转、来源读取与核实；在管理端绑定配置、运行、最新批次、取消、失败下载和客户补正，校验所属类型与管理员权限。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncController.java`
- [X] T026 [US2] 将运维限定前缀纳入权限拦截，复用工单服务实现限定列表、详情、编辑、流转和来源核实；校验入口可见性、工单操作权及真实来源，禁止新建副本。`prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OperationsSupportController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceService.java`。约束见 [data-model.md · `t_issue.id`、`t_issue.version`、`t_issue.status`](data-model.md#fields-12)、[data-model.md · `t_issue_oa_source.issue_id`](data-model.md#fields-13)
- [X] T027 [P] [US2] 接入同步管理的类型选择、日期口径、配置、进度、取消和失败下载，运维继续使用原工单同步。`prdmanage-frontend/src/api/oaSync.ts`、`prdmanage-frontend/src/views/system/OaSyncSettings.vue`、`prdmanage-frontend/src/views/system/OaSyncSettingsForm.vue`、`prdmanage-frontend/src/views/issue/OaSyncDialog.vue`
- [X] T028 [P] [US2] 贯通四类支持新建、编辑、详情、附件、来源核实和流转，按页签替换业务文案，保存后返回原类型。`prdmanage-frontend/src/api/presales.ts`、`prdmanage-frontend/src/views/presales/PresalesForm.vue`、`prdmanage-frontend/src/views/presales/PresalesDetail.vue`、`prdmanage-frontend/src/views/presales/PresalesActions.vue`、`prdmanage-frontend/src/views/presales/OaPresalesSourcePanel.vue`
- [X] T029 [P] [US2] 将工单列表提取为可嵌入结果区，运维上下文贯穿限定请求、详情、编辑、来源及返回；隐藏创建，权限不足时不加载工单数据。`prdmanage-frontend/src/api/issue.ts`、`prdmanage-frontend/src/views/issue/IssueList.vue`、`prdmanage-frontend/src/views/issue/IssueDetail.vue`、`prdmanage-frontend/src/views/issue/IssueForm.vue`、`prdmanage-frontend/src/views/issue/OaIssueSourcePanel.vue`
- [X] T030 [US2] 在统一页签壳装配四种支持清单及原工单结果区，按类型选用工具区和列语义；补齐消息、评论和关联对象的类型化链接，保留工单原入口。`prdmanage-frontend/src/views/presales/PresalesList.vue`、`prdmanage-frontend/src/views/presales/SupportTabs.vue`、`prdmanage-frontend/src/views/inbox/InboxList.vue`、`prdmanage-backend/src/main/java/com/prdmanage/module/access/CollaborationTargets.java`
- [X] T031 [US2] 执行 SC-002、SC-004 单条办理和 SC-006 双入口验收，记录同单重放、日期边界、工单数量不变及权限拒绝证据。`specs/001-add-support-tabs/acceptance.md`

## Phase 5: US3 切换、批量处理和导出范围准确（P2）

**目标** FR-005、006、009、011。  
**独立验收** 使用预置五类跨页样本和管理员、只读、无权账号，无需重跑 OA。切换两轮恢复各页条件，选择残留为零。越界整批无改动，合法跳过可对账，导出编号严格等于当前可见结果。

### 回归准备

- [X] T032 [P] [US3] 扩展筛选与批量契约场景，验证清单、计数、跨页导出对账及混入异类、重复、越界、过期项时整批无写入。`prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesFilterTest.java`、`prdmanage-backend/src/test/java/com/prdmanage/module/presales/SupportScopeIntegrationTest.java`

### 实施与验收

- [X] T033 [P] [US3] 按用户、访问和类型隔离筛选草稿、已应用条件、排序、分页与返回地址；支持切回恢复和退出清理。`prdmanage-frontend/src/composables/useListState.ts`、`prdmanage-frontend/src/composables/useListReturn.ts`、`prdmanage-frontend/src/stores/session.ts`。约束见 [data-model.md · `清单状态.当前用户`、`清单状态.本次访问`、`清单状态.tab`、`清单状态.查询草稿`、`清单状态.已应用条件`、`清单状态.排序`、`清单状态.页码`、`清单状态.每页条数`、`清单状态.返回地址`](data-model.md#fields-14)
- [X] T034 [P] [US3] 在支持批量入口验证类型、操作权及对象范围，按稳定顺序加锁并校验全部版本，区分整批拒绝与状态跳过。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesBulkStatusService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java`。约束见 [data-model.md · `t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on`](data-model.md#fields-1)
- [X] T035 [P] [US3] 在工单限定入口接入批量标志和导出，复用原工单服务，统一来源判定、逐条版本校验、授权和审计。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OperationsSupportController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueBulkStatusService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueExportAdapter.java`。约束见 [data-model.md · `t_issue.id`、`t_issue.version`、`t_issue.status`](data-model.md#fields-12)、[data-model.md · `t_issue_oa_source.issue_id`](data-model.md#fields-13)
- [X] T036 [US3] 统一通用与资源导出的类型白名单、可见范围、排序、上限、文件名和脱敏审计，核对旧售前默认值以及运维范围不可被移除。`prdmanage-backend/src/main/java/com/prdmanage/module/export/ExportController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/export/ExportService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesExportAdapter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueExportAdapter.java`
- [X] T037 [US3] 为批量与导出传入当前类型、已应用条件和限定入口；校验跨页导出、跳过反馈及取消行为，保持其他业务导出可用。`prdmanage-frontend/src/components/common/ExportDialog.vue`、`prdmanage-frontend/src/api/presales.ts`、`prdmanage-frontend/src/api/issue.ts`、`prdmanage-frontend/src/views/issue/IssueBulkStatusDialog.vue`
- [X] T038 [US3] 串接独立列表状态与批量反馈，切换时清空选择、关闭弹层并丢弃迟到响应，区分无权限、空结果、加载失败与重试。`prdmanage-frontend/src/views/presales/PresalesList.vue`、`prdmanage-frontend/src/views/issue/IssueList.vue`、`prdmanage-frontend/src/views/presales/SupportTabs.vue`。约束见 [data-model.md · `清单状态.当前用户`、`清单状态.本次访问`、`清单状态.tab`、`清单状态.查询草稿`、`清单状态.已应用条件`、`清单状态.排序`、`清单状态.页码`、`清单状态.每页条数`、`清单状态.返回地址`](data-model.md#fields-14)
- [X] T039 [US3] 执行 SC-004 批量及权限对照和 SC-005 两轮切换，按各类型比较筛选总数、明细与导出全量编号，记录重试与越界拒绝结果。`specs/001-add-support-tabs/acceptance.md`

## Phase 6: Polish & Cross-Cutting Concerns

**目标** 在所有故事通过后完成文档、性能、版本、回退及正常入口联合验收。

- [X] T040 [P] 核对五页键盘导航、当前项标识、窄屏标题及名称换行、抽屉和分页右对齐，避免影响其他清单。`prdmanage-frontend/src/components/common/BusinessResults.vue`、`prdmanage-frontend/src/views/presales/SupportTabs.vue`、`rule/UI设计规范.md`
- [X] T041 [P] 补齐接口、权限、同步、升级与回退的最终设计差异，核对对象及数据库文档版本和修订记录。`design/详细设计.md`、`design/model.md`、`design/数据库设计.md`
- [X] T042 [P] 对比旧售前和新增清单查询计划与同量样本耗时，检查按需加载、索引、导出上限及日志脱敏，记录结果。`specs/001-add-support-tabs/query-review.md`
- [X] T043 完成前后端版本同步、锁文件及更新简要，核对拟发布分支的迁移序号、现网方法兼容和目标配置。`prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json`、`prdmanage-frontend/package-lock.json`
- [X] T044 在隔离副本执行构建、两组专项和新增范围集成用例，核对实际执行数与 SC-001 至 SC-006 证据，复演升级恢复；停止本次测试服务并核对释放端口。`specs/001-add-support-tabs/quickstart.md`、`specs/001-add-support-tabs/acceptance.md`
- [X] T045 按项目规范执行本地发布，复核工作区实例、就绪、版本、菜单和旧链接，保留当前及最近历史发布与必要回退备份，登记未完成项；不做生产切换。`deploy/publish-local.py`、`plan/plan-20261222-01-技术支持五页签.md`

## Dependencies & Execution Order

### 阶段及故事依赖

```text
准备 T001–003 → 基础 T004–008 → US1 T009–016
                                  ↓
                        US2 T017–031 → US3 T032–039 → 收尾 T040–045
```

US1 先交付原售前入口。US2 依赖公共壳与类型隔离。US3 联合验收依赖 US2 的两条业务路径。可独立取样复验每个故事，不需要重新执行前一故事全部操作。

### 执行批次

同组内可并行，箭头表示等待前组完成。未并列的范围按编号依次执行。涉及同一文件的后续任务须在前任务合入后继续，回归准备中的预期失败应在该故事出口前消除。

- 准备和基础：T001 → (T002、T003) → T004 → (T005、T006) → T007 → T008。
- US1：T009 → (T010、T011、T012) → T013–T016。T009 也可先与仅改导航的 T010 同步准备，统计修改等 T009 完成。
- US2：(T017、T018) → (T019、T020、T021、T022) → T023–T026 → (T027、T028、T029) → T030–T031。
- US3：T032 → (T033、T034、T035) → T036–T039。T032 可与仅改列表状态的 T033 先行并行。
- 收尾：(T040、T041、T042) → T043 → T044 → T045。任一验收失败先修复并复验，不带失败项发布。

## Parallel Examples

| 故事 | 并行示例 | 汇合条件 |
| --- | --- | --- |
| US1 | T010 菜单路由与 T011、T012 两组统计查询 | 原售前下钻条件不变，再接入清单 |
| US2 | T027 同步管理、T028 支持表单、T029 工单结果区 | 各自完成接口联接后由 T030 装配 |
| US3 | T033 客户端状态、T034 支持批量、T035 工单批量和导出 | T036 统一导出，T037–T038 完成页面联接 |

## Implementation Strategy

**MVP** 完成 T001–T016 后在隔离环境演示入口与售前兼容。此时不发布未完成的其他页签。

**增量交付** T031 验收四类新增业务，T039 验收跨页及批量边界，T044 统一核对 SC-001 至 SC-006。T045 仅覆盖项目约定的本地发布。保留原工单与同步归属，不执行 BSCM04 迁移。

## Notes

每项完成后核对差异、验证结果和对应证据再勾选。数据库变更需核对空库、增量与恢复；涉及权限的入口均需覆盖允许和拒绝。演练不访问生产 OA 或使用生产账号。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立 45 项任务、三个故事的独立验收条件、字段引用及执行批次。 |
| 1.0.1 | 2026-12-22 | 同步申请人缺失约束与实施结果。 |
