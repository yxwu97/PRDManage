# Tasks: 研发中心月度绩效考核

**输入** [功能规格 v1.0.16](spec.md)、[实施计划](plan.md)、[研究](research.md)、[数据模型](data-model.md)、[取数与计分](contracts/scoring.md)、[接口与界面](contracts/web.md)、[验收指南](quickstart.md)、[项目安排](../../plan/plan-20261222-02-研发中心月度绩效考核.md)。

## Format

按任务编号执行。同一并行批次内标记 [P] 的任务可同时启动。US1、US2、US3 对应规格中的三个故事。每项完成并核对结果后才勾选。

## Path Conventions

路径相对仓库根目录。新类与新页面按列出的路径创建。基线为含技术支持五页签的 1.25.4 工作区，V24～V28 为基于 V23 的拟用编号。若目标分支已占用编号，先同步调整本清单及迁移引用，不覆盖已执行脚本。变更规范与设计文档时同步递增版本并追加修订记录。


## Phase 1 — Setup  准备基线和隔离环境

**目标** 确定可复现的工作区，保留切换前证据。

- [X] T001 核对当前分支、未提交五页签依赖、前后端版本、V23 校验和与空闲迁移号，在项目安排登记基线和差异。`plan/plan-20261222-02-研发中心月度绩效考核.md`、`prdmanage-backend/pom.xml`、`prdmanage-frontend/package-lock.json`、`prdmanage-backend/src/main/resources/db/migration/V23__support_workflow_types.sql`
- [X] T002 [P] 按指南配置隔离库、Redis、测试时钟与独立文件目录，记录端口、构建结果和真实执行或跳过的用例数，建立验收记录。`specs/002-monthly-performance-review/quickstart.md`、`specs/002-monthly-performance-review/acceptance.md`
- [X] T003 [P] 梳理两类旧考核从列表、趋势、调整到导出、文件和任务下钻的入口，按授权人群列出切换前对账字段和样本月份。`specs/002-monthly-performance-review/legacy-baseline.md`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskSelection.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceExportAdapter.java`
- [X] T004 在隔离副本采集旧成绩与权限差异样本。登记业务确认项，启用月留空，未确认的完成率、表扬定档和评级不写默认值。`specs/002-monthly-performance-review/acceptance.md`、`plan/plan-20261222-02-研发中心月度绩效考核.md` 登记冻结时点、授权、冻结后反馈、受限展示与正式时延阈值。

## Phase 2 — Foundational  共享基础

**前置** 完成准备阶段。以下基础能力完成后才能接入用户故事。

- [X] T005 [P] 建立期间及启用配置迁移，默认保持旧行为，校验未配置、准备中和已启用状态，提供按月读取入口。`prdmanage-backend/src/main/resources/db/migration/V24__review_period_and_cutover.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodMapper.java`。字段约束见 [data-model.md · `t_review_period.month`、`t_review_period.state`、`t_review_period.cutoff_date`、`t_review_period.rule_version`、`t_review_period.source_watermarks`、`t_review_period.revision`、`t_review_period.version`](data-model.md#fields-period)，[data-model.md · `t_review_cutover.id`、`t_review_cutover.activation_month`、`t_review_cutover.archive_batch`、`t_review_cutover.state`、`t_review_cutover.rule_version`、`t_review_cutover.check_summary`](data-model.md#fields-cutover)
- [X] T006 [P] 约定月份、截止日、版本、受限结果、待核原因和错误响应，沿用上海时间和十进制字符串标识。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewErrors.java`、`specs/002-monthly-performance-review/contracts/web.md`
- [X] T007 [P] 在前端定义角色、月表、事件、反馈、来源分页与冲突响应类型，统一调用十个契约端点，保留旧客户端。`prdmanage-frontend/src/api/monthlyReview.ts`
- [X] T008 建立人员范围和功能授权策略，区分角色管理员、查看、核算、事件、评定、本人确认、批准和独立冻结。默认不授新写权，避免角色接口落入通用前缀授权。`prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/PermissionCatalog.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessPolicy.java`
- [X] T009 实现期间边界、请求去重、并发版本检查、事务内审计及失败回滚。相同请求重试再验权，不同内容冲突，日志不含敏感正文。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java`、`prdmanage-backend/src/main/resources/db/migration/V25__review_write_requests.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/OperationAudit.java` 在 V25 创建去重表。[data-model.md · `t_review_write_request.actor_id`、`t_review_write_request.action`、`t_review_write_request.target_key`、`t_review_write_request.request_id`、`t_review_write_request.payload_digest`、`t_review_write_request.state`、`t_review_write_request.result_ref`、`t_review_write_request.created_at`](data-model.md#fields-write-request)
- [X] T010 验证空库和 V23 副本迁移、默认未启用及旧接口兼容，更新共享字段说明并保存基线对照。`prdmanage-backend/src/main/resources/db/schema-descriptions.json`、`specs/002-monthly-performance-review/acceptance.md`

**检查点** 旧计分仍可用，授权、版本和审计边界可独立验证。


## Phase 3 — User Story 1  匹配岗位月表（P1，MVP）

**目标** FR-08、FR-09、FR-13。先交付管理员分配和四表预览。

**独立验收** 不接真实 OA，用四岗位样例核对 26 行、11 列及四个 100 分。覆盖六组互斥组合、撤销、同类多组长和月中转岗。本阶段只验组长成员范围，任务去重及扣分在 US2 验收 SC-013。


### 验收准备

- [X] T011 [P] [US1] 先在隔离专项中覆盖角色查询、分配、无权访问、重复提交、并发及六对冲突，保留变更前普通权限快照。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewIntegrationTest.java`
- [X] T012 [P] [US1] 准备可复算的四岗位模板、同组两名组长及跨年调岗样本，写入成员范围和权重断言。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewRulesTest.java`

### 实施

- [X] T013 [US1] 建立受保护角色目录、四条研发部种子、人员角色事件与月初成员表，核对普通角色同名冲突，禁止部门继承。`prdmanage-backend/src/main/resources/db/migration/V26__review_roles_and_members.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleMapper.java`。字段约束见 [data-model.md · `t_review_role.id`、`t_review_role.code`、`t_review_role.name`、`t_review_role.department_id`、`t_review_role.template_code`](data-model.md#fields-role)，[data-model.md · `t_review_assignment.id`、`t_review_assignment.user_id`、`t_review_assignment.effective_month`、`t_review_assignment.role_id`、`t_review_assignment.version`、`t_review_assignment.changed_by`、`t_review_assignment.changed_at`](data-model.md#fields-assignment)，[data-model.md · `t_review_member.month`、`t_review_member.user_id`、`t_review_member.role_id`、`t_review_member.department_id`、`t_review_member.display_name`、`t_review_member.scope_kind`、`t_review_member.assignment_id`](data-model.md#fields-member)
- [X] T014 [P] [US1] 实现按人单选、撤销、更换、首月预置和下月生效，锁定人员并校验整批。月初固化名单并计算同类组员加本人范围，缺角色标待核。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipService.java` 启用前按已确认的首月名单预置。正式启用后月内首次分配从次月生效，月初无角色者当月提示待核，禁止追溯回填。
- [X] T015 [P] [US1] 实现版本化四套模板和 11 列展示模型，校验权重、组长人员管理项和独立提案，样例分值不冒充当月实绩。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTemplates.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTemplateRow.java`
- [X] T016 [P] [US1] 隔离普通分配、部门继承、授权编辑、角色名称与成员批量入口，阻止把绩效标识写入普通角色关系。`prdmanage-backend/src/main/java/com/prdmanage/module/system/SystemRoleAssignments.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/role/RoleService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/DepartmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/PermissionService.java`
- [X] T017 [US1] 实现角色目录、成员查询与批量分配三个端点，提供当前和下月角色。接入月表列表与个人模板预览，禁用期仅隔离预览，不生成正式成绩。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPreviewService.java`
- [X] T018 [P] [US1] 在角色管理增加绩效分类、所属部门、映射月表、受保护详情与成员编辑，显示生效月份和冲突反馈。`prdmanage-frontend/src/views/system/role/RoleList.vue`、`prdmanage-frontend/src/views/system/role/RoleDetail.vue`、`prdmanage-frontend/src/views/system/role/RoleMembers.vue`
- [X] T019 [P] [US1] 在人员角色页提供独立单选和撤销，部门页排除绩效选项，保持原有普通权限分配。`prdmanage-frontend/src/views/system/UserRoleSection.vue`、`prdmanage-frontend/src/views/system/DepartmentRoleSection.vue`
- [X] T020 [P] [US1] 新增月表入口、年月角色筛选与模板预览，支持未分配提示、未来月份空状态、返回定位和授权路由。`prdmanage-frontend/src/layouts/AppShell.vue`、`prdmanage-frontend/src/router/index.ts`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue`
- [X] T021 [US1] 按 SC-001、SC-011、SC-012、SC-014 验收两端分配、组长范围、月初生效与历史稳定性，复核普通权限不变，记录失败路径。`specs/002-monthly-performance-review/acceptance.md`、`specs/002-monthly-performance-review/quickstart.md`

**检查点** 到此可单独演示角色管理和岗位模板，不启用新旧切换。


## Phase 4 — User Story 2  逐项核算月度得分（P2）

**目标** FR-01～10、FR-12。独立完成核算、认定和明细，不依赖旧成绩归档。

**独立验收** 使用固定角色名单、可控截止日、模拟 OA 与研发任务。核对五类来源、40 单示例、34 单边界、零单及缺计划日期，所有合计可逐项复算。


### 验收准备

- [X] T022 [P] [US2] 补齐五类 OA 节点与日期、研发状态、跨月逾期、合办去重、六档奖励、人工加扣分及上下限的独立断言。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewRulesTest.java`
- [X] T023 [P] [US2] 在受隔离库保护的专项中覆盖计算、事件、列表及明细接口，验证仅节点变化、同批重放、局部失败、跨人访问和版本争用。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewIntegrationTest.java`

### 实施

- [X] T024 [US2] 建立来源证据、月度输入和责任人表，按来源键和月度版本建约束及反向索引。`prdmanage-backend/src/main/resources/db/migration/V27__review_evidence_and_scores.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputMapper.java`。字段约束见 [data-model.md · `t_review_oa_fact.id`、`t_review_oa_fact.workflow_type`、`t_review_oa_fact.danh`、`t_review_oa_fact.source_id`、`t_review_oa_fact.run_id`、`t_review_oa_fact.observed_at`、`t_review_oa_fact.node_name`、`t_review_oa_fact.applied_on`、`t_review_oa_fact.plan_on`、`t_review_oa_fact.completed_at`、`t_review_oa_fact.completion_field`、`t_review_oa_fact.digest`、`t_review_oa_fact.quality`](data-model.md#fields-oa-fact)，[data-model.md · `t_review_input.id`、`t_review_input.month`、`t_review_input.revision`、`t_review_input.source_type`、`t_review_input.source_key`、`t_review_input.fact_id`、`t_review_input.source_version`、`t_review_input.state`、`t_review_input.planned_on`、`t_review_input.completed_on`、`t_review_input.overdue_days`、`t_review_input.reason`、`t_review_input.label`](data-model.md#fields-input)，[data-model.md · `t_review_owner.input_id`、`t_review_owner.user_id`](data-model.md#fields-owner) 同一 V27 迁移增加覆盖和观察表。[data-model.md · `t_review_coverage.workflow_type`、`t_review_coverage.run_id`、`t_review_coverage.cutoff_date`、`t_review_coverage.state`、`t_review_coverage.baseline_ref`、`t_review_coverage.difference_ref`、`t_review_coverage.checked_at`](data-model.md#fields-coverage)、[data-model.md · `t_review_observation.workflow_type`、`t_review_observation.run_id`、`t_review_observation.danh`、`t_review_observation.fact_id`](data-model.md#fields-observation)
- [X] T025 [US2] 在同一未执行迁移中补齐月表、任务归属、认定事件和分项结果，建立唯一键及引用约束后一次执行该迁移。`prdmanage-backend/src/main/resources/db/migration/V27__review_evidence_and_scores.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java`。字段约束见 [data-model.md · `t_review_sheet.id`、`t_review_sheet.month`、`t_review_sheet.user_id`、`t_review_sheet.role_id`、`t_review_sheet.revision`、`t_review_sheet.state`、`t_review_sheet.total`、`t_review_sheet.rating`、`t_review_sheet.feedback`、`t_review_sheet.self_confirmation`、`t_review_sheet.approval`、`t_review_sheet.version`](data-model.md#fields-sheet)，[data-model.md · `t_review_task.sheet_id`、`t_review_task.indicator`、`t_review_task.input_id`、`t_review_task.scope_reason`](data-model.md#fields-task)，[data-model.md · `t_review_event.sheet_id`、`t_review_event.event_key`、`t_review_event.indicator`、`t_review_event.kind`、`t_review_event.quantity`、`t_review_event.recognized_points`、`t_review_event.provider`、`t_review_event.evidence_ref`、`t_review_event.status`、`t_review_event.version`](data-model.md#fields-event)，[data-model.md · `t_review_line.sheet_id`、`t_review_line.indicator`、`t_review_line.ordinal`、`t_review_line.category`、`t_review_line.title`、`t_review_line.target`、`t_review_line.actual`、`t_review_line.method`、`t_review_line.weight`、`t_review_line.rule_text`、`t_review_line.provider`、`t_review_line.base`、`t_review_line.bonus`、`t_review_line.deduction`、`t_review_line.score`、`t_review_line.status`](data-model.md#fields-line)
- [X] T026 [P] [US2] 实现五类原始字段解析、节点分类、提交时间取值、日期来源、变更摘要及冲突标记，避免用本地办理状态替代 OA。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaEvidence.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaFactMapper.java`、`specs/002-monthly-performance-review/contracts/scoring.md`
- [X] T027 [P] [US2] 批量查询系统研发任务及 OWNER，复用创建日期、取消和完成状态判断，缺计划日排除，完成日期异常待核，保持旧查询不变。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRdTaskMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskMapper.java`
- [X] T028 [P] [US2] 实现个人及组长任务集合、月内完成与截止未完成、缺日期排除、待核及按自然日分月扣分算法。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOverdueRules.java` 同一任务同时缺计划日与完成时间时，先按缺计划日排除。仅对有计划日且已完成的任务核对完成时间，缺失或无效才标为待核。
- [X] T029 [P] [US2] 实现七类指标评分、单量与无逾期奖励、缺数保护、单项上下限、提案一次加分及合计，完成率分母未确认时只列数量。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewIndicatorRules.java` 单量奖励和无逾期奖励各计一次。每个加权项先以基础分加全部加分再减全部扣分，最后一次性限制在 0 至基础分两倍之间。总分直接相加并计一次提案，不再乘权重。
- [X] T030 [P] [US2] 在四类支持同步事务中记录绩效证据与批次覆盖，处理普通合并、仅节点变化和内容相同重试，保留 SER01 原业务摘要。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncApplier.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncRunService.java` 内容未变也记录本批观察。
- [X] T031 [P] [US2] 在工单同步更新和 repeat 路径核验 BSCM04 证据，避免旧批次覆盖新值，保持工单唯一来源及原权限。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSyncApplier.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunService.java` 内容未变也记录本批观察。
- [X] T032 [US2] 对五类已办、在途来源按截止日逐键核对，复用授权同步入口补采后再验。测试等量错单、失败行、无可信基线、跨批次未变及回放。覆盖未证实时标待核并阻止发奖。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewCoverageReconciler.java`、`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewCoverageIntegrationTest.java`
- [X] T033 [US2] 形成可核对的初始来源清单和同一截止时点的批量输入，检查五类在途覆盖、负责人归属和冲突。无可靠过去节点时禁止反推。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSourceCoverage.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java`
- [X] T034 [US2] 实现按月锁定、构建候选版本、复用已核事件、校验水位、原子切换及失败保留前版。冻结后记录晚到差异，禁止覆盖签字或已确认结果。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java`
- [X] T035 [US2] 实现显式冻结和独立授权，月锁内校验完整范围、月末、READY、水位及版本。测试并发、幂等、失败回滚、冻结后拒写和晚到差异，冻结不得代替批准。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeService.java`、`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewFreezeIntegrationTest.java`
- [X] T036 [P] [US2] 实现人工事件按指标整组替换、已核零次、计分依据和待核校验，按权限重算新版本，拒绝越界、越权和组员人员管理项。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventController.java`
- [X] T037 [P] [US2] 将模板预览扩展为同版月表列表、详情、分项依据分页与按月核算接口。处理版本过期、部分可见依据和无权核算，禁止用可见子集重算。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryMapper.java` 执行 FULL、LIMITED 和拒绝矩阵，受限时只返回可见总数并隐藏未授权成绩。
- [X] T038 [US2] 接通月表和分项下钻、事件编辑及计算操作，显示来源日期、分月天数和封顶保底；区分加载、缺数、零次、失败重试和切月迟到响应。`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue`、`prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue`、`prdmanage-frontend/src/views/performance/review/ReviewEventForm.vue`
- [X] T039 [US2] 按 SC-002、SC-004～010、SC-013、SC-015 执行核算验收，保存样本、分项、明细对账、重试及回滚结果，核实 50.5 分与 103.5 分案例。`specs/002-monthly-performance-review/acceptance.md`、`specs/002-monthly-performance-review/quickstart.md`

**检查点** 可在隔离环境完整演示从任务证据到月表复算，未认定事项不产生正式分数。


## Phase 5 — User Story 3  复核结果并反馈（P3）

**目标** FR-11、FR-12、FR-14。独立核对反馈、权限及旧成绩只读。

**独立验收** 以已核算月表和两个旧维度样本为输入，核对本人确认与批准互不联动。对照启用前后不同授权账号，修改源任务后旧明细和成绩仍一致。


### 验收准备

- [X] T040 [P] [US3] 增加反馈字段权限、本人确认、并发、冻结及重复提交场景，验证越权时无写入。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewIntegrationTest.java`
- [X] T041 [P] [US3] 建立切换前后旧清单、趋势、明细、导出、调整和附件的多权限对照，覆盖归档中断与重试。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewCutoverIntegrationTest.java`、`specs/002-monthly-performance-review/legacy-baseline.md`

### 实施

- [X] T042 [US3] 建立旧事实和旧结果归档迁移，按批次及可见范围索引保留两维度计分依据、附件引用和明细校验值。`prdmanage-backend/src/main/resources/db/migration/V28__review_legacy_archive.sql`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewArchiveMapper.java`。字段约束见 [data-model.md · `t_review_legacy_fact.archive_batch`、`t_review_legacy_fact.month`、`t_review_legacy_fact.dimension`、`t_review_legacy_fact.user_id`、`t_review_legacy_fact.source_key`、`t_review_legacy_fact.facts`、`t_review_legacy_fact.ownership`、`t_review_legacy_fact.scope_basis`、`t_review_legacy_fact.adjustments`、`t_review_legacy_fact.attachment_refs`、`t_review_legacy_fact.display_fields`](data-model.md#fields-legacy-fact)，[data-model.md · `t_review_legacy_result.archive_batch`、`t_review_legacy_result.month`、`t_review_legacy_result.dimension`、`t_review_legacy_result.user_id`、`t_review_legacy_result.scope_key`、`t_review_legacy_result.base_score`、`t_review_legacy_result.adjustment_score`、`t_review_legacy_result.final_score`、`t_review_legacy_result.detail_checksum`](data-model.md#fields-legacy-result)
- [X] T043 [P] [US3] 实现评定、反馈、本人签字确认和批准分字段更新与审计，限制范围及本人身份，空白保持未填写，不引入审批流。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFeedbackController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFeedbackService.java` 冻结后拒绝反馈写入。
- [X] T044 [P] [US3] 实现全历史归档、分段续跑、增量校对及切换操作入口。停写并复核后事务切换批次，M 未配置或对账失败不得激活。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewCutoverService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewArchiveService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewCutoverCommand.java`、`specs/002-monthly-performance-review/cutover-runbook.md`
- [X] T045 [P] [US3] 实现反馈分栏、只读与待核显示、按字段提交和冲突刷新，成绩变化不代替本人确认或批准。`prdmanage-frontend/src/views/performance/review/ReviewFeedbackPanel.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue`
- [X] T046 [US3] 建立旧查询统一期间策略。按当前授权与历史范围交集读取冻结事实和旧评分依据，保留旧响应、空点和分页，不回读可变业务成绩。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/LegacyReviewReader.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/LegacyPeriodPolicy.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceController.java` 仅对授权集合对账。
- [X] T047 [P] [US3] 接入旧分析、同比、导出与研发任务下钻，处理跨界月份及归档明细，校验下载范围，不混入新方案分数。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceAnalysisService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceExportAdapter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskSelection.java` 复核隐藏证据不会随下载泄露。
- [X] T048 [P] [US3] 在旧调整服务及通用协作入口执行只读限制，阻断新增修改删除、向导提交、评论和附件写入，保持普通业务对象可办理及历史附件可读。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentWizardService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/access/CollaborationTargets.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/comment/CommentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/file/FileBindingService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/file/FileUploadService.java`
- [X] T049 [P] [US3] 旧菜单和调整页提示历史只读，默认最后可用月，去除写入口和越界月份，旧分下钻使用归档明细。未启用时保持原行为。`prdmanage-frontend/src/views/performance/PerformanceView.vue`、`prdmanage-frontend/src/views/performance/PerformanceAnalysisPanel.vue`、`prdmanage-frontend/src/views/performance/MonthlyAdjustmentDrawer.vue`、`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue`、`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentDetail.vue`、`prdmanage-frontend/src/api/performance.ts`、`prdmanage-frontend/src/api/performanceAdjustment.ts`
- [X] T050 [US3] 按 SC-003、SC-004、SC-016 验证受限明细、历史只读及原入口兼容。用虚构 M 演练备份、源数据变动、归档中断与同批恢复，保留对照证据。`specs/002-monthly-performance-review/acceptance.md`、`specs/002-monthly-performance-review/cutover-runbook.md` 按可见性矩阵核对同版可见总数、分值及下钻。

**检查点** 历史可查且不可改，启用月无旧分，未做生产切换。


## Phase 6 — Polish  联合验收与交付

**前置** 三个故事的检查点均通过。

- [X] T051 [P] 核对索引和批量查询，按 100 人、1 万任务、每页 20 人样本比较列表与明细 P95、查询数、扫描行及整月核算耗时，复查日志脱敏。`specs/002-monthly-performance-review/query-review.md`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputMapper.java` 按[性能目标](plan.md)增加 10 人满页对照，检查无额外 SQL 和 OA 请求，建议线仅供复查。
- [X] T052 [P] 检查四岗位月表和归档页的受控换行、键盘操作、窄屏分页右对齐及抽屉返回状态，修复局部样式。`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue`、`prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue`
- [X] T053 [P] 同步对象模型、数据库设计、详细设计、字段说明及各文档修订记录，逐项核对实际表结构和只读契约。`design/model.md`、`design/数据库设计.md`、`design/详细设计.md`、`prdmanage-backend/src/main/resources/db/schema-descriptions.json`
- [X] T054 核对 14 项需求和 16 项成功标准的证据，在指南加入归档专项和切换命令，复跑前后端构建、旧回归、新专项、空库和升级恢复，记录通过、失败和跳过原因。`specs/002-monthly-performance-review/quickstart.md`、`specs/002-monthly-performance-review/acceptance.md`、`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewCutoverIntegrationTest.java` 按指南执行全部五个专项测试类。
- [X] T055 按实际基线统一前后端新版本、锁文件及更新简要，执行本地发布前核查，保持未授权的正式启用配置关闭。`prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json`、`prdmanage-frontend/package-lock.json`
- [X] T056 执行 python3 deploy/publish-local.py，复核本地实例、版本、就绪、正常菜单及历史入口。保留当前与最近历史包及必要备份，停止本次测试进程、检查端口并清理专用临时资源，回填结果。`deploy/publish-local.py`、`plan/plan-20261222-02-研发中心月度绩效考核.md`、`specs/002-monthly-performance-review/acceptance.md`

## Dependencies & Execution Order

### Phase Dependencies

准备 T001～T004 → 共享基础 T005～T010 → US1 T011～T021 → US2 T022～T039 → US3 T040～T050 → 联合验收 T051～T056。每一阶段先核对进入条件再推进。

### User Story Dependencies

US1 只依赖共享基础。US2 复用 US1 的月初成员与模板，可独立用固定名单、模拟来源验算。US3 的反馈依赖 US2 的同版月表，历史归档可在旧样本上单独验证，联调需 US2 的核算结果。

### Within Each User Story

先用规格场景建立失败断言，再完成迁移、业务逻辑、接口、页面和独立验收。V27 必须在 T024 和 T025 都完成后首次执行。每次新增迁移都要同步核对字段字典及设计文档，T053 进行最终对照。

### Parallel Opportunities

以下各行从上到下依次执行。同行的任务可并行，所有前置任务完成后再开下一批。其余编号顺序执行。并行测试编写不代表同时写入同一套隔离库。

| 启动条件 | 可并行任务 | 分工 |
| --- | --- | --- |
| T001 完成 | T002、T003 | 隔离环境与旧入口调查 |
| T004 完成 | T005、T006、T007 | 期间存储、公共约定与客户端 |
| T010 完成 | T011、T012 | 成员契约和模板样本 |
| T013 完成 | T014、T015、T016 | 分配、模板与旧授权防护 |
| T017 完成 | T018、T019、T020 | 角色、人员与月表页面 |
| T021 完成 | T022、T023 | 规则和集成覆盖 |
| T025 完成 | T026、T027、T028、T029 | OA 字段、研发查询、任务选择和计分 |
| T026～T029 完成 | T030、T031 | 支持与工单同步 |
| T035 完成 | T036、T037 | 事件写入与核算查询 |
| T039 完成 | T040、T041 | 反馈及历史契约 |
| T042 完成 | T043、T044、T045 | 反馈后端、归档和按契约模拟的反馈页面 |
| T046 完成 | T047、T048、T049 | 旧查询、写保护和旧界面 |
| T050 完成 | T051、T052、T053 | 性能、交互与文档 |


## Parallel Example: User Story 1

T017 稳定后，分别执行 T018 角色成员、T019 人员单选和 T020 预览。共用 T007 类型，接口变更先合并再联调。


## Parallel Example: User Story 2

完成 T026～T029 后，并行接入 T030 四类支持和 T031 运维工单。分别保留仅节点变化样本，在 T033 统一检查完整性。


## Parallel Example: User Story 3

完成 T046 后，T047 处理历史读取，T048 处理旧写入口，T049 调整旧界面。三方在 T050 使用相同月份和授权样本核对。


## Implementation Strategy

### MVP First

完成 T001～T021 后用角色管理、人员分配和月表预览进行首次演示。此时不开放正式计分。

### Incremental Delivery

US2 先以隔离数据通过逐项复算，US3 再验证历史边界。正式启用前由业务方确认 M、完成率分母、认定及评定权限。未确认时保持旧模块运行，禁止推测等级、自动批准和生产切换。

### Parallel Team Strategy

按上表划分可并行工作，单一负责人集成同名迁移、公共类型与验收记录。分工不改变任务依赖。

## Notes

验收记录按编号关联样本、期望值、实际结果和权限范围。未执行或条件跳过的项目不得勾选。

## 月初名单核对

月初名单包括所有已分配四类绩效角色的人员，以及研发部在职且未分配角色的非系统管理员。未分配者标待核，不按账号登录状态推定离职，不允许有待核人员时冻结整月。

## 签字后的复核

个人月表达到 READY 即可由本人签字或由获授权者记录批准，不要求全员完成。其他人员可继续补录。候选版本逐人核对已签或已批人员的分项、任务、责任关系和得分。未受影响者保留原值，直接变更已确认事件或来源变化涉及其依据时返回 409 并回滚整批，原版本继续可读，等待人工复核。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立 54 项任务、用户故事验收条件、字段引用、依赖和并行批次。 |
| 1.0.1 | 2026-12-22 | 调整验收顺序和并行依赖，新增在途核对和冻结专项，共 56 项任务。 |
| 1.0.2 | 2026-12-22 | 同步任务输入引用至功能规格 1.0.14。 |
| 1.0.3 | 2026-12-22 | 完成隔离准备、旧入口核对和旧绩效基线回归。 |
| 1.0.4 | 2026-12-22 | 完成共享基础和空库、V23 升级验证。 |
| 1.0.5 | 2026-12-22 | 完成角色目录、原子分配、四套模板和预览接口。 |
| 1.0.6 | 2026-12-22 | 接入两处角色分配和月表预览。 |
| 1.0.7 | 2026-12-22 | 完成前端模拟验收和 V27 数据结构及批量映射。 |
| 1.0.8 | 2026-12-22 | 同步月初名单规则。 |
| 1.0.9 | 2026-12-22 | 接入五类证据、核算、分项事件、冻结和受限对账。 |
| 1.0.10 | 2026-12-22 | 记录计分、反馈和旧入口验证，完成查询和界面检查。 |
| 1.0.11 | 2026-12-22 | 同步个人签字后的并行补录规则。 |
| 1.0.12 | 2026-12-22 | 完成隔离命令演练、恢复和设计文档更新。 |
| 1.0.13 | 2026-12-22 | 完成验收证据和本地版本 1.26.0 准备。 |
| 1.0.14 | 2026-12-22 | 本地发布及隔离验证完成，工作区登录限制见验收记录。 |

## Phase 7: Convergence

### 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.15 | 2026-12-23 | 追加 F1～F12 的核对与修复任务，保留原任务及状态。 |
| 1.0.16 | 2026-12-23 | 完成 T057～T068 整改、回归和本地 1.26.1 验证。 |

- [X] T057 CRITICAL F1 将 ReviewCoverageController 的清单加载、授权编排、幂等和事务移到服务层，将 ReviewQueryService、ReviewEvidenceService、ReviewMembershipService、ReviewRoleService 等服务内的 SQL 移入对应 Mapper。保留现有接口、审计和事务回滚语义，用授权及失败重试回归验证 per Constitution II / plan 分层与兼容 (contradicts)
- [X] T058 CRITICAL F2 在 MonthlyReviewService、ReviewFreezeService 与来源写入路径间建立可验证的一致性边界。当前 READ_COMMITTED 下 ReviewInputService.verify 复查后到提交前仍可变更来源。用独立事务交错提交 OA 批次、覆盖核对、研发任务及负责人变更，验证候选版不混用数据，水位冲突回滚保留旧版，冻结后提交的变更进入差异记录 per Constitution IV / T009 / T034 / T035 (partial)
- [X] T059 CRITICAL F3 在隔离库通过真实前端、登录及后端接口补齐按月核算、事件补录、个人签字、批准、冻结及旧入口只读验收。覆盖允许和拒绝、受限分页对账、冲突回滚与重试，按编号记录环境、预期、实测及跳过项到 acceptance.md，区分模拟和真实请求 per Constitution V / T023 / T039 / T040 / T050 / T054 / T056 (partial)
- [X] T060 HIGH F4 修正 ReviewOaEvidence 对流程编号与名称之间空白的处理，保留原始节点、前导零和 D，按流程精确匹配。覆盖施工 06、07 和运维 04、05 带空格样本。先确认售前带“（图书）”后缀是否等价，再按确认结果增加测试，禁止仅按前缀扩大范围。复核历史证据的安全重放，不覆盖已确认成绩 per FR-01 / SC-005 / US2/AC5 / T026 (partial)
- [X] T061 HIGH F5 将初始 OA 来源核对和补采落实为可重复执行的受控流程，复用现有授权同步、ReviewOaFactMapper 与 ReviewCoverageReconciler。验证升级前成功批次缺观察、原始行不足、同批重放及重试，无法可靠还原时重新同步。按截止日对照独立上游已办及在途清单，未取得可信清单继续 UNKNOWN，不得以本地回放自证完整 per plan 来源接入 / T030 / T031 / T032 / T033 (partial)
- [X] T062 HIGH F6 在 ReviewRevisionMapper、ReviewQueryService、MonthlyReviewView.vue 和 ReviewEvidenceDrawer.vue 区分未取得来源、已核实零单、缺日期、待认定和权限受限。按同版水位给授权用户显示待核流程和原因，覆盖未知时不把已观察数量当完整数量，不泄露受限依据。验证零研发任务保留基础分、支持覆盖不明不得奖励 per FR-09 / SC-004 / SC-010 / T006 / T038 (partial)
- [X] T063 HIGH F7 让 ReviewPreviewService 的月表列表、总数和个人预览使用与正式核算一致的应考条件，保留 ReviewRoleMapper 在角色管理中查询全部可分配人员的能力。覆盖部门外已分配者、未分配管理员、入离职边界和无权查看，核对预览与首版人员集合 per FR-08 / T014 / T017 / plan 月初名单核对 (partial)
- [X] T064 HIGH F8 修正 ReviewMembershipService 首次核算按当前 t_user.department_id 推定月初归属的问题。使用可追溯的月初人员依据，无法确认时明确待核，禁止用今天的部门倒推。验证月中转入转出、首次核算延迟、跨年换岗、重算及历史稳定性，涉及字段时追加迁移并同步模型和设计 per FR-08 / SC-014 / T014 / T021 (partial)
- [X] T065 HIGH F9 补齐冻结后来源差异记录。ReviewCoverageReconciler.finished 对此前无输入且无完成时间的在途单无法按完成月份命中，研发变更也缺少对应记录路径。核对新到在途证据、研发计划日及负责人变化与冻结版本，记录可核实差异并去重，证据不足不倒推，冻结成绩不变 per SC-003 / T034 / T035 / plan 交付次序第 3 项 (partial)
- [X] T066 HIGH F10 将 ReviewPeriodMapper 读取的规则版本与 ReviewTemplates、ReviewRevisionMapper 和计分规则关联，创建期间时明确写入适用版本，复算使用该版，遇未知版本拒绝静默套用。验证已有版本 1 的样表、分项和合计不漂移 per plan 独立规则版本 / T015 / T029 / T034 (partial)
- [X] T067 MEDIUM F11 修正 ReviewFeedbackPanel.vue 将整月 PENDING 用作个人待核提示条件的问题。提示与按钮按个人 READY、本人身份、字段授权和冻结状态一致判断，验证他人待核不阻断本人签字，已签依据变化仍返回 409 per FR-11 / SC-003 / T045 / plan 签字后的复核 (contradicts)
- [X] T068 MEDIUM F12 在 ReviewOaFactMapper、ReviewRdTaskMapper 和 ReviewEvidenceDrawer.vue 分开保存并展示同版可读业务编号与标题。避免 OA 标题重复单号或研发任务只显示内部 ID，缺失时明确提示。保持原去重键和对象授权，验证源标题变更后历史依据稳定及长标题受控换行 per FR-12 / SC-004 / T037 / T038 / T052 (partial)
