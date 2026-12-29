---
description: "007 月度绩效考核加减分规则实施核对与验收任务"
---

# Tasks: 月度绩效考核加减分规则

**版本** 1.0.4　**日期** 2026-12-29　**功能目录** `specs/007-update-review-scoring/`

**输入** [计划](plan.md) · [规格](spec.md) · [调研](research.md) · [数据模型](data-model.md) · [接口契约](contracts/reviews.md) · [复验指南](quickstart.md) · [宪章](../../.specify/memory/constitution.md)

**执行基线** [开发清单](../../plan/plan-20261229-02-月度绩效考核加减分规则.md)及[验收记录](acceptance.md)已记录 1.31.0 本地交付和 34 例通过，用户已在登录工作区核对版本弹窗。[X] 代表按既有证据或本轮补验完成核销，详细结果见验收记录。先逐项对照既有实现与证据，符合即记录依据，发现差异才修补并复验。不重复登记启用月、重新发布或写入真实成绩。原有 34 例结论保留。T013 的独立恢复和 T039 的组长本人验证均已补齐。T001 起为本清单任务，T01～T34 为原业务用例。

**执行方法** 文件路径相对仓库根目录。按阶段、段落顺序执行，每个小节内连续的 [P] 任务在其前置项完成后可分文件并行，随后串行集成。涉及同一专库或同一构建目录的实际测试顺序运行。各阶段先核对测试，缺失行为先补能暴露问题的用例，保留已通过的基线测试。字段引用紧随对应模型章节，校验值以该章节及[契约](contracts/reviews.md)为准。

## Phase 1 — Setup　执行基线

**目标** 核清授权、版本及测试资源，保留可比较的旧成绩。

- [X] T001 对照 `prompt/prompt-20261229-02-月度绩效考核加减分规则.md` 和 `specs/007-update-review-scoring/spec.md` 建立 A01～A20、四岗位七指标与生效授权基线，锁定既有权重及 2026-12 当月未受保护范围，历史只列影响。
- [X] T002 [P] 依据 `specs/007-update-review-scoring/research.md` 的 R1～R6 对照 `prdmanage-backend/pom.xml` 和 `prdmanage-frontend/package-lock.json` 核实运行版本、依赖及现有计分入口，排除引入第二套计算链的改动。
- [X] T003 [P] 按 `specs/007-update-review-scoring/quickstart.md` 第 1～2 节和 `specs/004-automate-oa-performance/e2e/check-isolation.ps1` 核对独占库、端口、凭据注入和调度隔离，阻止指向业务库或真实 OA。
- [X] T004 [P] 核对 `specs/007-update-review-scoring/e2e/seed.sql` 与 `specs/006-update-support-reopen-projects/e2e/baseline.sql` 的库名、结构和冻结样本保护，确认只调整隔离内存副本的列检查。
- [X] T005 在 `specs/007-update-review-scoring/acceptance.md` 核对既有发布、签批、规则、版次与旧月汇总基线，按复验指南准备可恢复的合成快照，区分既有结果与新执行记录。

**检查点** 两个专库用途明确，已有成绩和历史授权边界可追溯。

## Phase 2 — Foundational　共享基础

**目标** 为四个故事提供统一规则选择、名单、快照和事务边界。完成本阶段后再进入故事。

- [X] T006 [P] 复核 `prdmanage-backend/src/main/resources/db/migration/V38__review_scoring_month.sql` 的增量结构与旧记录兼容性，已应用迁移保持原样。依据 [data-model.md](data-model.md#月份和版本)（`t_review_cutover.scoring_from_month`）。
- [X] T007 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAssignmentMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipMapper.java` 核对按月选人及未分配人员待核路径，依据 [data-model.md](data-model.md#月份和版本)（`t_review_assignment.effective_month`）、[data-model.md](data-model.md#月份和版本)（`t_review_member.month`、`t_review_member.user_id`、`t_review_member.role_id`、`t_review_member.in_roster`）。
- [X] T008 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTemplates.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTemplateRow.java` 核对岗位分项及历史模板分支，依据 [data-model.md](data-model.md#月份和版本)（`t_review_line.indicator`、`t_review_line.base`、`t_review_line.weight`、`t_review_line.rule_text`） 和 [岗位权重](data-model.md#岗位权重与分项)。
- [X] T009 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessPolicy.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java` 核验双入口查看、职责、原始来源及操作范围，隔离旧 EVENT 权限，防止本人、跨组或其他组长越权。
- [X] T010 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRuleSet.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java` 对照新核算选择与原版读取两条路径，依据 [data-model.md](data-model.md#月份和版本)（`t_review_period.month`、`t_review_period.revision`、`t_review_period.version`、`t_review_period.rule_version`）。
- [X] T011 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPublicationMapper.java` 核对批次与个人快照关联，依据 [data-model.md](data-model.md#月份和版本)（`t_review_sheet.id`、`t_review_sheet.month`、`t_review_sheet.revision`、`t_review_sheet.user_id`、`t_review_sheet.role_id`、`t_review_sheet.rule_version`、`t_review_sheet.version`、`t_review_sheet.state`）。
- [X] T012 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRequestMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSourceLock.java` 核验请求重放、异载荷冲突与来源变化时事务回滚，按 [发布与保护](data-model.md#发布与保护)保留前后版本。
- [X] T013 按 `specs/007-update-review-scoring/quickstart.md` 第 2 节核对空库、V37 升级和 V38 重复校验的结果，比较迁移前后成绩与调整数据。另核销恢复演练。查验将 T005 升级前合成快照还原至另一独占实例的记录，缺证据时在隔离环境补做。以原版本只读核对期间、名单、签批、月表、分项、调整和规则说明，记录快照版本、实例标识、数量、校验值及旧版读取结果。全部一致才可勾选，将脱敏证据写入 `specs/007-update-review-scoring/acceptance.md`。

**检查点** T001～T013 完成，测试环境可切换规则并回到初始样本，业务环境没有新增写入。只验证备份文件或迁移成功不能代替恢复演练。

## Phase 3 — User Story 1　员工核对个人奖扣（P1，MVP）

**目标** FR-001～FR-004。员工可从同版月表复算个人任务奖励、实扣、减免及恢复。

**独立验收** SC-001，T01～T20、T25、T26、T32、T33。两类主营分别执行。计划齐全且无扣的 35 单得 52，非主营 20。40 单含 5 单缺计划和一天逾期，减免及恢复依次为 51、53、51。共担者的核定互不影响。

### 测试与契约

- [X] T014 [P] [US1] 核对 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/review/ReviewScoringV3Test.java` 的双岗位参数、奖励档位、跨月、暂停、缺计划及半分累计场景，保留 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewScorerTest.java` 的旧算法断言。
- [X] T015 [P] [US1] 以 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentReadContractTest.java` 覆盖调整查询、人员及编辑上下文、明细和不可核定来源，核验原权限收窄后的可见性。
- [X] T016 [P] [US1] 以 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentChangeContractTest.java` 覆盖 changes 的 SET、RESTORE、过期版本、越界分值、原因和重放回执。
- [X] T017 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewIntegrationTest.java` 验证月度列表、个人表和分项依据随 revision 对齐，验证过滤、翻页和失效版本返回。
- [X] T018 [P] [US1] 核对 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentHistoryContractTest.java` 的 history 定位、来源失效与可见范围，确认历史原扣及恢复原因可追溯。

### 实现与联验

- [X] T019 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaEvidence.java` 核对任务、施工和运维的处理中与完成节点及日期映射，依据 [data-model.md](data-model.md#任务来源和归属)（`COM04.JIHUAWCRQ`、`COM04.TJRQ02`）、[data-model.md](data-model.md#任务来源和归属)（`BSAL05.JIHRJDZRQ`、`BSAL05.TIJSJ`）、[data-model.md](data-model.md#任务来源和归属)（`BSCM04.YUJWCRQ`、`BSCM04.SHIJWCRQ`）。
- [X] T020 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaFactMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/common/OaExpectedDate.java` 核对成功观察、售前图书节点及可信预计日传递，依据 [data-model.md](data-model.md#任务来源和归属)（`SER01.YUJWCRQ`、`SER01.TJRQ05D`）、[data-model.md](data-model.md#任务来源和归属)（`SER02.YUJWCRQ`、`SER02.TJRQ05`）、[data-model.md](data-model.md#预计日期采信)（`t_review_oa_fact.expected_state`）。分别使用 `specs/007-update-review-scoring/e2e/ScoringDateProbe.java` 核对两类流程的五种状态和 SQL NULL，覆盖异常有无可信值、明确清空后再缺字段，向 T022 传递样本及预期。
- [X] T021 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRdTaskMapper.java` 核查研发任务状态筛选及负责人关联，依据 [data-model.md](data-model.md#任务来源和归属)（`t_rd_task.planned_end_date`、`t_rd_task.actual_end_date`） 和模型 RD_TASK 状态行。
- [X] T022 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputMapper.java` 核验按人归属、来源去重、待核与缺计划分类，逐一检查 T020 样本的 N、M、延期及异常原因，依据 [data-model.md](data-model.md#任务来源和归属)（`t_review_input.month`、`t_review_input.revision`、`t_review_input.source_type`、`t_review_input.source_key`、`t_review_input.fact_id`、`t_review_input.state`、`t_review_input.reason`）。
- [X] T023 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOverdueRules.java` 校验各月区间、完成截止及暂停日计入，依据 [data-model.md](data-model.md#任务来源和归属)（`t_review_input.planned_on`、`t_review_input.completed_on`、`t_review_input.overdue_days`）。
- [X] T024 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentDecision.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java` 将核定关联到本人的任务与审计，依据 [data-model.md](data-model.md#任务来源和归属)（`t_review_task.sheet_id`、`t_review_task.input_id`、`t_review_task.scope_reason`、`t_review_task.effective_deduction`、`t_review_task.adjustment_change_id`）。
- [X] T025 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java` 的 revisedTasks、totals 和 tier 核对 N、M、D 与两种奖励的计算顺序，按[个人计算](data-model.md#个人与组长的计算顺序)校验精度与最终限分。
- [X] T026 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 核对个人指标及计算说明按版落库，依据 [data-model.md](data-model.md#月份和版本)（`t_review_line.sheet_id`、`t_review_line.bonus`、`t_review_line.deduction`、`t_review_line.actual`、`t_review_line.score`、`t_review_line.status`）。
- [X] T027 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 验证核定、恢复与回执定位，拒绝对自动任务执行人工增删，核对多人同单时原子发布。
- [X] T028 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentHistoryMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java` 对齐月表、人员、上下文、调整详情与历史的人员范围、分页、原扣及实扣。
- [X] T029 [P] [US1] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewDeductionForm.vue` 和 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 核对减免、恢复、必填说明及冲突重读，确保回执指向原任务。
- [X] T030 [P] [US1] 在 `prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 与 `prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue` 核对当版角色、任务项、规则说明和实际得分，区分无计划提示与待核状态。
- [X] T031 [US1] 依据 `plan/plan-20261229-02-月度绩效考核加减分规则.md` 核对 SC-001 的 24 例，分别复算两类主营、共担及跨月结果，追踪任何差异到具体输入和实扣。

**检查点** 个人任务可独立对账，组长平均不作为个人分输入。

## Phase 4 — User Story 2　组长追溯平均成绩（P1）

**目标** FR-005。以 US1 个人结果为输入，两个任务指标分别形成组长成绩和同版参与依据。

**独立验收** SC-002，T21、T27、T28。固定个人分 49、52、56、50，平均 51.75 后得 51。分别核验两位组长、无组员、无任务组员，以及人员变化后同版更新。按[查看与验收矩阵](plan.md#组长依据的查看与验收)区分查看人和被考核人，完整授权组长本人复算误差为零，受限身份无越权明细。

### 测试与契约

- [X] T032 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewLeaderAverageIntegrationTest.java` 核实参与范围、平均取整、多人共担、组员变更、签批后贡献变化及两项依据的返回值。
- [X] T033 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentScopeContractTest.java` 按指标核验完整授权、来源完整但绩效范围受限、来源受限三种组合。分别断言 visibility、汇总字段与 average，并验证受限人员无法从关联查询获得参与人贡献。

### 实现与联验

- [X] T034 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 核验批次内个人分复用、按角色聚合及组长同版发布，按[组长公式](data-model.md#个人与组长的计算顺序)分开保存本人奖扣和组长结果。
- [X] T035 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 对照已保护组长的参与人和各人贡献，核对最终分未变时的保护逻辑，依据 [data-model.md](data-model.md#月份和版本)（`t_review_sheet.self_confirmation`、`t_review_sheet.approval`）。
- [X] T036 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceService.java` 按月表版次重建本人、组员、个人分及人数，核验来源与绩效范围两道条件，确保受限响应不返回平均明细且不改变参与集合。
- [X] T037 [US2] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 对齐 lines 的 average、participants、personalScore 及空值，核对跨页携带版次和期间版本。
- [X] T038 [US2] 在 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue` 展示本人分与两项平均依据，验证受限身份、无成员、长姓名换行和分页右对齐。
- [X] T039 [US2] 将 `specs/007-update-review-scoring/e2e/scoring.cjs` 现有默认登录结果标为管理员查看组长。另用 `specs/007-update-review-scoring/e2e/leader-access.sql` 和 `specs/007-update-review-scoring/e2e/leader-access.cjs` 创建隔离组长本人独立会话，只读打开本人技术支持、产品研发依据，分别验证完整授权和两种受限组合。对照 T21、T27、T28 同版后端结果，记录脱敏身份类别、目标岗位、月份、版次、两项可见性及复算或隐藏结果。禁止复用管理员令牌或运行管理员写入步骤。缺少对应身份、页面或接口证据时列为待办。

**检查点** 可见范围内两项均能复算，组长人工项仍仅使用本人数据。

## Phase 5 — User Story 4　管理员安全切换规则（P1）

**目标** FR-009。验证授权、生效、旧月读取与保护。按优先级先核对切换机制，最终全量联验在 US3 之后执行。

**独立验收** SC-004，T34。以一份冻结旧月和一份可刷新新月为输入，比较未配置、授权配置、重复启动、签批阻断。新月手动与自动同输入一致，旧月分数、依据及调整零变更。

### 测试与契约

- [X] T040 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewScoringCutoverIntegrationTest.java` 对照已授权、未授权、重复和相冲突的生效月配置，核查旧月读回及已签批阻断。
- [X] T041 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewLiveContractTest.java` 核验列表及 refresh-status 返回当前版次、阻塞原因与旧结果，拒绝越权读取。
- [X] T042 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewFreezeIntegrationTest.java` 覆盖 calculate、freeze 的授权、期间版本、未结月和来源变化冲突，核对冻结后拒写。
- [X] T043 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRefreshIntegrationTest.java` 比较自动与手动的输入水位、核算结果及无变化检查，核算失败时保留上个完整批次。

### 实现与联验

- [X] T044 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewExpectedMonthInitializer.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodMapper.java` 核对首次授权登记、锁定、审计和冲突处理，依据 [data-model.md](data-model.md#月份和版本)（`t_review_cutover.version`、`t_review_cutover.scoring_from_month`）。只在隔离副本演练。
- [X] T045 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshInputs.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshService.java` 核验截止日、名单和水位改变时的重检与保护暂停，依据 [data-model.md](data-model.md#月份和版本)（`t_review_period.cutoff_date`、`t_review_period.source_watermarks`、`t_review_period.state`）。
- [X] T046 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeService.java` 验证核算、自动刷新和调整复用相同候选结果，冻结前重新核验签批、名单与来源，失败时禁止局部发布。
- [X] T047 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshStatusService.java` 核对 calculate、freeze 及 refresh-status 的授权、业务错误与版本返回，保留旧月按原规则查询。
- [X] T048 [US4] 在 `prdmanage-frontend/src/views/performance/review/reviewRefresh.ts` 和 `prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue` 核对自动刷新、手动结果、受保护提示和切月后过期响应处理，避免不同版次混显。
- [X] T049 [US4] 按 `specs/007-update-review-scoring/quickstart.md` 对照 T34 的冻结历史与新月两条路径。将输入、分项、参与依据、调整与原版校验值逐一比较，旧月只执行读取。

**检查点** 隔离样本验证规则选择和保护，不在本阶段对真实月份重放核算。

## Phase 6 — User Story 3　考核人逐笔维护人工事项（P2）

**目标** FR-006～FR-008。月表整组与调整清单逐笔维护共享权限、校验、审计和总分算法。

**独立验收** SC-003，T22～T24、T29～T31。提案 2、2、3 实得 5，撤销 3 后实得 4。组员无管理入口且直调拒绝，组长违规一次得 3。无附件且有原因的 2.5 分表扬后为 12.5。复核规范、培训、无人工事项、OA 待核与总分。

### 测试与契约

- [X] T050 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentEventContractTest.java` 核验 events、changes 两入口的新增、替换零次、逐笔编辑、删除原因、旧格式及拒绝路径。
- [X] T051 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRevisedEventsIntegrationTest.java` 核对逐笔提案、表扬精度、普通项上下限、默认值及角色变化后历史保留。
- [X] T052 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentEventIntegrationTest.java` 对照事务、跨版标识、幂等与撤销历史，覆盖一条非法变更导致整组拒绝。
- [X] T053 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewManagementIntegrationTest.java` 核验管理员和同类组长职责边界，检查组员管理项隐藏后无法通过其他写入口绕过。
- [X] T054 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewValidTasksIntegrationTest.java` 验证 OA 未核实与无人工事项的正式成绩，结合 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRosterIntegrationTest.java` 和 `specs/007-update-review-scoring/e2e/ReviewTotalProbeTest.java` 对照个人待核、实际零分、期间待核但个人就绪时的总分与分项。

### 实现与联验

- [X] T055 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentEvent.java` 核对两入口内容解析及认定说明，依据 [data-model.md](data-model.md#人工事项)（`t_review_event.kind`、`t_review_event.quantity`、`t_review_event.recognized_points`、`t_review_event.provider`、`t_review_event.evidence_ref`、`t_review_event.description`）。
- [X] T056 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventMapper.java` 核查提案逐笔持久化、零次标记和跨版审计关联，依据 [data-model.md](data-model.md#人工事项)（`t_review_event.sheet_id`、`t_review_event.event_key`、`t_review_event.status`、`t_review_event.adjustment_change_id`）。
- [X] T057 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewIndicatorRules.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java` 的人工计分分支核对[五类事项](data-model.md#人工事项)、组合校验、提案原始合计与月实得。在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 的 scoreLines 核对名单、分项就绪与汇总入库，依据 [data-model.md](data-model.md#个人总分与待核)（`t_review_sheet.total`）。
- [X] T058 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java` 校验整组差异、零次替换、旧请求及逐条移除原因。核查旧请求缺原因删除或变更表扬时无审计和成绩残留。
- [X] T059 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java` 及 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java` 核对当版适用性、目标岗位和来源职责，验证人工 ADD、EDIT、REMOVE 产生同版记录和变更回执。
- [X] T060 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 对照[写入契约](contracts/reviews.md#写入与幂等)核验版本字段、整组保存与清单单笔保存的权限、错误及重放结果。
- [X] T061 [US3] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 和 `prdmanage-frontend/src/views/performance/review/reviewEvents.ts` 核查全组跨页读取、auditVersion、移除原因、提案键及认定分序列化，避免仅提交当前页。
- [X] T062 [P] [US3] 在 `prdmanage-frontend/src/views/performance/review/ReviewEventForm.vue` 与 `prdmanage-frontend/src/views/performance/review/ReviewEventFields.vue` 验证多笔提案新增、编辑、撤销移除、表扬原因与零次确认，允许多笔并存并保留逐笔校验。
- [X] T063 [P] [US3] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewManualForm.vue` 和 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 核对七类共用查询、人员范围、逐笔动作和提案封顶后继续录入，保证组员没有管理项写入口。
- [X] T064 [US3] 在 `prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 与 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentHistory.vue` 对照提案原分、封顶实得、非整数人工分及历史变更，核验个人待核显示与实际零分可区分、已就绪分项仍可查，并核验长标题、姓名链接换行和分页位置。
- [X] T065 [US3] 按 `specs/007-update-review-scoring/e2e/scoring.cjs` 核对两入口的提案、表扬及管理操作，再以专库证据补齐 T22～T24、T29～T31 的其余分支，逐项比对当版总分和拒绝后的数据。

**检查点** 两入口的同一事项可相互查证，无越权新增、静默删除或旧版覆盖。

## Phase 7 — Polish & Cross-Cutting Concerns　交付复核

**目标** 四个故事汇合，核对设计、业务用例、运行版本和遗留事项。已有证据足够时不重复执行有副作用的操作。

- [X] T066 [P] 对照 `design/model.md` 与 `design/数据库设计.md` 校验实体、V38、历史兼容与版本记录，若有差异同步递增相应文档版本并追加修订记录。
- [X] T067 [P] 对照 `design/详细设计.md` 和 `specs/007-update-review-scoring/contracts/reviews.md` 核验流程、错误、双入口权限及恢复策略，检查变更文档的修订记录。
- [X] T068 [P] 核对 `prdmanage-frontend/package.json`、`prdmanage-frontend/package-lock.json` 和 `prdmanage-backend/pom.xml` 的同版发布信息及更新简要，保留已有交付版本，后续实际改码时按规范升版。
- [X] T069 按 `specs/007-update-review-scoring/quickstart.md` 核验后端 28 个测试类的专库报告、前端类型与构建结果、Edge 脚本及最终 T34 联验。逐项核对 T020、T022 日期结论、T039 身份矩阵及 T057 总分分支，旧版通过记录不能替代新增核对证据。若存在修补，按影响重跑独占测试并比对双入口、调整后重算与冻结保护，区分跳过和通过。
- [X] T070 在 `plan/plan-20261229-02-月度绩效考核加减分规则.md` 核对 T01～T34 的输入、结果与证据，确认两类主营均覆盖，记录缺项和实际失败，不用默认构建数代替专库结果。
- [X] T071 按 `deploy/publish-local.py` 与 `specs/007-update-review-scoring/acceptance.md` 核对既有本地发布、备份、健康检查、登录页及启用审计，引用 T013 的独立恢复记录并确认旧版读取和数据比对均通过。仅当后续修补代码需要本地交付时遵循 AGENTS.md 的发布流程并重新核验当月授权与回退点。
- [X] T072 通过已授权的本地工作区打开 `prdmanage-frontend/src/components/common/ReleaseInfo.vue` 对应的版本弹窗，与同一实例登录页及发布清单逐项对照版本、时间、更新内容，将结果记入 `specs/007-update-review-scoring/acceptance.md`。无法观察时继续列为待办，不用隔离样本代替。
- [X] T073 依据 `specs/007-update-review-scoring/quickstart.md` 第 6 节核查本次独占资源归属，关闭测试进程并复查端口，仅清理本次产生且无用的样本与缓存。同步 `specs/007-update-review-scoring/acceptance.md` 的实际结果、未完成项和修订记录，保留回退证据。

**检查点** 开发、隔离验证与真实登录后观察分别登记。未观察到的入口不勾选。

## Dependencies & Execution Order

```text
Phase 1  T001～T005  →  Phase 2  T006～T013
                             ├─ US1  T014～T031 → US2  T032～T039 ┐
                             ├─ US4  T040～T049                   ├→ T066～T073
                             └─ US3  T050～T065                   ┘
```

- 默认顺序为准备、共享基础、US1、US2、US4、US3、综合验收。US2 的真实联动依赖 US1，独立验证可用固定个人分。US4 可以先在冻结快照上验证切换保护，涉及四个故事的最终结果在 T069 统一核对。
- US3 仅依赖共享基础即可准备人工样本。若并行推进不同故事，共享文件按下表串行合并，箭头表示同一文件上的先后顺序。T039 与 T065 各用恢复后的独立浏览器样本。
- T066～T068 在全部故事完成后可并行。T069 汇合复验，T070 对账，T071 对照发布，T072 单列真实会话，T073 收尾。T072 缺会话时不阻止资源清理，单独保留未完成状态。

| 跨故事共享文件 | 串行合并顺序 |
| --- | --- |
| MonthlyReviewScorer.java | T025 → T057 |
| ReviewRevisionMapper.java | T026 → T034 → T057 |
| ReviewAdjustmentService.java | T027 → T059 |
| ReviewAdjustmentController.java | T027 → T060 |
| MonthlyReviewSheet.vue | T030 → T064 |
| MonthlyReviewView.vue | T030 → T048 |
| MonthlyReviewService.java | T034 → T046 |
| monthlyReview.ts | T037 → T061 |
| MonthlyReviewController.java | T047 → T060 |
| scoring.cjs | T039 → T065 |

## Parallel Opportunities　分工示例

| 阶段 | 可同时安排的任务 | 汇合条件 |
| --- | --- | --- |
| 准备与基础 | T002～T004 分别核对依赖、隔离、样本。T005 后另行并行 T006～T009。 | T010 前完成结构、名单、模板、权限核对。 |
| US1 | T014～T018 各自核对测试后，T019～T021 分查三组来源。T028 后 T029 与 T030 分查两处界面。 | T022 合并分类，T031 核对个人结果。 |
| US2 | T032 核对平均参与与保护，T033 核对局部权限。 | T034 起使用同一批角色和个人结果。 |
| US4 | T040～T043 分查启用、状态、冻结和自动刷新。 | T044 前确认各分支预期，写库演练串行。 |
| US3 | T050～T054 分查测试，完成后 T055 与 T056 核查解析及存储。T061 后 T062 与 T063 分查整组和逐笔表单。 | T057 统一计分，T064 联查展示与历史。 |
| 综合验收 | T066～T068 分查模型、契约、版本。 | T069 起使用同一版程序与样本基线。 |

## Implementation Strategy

1. **最小可验收范围** 完成 T001～T031，使用隔离样本展示个人奖扣、实扣调整和恢复。此检查点不单独切换业务规则。
2. **增量核对** 接入组长平均、验证新旧切换保护、核对人工事项，分别按 SC-002、SC-004、SC-003 检查。每次变更同时检查上一个通过的故事。
3. **统一交付** 依照 34 例证据核销，单列 T072 的工作区实际观察结果。没有业务变更时仅维护验收记录。历史回算与外部部署均须另行授权。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 按四个用户故事建立 73 项任务，关联字段、接口、并行顺序、34 例验收和登录后复核。 |
| 1.0.1 | 2026-12-29 | 细化恢复演练、日期分支、组长本人会话与待核总分核验，补齐跨故事共享文件的合并顺序，保留 T001～T073。 |
| 1.0.2 | 2026-12-29 | 按既有证据及本轮隔离补验更新勾选状态，核对规则 3 实际方法和验收脚本。 |
| 1.0.3 | 2026-12-29 | 追加历史回算授权和个人月表保存保护两项整改任务，保留 T001～T073 的验收记录。 |
| 1.0.4 | 2026-12-29 | 完成 T074、T075，核对历史授权、依据一致性、整笔拒绝与正常调整，28 类专项测试共 324 项通过。 |

## Phase 8: Convergence

详见[专项验收](acceptance.md)。

- [X] T074 CRITICAL [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 和 `ReviewPeriodService.java` 中，对已发布过成绩的历史月份重新核算时，在常规核算权限之外校验可追溯的单独授权及月份范围。授权缺失或超范围时仅允许查看影响范围，禁止发布。保留当月正常核算和冻结、签字、批准保护。在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewScoringCutoverIntegrationTest.java` 用隔离样本验证仅有 CALCULATE、授权范围外、范围内和受保护结果，拒绝时原版本、调整和依据不变。per FR-009、Constitution III (missing)
- [X] T075 CRITICAL [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 为历史个人月表人工事项保存补齐原规则版本和来源快照一致性校验，覆盖管理员和旧格式请求。依据变化时拒绝整次保存并提示另行授权回算，禁止因修改一人事项而隐式按新输入重算全月。保留依据一致时有权进行的正常调整及关联计分。在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewScoringCutoverIntegrationTest.java` 以未冻结、未签批的历史月分别验证规则变化、来源变化及依据一致，核对拒绝后事项、本人和其他员工成绩、版本及原依据均未变。per FR-009、plan 禁止历史隐式重算、Constitution III (contradicts)
