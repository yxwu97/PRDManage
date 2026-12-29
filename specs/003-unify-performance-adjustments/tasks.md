---
description: "绩效调整清单七类事项与月度成绩联动的开发及验收任务"
---

# Tasks: 绩效调整清单七类事项与月度成绩联动

**功能** `003-unify-performance-adjustments` · 2026-12-23 · 版本 1.0.12
**输入** [规格 v1.0.3](spec.md) · [实施计划](plan.md) · [研究记录](research.md) · [数据模型](data-model.md) · [页面及接口](contracts/web.md) · [计分与发布](contracts/scoring.md) · [验证指南](quickstart.md)  
**项目依据** [宪法](../../.specify/memory/constitution.md) · [执行记录](../../plan/plan-20261223-02-绩效调整清单七类事项与月度成绩联动.md)

## 执行约定

- 文件路径从仓库根目录算起。后端使用既有 Java 21、Spring Boot、JDBC 和 Flyway，前端使用 Vue 3、TypeScript 和现有列表组件。新增文件按任务所列路径创建。
- 共 92 项，按编号执行。`[US1]` 至 `[US4]` 对应规格中的用户故事。`[P]` 表示在文末所列前置项完成后，同组任务可并行。共享文件的接入工作按顺序合并。
- 每个故事先把规格中明确要求的独立验收场景转成可复现的检查，确认缺失行为能被检出，再实现和复验。不同专库测试可分别执行，共用同一可写库的用例串行运行。
- 字段名链接指向 `data-model.md` 的定义。已有字段沿用项目版本化迁移，约束以链接所指模型及对应契约为准。新建或修改的规范、设计与验收文档同步维护版本和修订记录。
- 除本清单外，执行证据统一索引到项目实施记录。完成并复核后再勾选。

## Phase 1 · 准备工作

**目标** 固定工作树、隔离环境和可重复的验收样本。

- [X] T001 核对 `prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json`、`prdmanage-frontend/package-lock.json` 和现有 V31 迁移，按 [研究记录](research.md)梳理旧入口、月表规则版本与调用方，在 `plan/plan-20261223-02-绩效调整清单七类事项与月度成绩联动.md` 登记基线、未提交改动边界、下一空闲迁移号及回退依据。
- [X] T002 [P] 依据 `specs/003-unify-performance-adjustments/quickstart.md` 核实独立 MySQL、Redis、应用端口、文件目录、测试凭据来源与外部 OA 隔离，检查 `deploy/publish-local.py` 需要的 python3、StackPilot 入口和工作区清单，记录可用路径或缺失项。执行现状构建，在 `specs/003-unify-performance-adjustments/acceptance.md` 记录环境、命令、跳过项与现有故障。
- [X] T003 [P] 在 `specs/003-unify-performance-adjustments/e2e/adjustments.sql` 准备仅用于隔离库的增补样本。复用 `specs/002-monthly-performance-review/e2e/monthly-review.sql` 的目标断言，分离 40 单基线和扩展数据，覆盖四岗位、同名工号、五类 OA、多人同单、跨月研发、人工事项、缺角色和限权账号。保留可签批与冻结的独立副本。另备两类在任、待生效和已卸任组长、普通 EVENT 账号及仅具组内查看权限的账号。

**检查点** 能分别准备原始分数样本和扩展样本，两组数据互不污染。初始环境与任何未执行的步骤已记录。

## Phase 2 · 基础能力

**目标** 让同版读取、授权和数据结构可供所有故事复用。完成本阶段再接入业务页面。

- [X] T004 [P] 在 `prdmanage-backend/src/main/resources/db/migration/V32__review_adjustment_changes.sql` 中起草逐项历史表及其主键、外键、互斥检查、唯一键和检索索引，待 T007 完成后首次迁移。按 [`t_review_adjustment_change.id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.month`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.user_id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.indicator`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.source_type`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.source_key`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.event_key`](data-model.md#21-逐项变更历史-t_review_adjustment_change) 定义对象及跨版身份。若 T001 发现 V32 已占用，选用下一空号并同步 T004 和 T007 的路径。
- [X] T005 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentTypes.java` 定义查询、详情、调整、历史和回执的数据类型，按 [HTTP 契约](contracts/web.md)统一七类指标、标识与并发版本序列化、分值和错误语义。将变更元数据映射到 [`t_review_adjustment_change.operation`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.origin`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.actor_id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.changed_at`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.request_id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)。加入按授权判定的空状态原因、保存后定位信息和整组删除原因结构。
- [X] T006 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceEvaluationRules.java` 组合绩效调整和月表的人员范围，分别绑定部门参数。复用原对象策略校验研发、运维工单和其他支持单。为查询、计数、详情和历史提供同一授权条件，为写入提供逐动作校验。在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessPolicy.java` 接入[按人写权](contracts/web.md#人员写入范围)。使用 ReviewAssignmentMapper.roleAt 取操作月有效组长，目标岗位取所选月份已发布月表。系统管理员覆盖所有适用对象。组长仅同类组员，禁止本人、其他组长、跨组和仅持旧授权者，不为组长授予全员范围。
- [X] T007 补全 `prdmanage-backend/src/main/resources/db/migration/V32__review_adjustment_changes.sql` 的版本、差异和关联列，逐项实现 [`t_review_adjustment_change.from_revision`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.to_revision`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.cutoff_date`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.rule_version`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.fixed_deduction`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.description`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.before_value`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.after_value`](data-model.md#21-逐项变更历史-t_review_adjustment_change) 和 [`t_review_task.adjustment_change_id`](data-model.md#22-版本内归属与显示)、[`t_review_task.effective_deduction`](data-model.md#22-版本内归属与显示)、[`t_review_event.adjustment_change_id`](data-model.md#22-版本内归属与显示)、[`t_review_event.description`](data-model.md#22-版本内归属与显示) 的类型、校验和引用。同步落库 T005 中引用的动作、来源、操作人与请求元数据，保留原月表、旧分数和原迁移。
- [X] T008 在 `design/model.md`、`design/数据库设计.md` 同步新增实体、关系、字段约束、索引与恢复顺序，按 [迁移与恢复](data-model.md#4-迁移与恢复)复核差异并分别更新版本和修订表。
- [X] T009 按 `specs/003-unify-performance-adjustments/quickstart.md` 在空库及独立 V31 副本执行迁移和重复迁移，验证约束拒绝、既有分数、签批、历史记录与旧事件读取，在 `specs/003-unify-performance-adjustments/migration-evidence.md` 保存前后清点和局部失败恢复记录。

**检查点** 新增结构可读旧数据。未执行调整前无人工变更记录，旧模块行为和历史成绩保持不变。

## Phase 3 · US1 按月份和类型在一张清单核对七类事项（P1，MVP）

**目标** 在原入口使用同一套检索区、结果表和分页，按月份查看扣分与实际登记的事项。  
**独立验收** 使用已有月表和两名同名员工，只经「绩效调整清单」检索。上海当前月未核算时保留该月，跨年重置取新月，详情返回恢复条件。全部类型与七次单类查询的行键并集、数量完全相等。查询不改变月表或来源。

### 验收场景

- [X] T010 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentReadContractTest.java` 覆盖 context、月清单、people、detail 的成功、无权限、不可见对象、过期版本及空态。对照新旧月份分流，断言查询不建月、不触发 OA 或生成成绩。检查无数据与全部无权数据的响应一致，区分可见员工缺角色与关键词无匹配。校验选人和详情的动作仅覆盖获权目标，不能暴露隐藏人员。
- [X] T011 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentQueryIntegrationTest.java` 准备七类混排、同号异流程、同名不同工号和人员范围交叉样本，核对逐类并集、稳定翻页、可见总数、异常任务及旧成绩兼容。
- [X] T012 [P] [US1] 在 `specs/003-unify-performance-adjustments/e2e/adjustments-list.cjs` 编排真实登录、首次进入、重置、未核算、快速切月、返回及旧详情路径。在 `prdmanage-backend/src/test/java/com/prdmanage/common/ReviewAdjustmentClockTest.java` 注入测试专用 BusinessClock，按[跨年步骤](quickstart.md#上海跨年与查询状态)驱动浏览器同一会话跨过上海零点，核对请求月份、结果和窄容器分页。

### 实现

- [X] T013 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/LegacyPeriodPolicy.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentController.java` 增加 GET /api/performance-adjustments/context，取服务器上海业务月，区分未启用、停写准备及正式启用，保留旧 ID 路由和历史授权。按状态和启用月 M 取 [`t_review_cutover.state`](data-model.md#既有字段对照)、[`t_review_cutover.activation_month`](data-model.md#既有字段对照)。
- [X] T014 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java` 建立单版本范围与员工分页，按工号、姓名和授权确定可选人员。关联 [`t_review_period.month`](data-model.md#既有字段对照)、[`t_review_period.revision`](data-model.md#既有字段对照)、[`t_review_period.version`](data-model.md#既有字段对照)、[`t_review_period.cutoff_date`](data-model.md#既有字段对照)、[`t_review_period.rule_version`](data-model.md#既有字段对照)、[`t_review_period.source_watermarks`](data-model.md#既有字段对照)、[`t_review_period.state`](data-model.md#既有字段对照)、[`t_review_member.month`](data-model.md#既有字段对照)、[`t_review_member.user_id`](data-model.md#既有字段对照) 和 [`t_review_sheet.month`](data-model.md#既有字段对照)、[`t_review_sheet.user_id`](data-model.md#既有字段对照)、[`t_review_sheet.revision`](data-model.md#既有字段对照)、[`t_review_sheet.version`](data-model.md#既有字段对照)，水位仅供服务端校验，按月初姓名与授权工号区分同名员工，核对可见的岗位和人员状态。
- [X] T015 [P] [US1] 在 `prdmanage-frontend/src/api/performanceAdjustment.ts` 与 `prdmanage-frontend/src/api/monthlyReview.ts` 定义上下文和月清单的请求、结果类型与读取函数，支持人员搜索、详情、版本翻页和取消旧请求，保留旧接口。读取 availability 和 emptyReason，处理鉴权失败及不可见对象。
- [X] T016 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java` 实现授权过滤后的两分支 UNION ALL、统一关键词、稳定排序、总数和详情。自动分支关联 [`t_review_input.month`](data-model.md#既有字段对照)、[`t_review_input.revision`](data-model.md#既有字段对照)、[`t_review_input.source_type`](data-model.md#既有字段对照)、[`t_review_input.source_key`](data-model.md#既有字段对照)、[`t_review_task.sheet_id`](data-model.md#既有字段对照)、[`t_review_task.input_id`](data-model.md#既有字段对照)、[`t_review_task.indicator`](data-model.md#既有字段对照)、[`t_review_task.scope_reason`](data-model.md#既有字段对照)，按 [`t_review_input.state`](data-model.md#既有字段对照)、[`t_review_input.overdue_days`](data-model.md#既有字段对照) 判定有效逾期，区分不符合条件和已免扣的任务。人工分支按 [`t_review_event.sheet_id`](data-model.md#既有字段对照)、[`t_review_event.event_key`](data-model.md#既有字段对照) 取已登记事件。区分实扣为零、旧版未核定与未登记。
- [X] T017 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java` 组织同版查询，按[空状态表](contracts/web.md#空结果与访问边界)返回 availability、emptyReason 或统一错误，仅使用授权结果判断。按 [`t_review_line.sheet_id`](data-model.md#既有字段对照)、[`t_review_line.indicator`](data-model.md#既有字段对照) 读取同版分项及获权总分，裁剪敏感字段，统一旧记录缺失信息的显示语义。
- [X] T018 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 暴露 GET /api/performance/reviews/{month}/adjustments 及其 /people、/detail。校验月份、分页、筛选和互斥定位参数，按 [错误契约](contracts/web.md#权限与错误)返回错误，复核 `prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java` 中的入口校验。
- [X] T019 [P] [US1] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 实现只读详情抽屉，分类型展示来源、日期、考核截止日、逾期区间与天数、原扣、核定、实扣、人工依据和获准分差，打开及关闭时管理焦点。
- [X] T020 [P] [US1] 在 `prdmanage-frontend/src/layouts/AppShell.vue` 和 `prdmanage-frontend/src/router/index.ts` 保留原菜单与详情链接，按制度标记历史只读或停写状态，保证预览不开放写入，区分菜单进入与从详情返回。
- [X] T021 [US1] 在 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 复用 useListState、useBusinessList、useListReturn 和现有检索与结果组件，接入 T015、T019 和 T020。实现默认当月、重置、类型联动、员工与关键词、切月丢弃迟到响应、历史切回、空状态提示、结果列与状态、零值展示、受控换行和右下分页。首批月度清单仅开放读取。
- [X] T022 [US1] 复跑 T010～T012，按 SC-001、SC-002 对账不同页长下的行键、可见总数和来源明细。在 `specs/003-unify-performance-adjustments/acceptance.md` 记录月份转换、归档兼容、越权拒绝和原始成绩未变的证据。 SC-005 的完整查改计时只在 T064 执行。

**检查点** US1 可单独演示并验收。清单能自动显示既有扣分与人工记录，无须先登记修正。

## Phase 4 · US2 修正一名员工的一条自动扣分（P1）

**目标** 技术支持和研发任务均可按人逐条核定或恢复，保存后立即在清单及原月表对账。  
**独立验收** 不录入人工事项。核定一张逾期 4 天的支持单和一条逾期 2 天的研发任务，分别恢复。原扣 2 分核定 1 分后原扣增至 3 分仍实扣 1 分，降至 0.5 分只实扣 0.5 分。共享单给甲免扣后甲得 55 分，乙和组长仍各得 48 分。

### 验收场景

- [X] T023 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentChangeContractTest.java` 覆盖 POST /changes 的 SET、RESTORE 和 GET 月表 /lines/{indicator}，验证字段、说明、越界扣分、冒用来源、篡改身份、仅核算权限、旧版和重试响应。自动项新增及删除须拒绝。检查跨版 inputId 重建、来源键回查、修改后离开筛选范围及旧详情冲突。覆盖两类组长同组成功、跨组及自调拒绝、管理员调整组长、普通 EVENT 用户写入拒绝。
- [X] T024 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentScoringTest.java` 把 [计分样例](contracts/scoring.md#5-对账样例)映射为可复算断言，覆盖四岗位、五类流程日期及节点、图书节点、研发任务、跨月、缺日期、数量奖档位、无单、撤奖和分项上下限。
- [X] T025 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentWriteIntegrationTest.java` 验证共享任务及组长去重、固定值在重算和改派后的归属、签批冻结、重复提交、无净分变更和失败回滚，核对源业务单无写入。在同一规则 1 快照上分别验证清单要求先核算、管理员原月表整组保存仍可升级，签批受影响时两入口均回滚。增加组长整组保存触发规则升级或无关人员变更时拒绝的对照样本。

### 共用写入基础

- [X] T026 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java` 实现批量查找各业务键最后一次核定或恢复、追加单次调整明细和候选版关联，按 [`t_review_adjustment_change.actor_id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.request_id`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.from_revision`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.to_revision`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.origin`](data-model.md#21-逐项变更历史-t_review_adjustment_change) 定位批次，与原始依据及结果差异可对账。
- [X] T027 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSourceLock.java` 增加仅供清单使用的已发布期间校验。核对当前截止日对应的来源水位、月初名单、规则和个人版本，禁止隐式建月、换截止日或升级规则，原月表 PUT 与显式核算仍走既有刷新和规则升级路径。
- [X] T028 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 由 create 唯一负责跨版复制事件，补齐原键、版本、说明和历史引用，扩展 protectConfirmed，保留反馈、个人确认与批准，按 [`t_review_sheet.state`](data-model.md#既有字段对照)、[`t_review_sheet.self_confirmation`](data-model.md#既有字段对照)、[`t_review_sheet.approval`](data-model.md#既有字段对照) 核对保护状态，比较真实依据、核定状态、事件键和说明，避免因候选表自增 ID 改变产生假冲突。清单核定不得影响无关人员，原月表重算另对照同一输入下未应用本次事件的结果。
- [X] T029 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 中建立共用发布流程，复用 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java` 和 ReviewRequestMapper。按 [单次发布](contracts/scoring.md#4-单次发布与拒绝路径)验权、去重、锁定期间和人员、核对签批、计算候选版、在来源锁内复验、追加审计并按版本切换。紧凑目标与完整内容摘要分离，重试重新验权，错误整笔回滚。按服务端路由选择清单固定版或原月表重算，执行 T025 的升级兼容用例后再开放写入。首次接入时即替换原月表 events 的全局 EVENT 门槛，统一调用 T006 逐人复核并保护零次操作，保留其他月表动作授权。组长不能触发升级或改动他人。

### 逐笔计分与接入

- [X] T030 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentDecision.java` 解析 SET、RESTORE 并验证说明、人员和任务归属。按 [`t_review_adjustment_change.fixed_deduction`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.description`](data-model.md#21-逐项变更历史-t_review_adjustment_change) 与 [核定规则](contracts/scoring.md#2-单笔核定与奖励)计算本版实扣、限制原因和恢复状态，按人、月、指标、来源隔离，处理失去资格和再次纳入。
- [X] T031 [P] [US2] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 增加调整命令、版本、请求号、返回引用和月表依据字段，复用公共错误处理。相同内容重试沿用原请求号，改动后生成新请求号。接入 locator、稳定来源键和变更号重读。扩展个人月表 adjustmentActions，缺失时不得推导写权。
- [X] T032 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 按 [任务来源表](contracts/scoring.md#1-月份与任务)复核取数，在个人与组长范围去重完成后批量合并 T026、T030，持久化 [`t_review_task.effective_deduction`](data-model.md#22-版本内归属与显示)、[`t_review_task.adjustment_change_id`](data-model.md#22-版本内归属与显示)。保留原天数、日期和归属，BSCM04 仅走原工单一次，RD_TASK 沿用本系统任务键。
- [X] T033 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRuleSet.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java` 按个人逐单实扣计算扣分、支持单量奖和无逾期奖，覆盖最后一笔免扣与恢复，保留两版规则待核差异。按 [`t_review_line.base`](data-model.md#既有字段对照)、[`t_review_line.bonus`](data-model.md#既有字段对照)、[`t_review_line.deduction`](data-model.md#既有字段对照)、[`t_review_line.score`](data-model.md#既有字段对照)、[`t_review_line.status`](data-model.md#既有字段对照) 和 [`t_review_sheet.total`](data-model.md#既有字段对照) 重算分项及总分，研发无支持奖励。
- [X] T034 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceService.java` 及 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java` 统一清单与月表依据的原扣、核定、实际扣分、原因及受权差异引用。对旧任务按模型兼容，对无权限的历史与分差执行裁剪。通过来源类型与来源键或变更号解析本版任务，校验旧版和权限收回。在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java` 由 T006 生成个人 adjustmentActions，覆盖既有月表入口。
- [X] T035 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java` 接通 POST /api/performance/reviews/{month}/adjustments/changes 的自动操作，按 T006 验证目标员工的编辑资格、查看范围及原单权限。接入 T029～T034，返回新版本引用和 [locator](contracts/web.md#保存后定位)并拒绝其他未开放动作。
- [X] T036 [P] [US2] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewDeductionForm.vue` 实现核定、说明、恢复和取消，明确区分空值、免扣与恢复。失败时保留输入，冲突时提示核对版本，禁止自动重放。
- [X] T037 [P] [US2] 在 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue` 同步展示原始逾期与核定结果，收到保存成功通知或重新进入时刷新当前个人、依据和总分，作废旧版本缓存。在 `prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 依据个人 adjustmentActions 显示维护入口，移除以全月 EVENT 判断个人可写的逻辑。
- [X] T038 [US2] 在 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue`、`prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 接入 T036 和 T037，按行权限及期间状态开放查改，保存后按回执新 inputId 或稳定来源键刷新，移出筛选仍用 changeId 复核、显示前后差异，保留筛选和页码。
- [X] T039 [US2] 执行 T023～T025 及 `specs/003-unify-performance-adjustments/quickstart.md` 的 40 单步骤，记录技术支持 50.5 → 51 → 57 → 51 → 50.5、研发恢复、同源连续三次重算及他人结果，在 `specs/003-unify-performance-adjustments/acceptance.md` 对照清单、个人依据、分项和总分。

**检查点** 只读保护、重试和回滚通过后才开放自动修正。保存即可完成重算，无须手动再核算。

## Phase 5 · US3 按类型维护五类人工事项（P1）

**目标** 在清单和月表维护同一批研发规范、培训体系、客户满意度、人员管理及合理化建议记录。  
**独立验收** 在无自动扣分的月份由管理员对一名组长完成五类增查改删，另用组员验证人员管理限制。组长规范分依次为 7、4、10，培训为 5、7、0、5，客户投诉和表扬并存时为 11，删除投诉后为 13，人员管理为 3、5，提案增量为 3、5、0。

### 验收场景

- [X] T040 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentEventContractTest.java` 覆盖 POST /changes 的 ADD、EDIT、REMOVE 和原 PUT /users/{userId}/events。校验五类载荷、不可改归属、按实际差异授权、零次替换、提案重复、旧客户端缺说明和越界认定分。核对 auditVersion=2 的逐键删除原因、旧格式缺失标记及删空末页后的变更号复核。覆盖管理员和两类组长在两个入口的增改删、核实零次和替换零次，组长不得维护人员管理。
- [X] T041 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentEventIntegrationTest.java` 验证五类独立验收分数、同项多事件交叉编辑、逐条删除与原组保存、连续重算三次、旧字段完整保留、无净分变化仍留痕，核对两版规则的最后一条删除行为。覆盖原 PUT 刷新及规则升级、每版仅复制一次、未变行元数据完整、同批净分差只展示一次。

### 实现

- [X] T042 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentEvent.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewIndicatorRules.java` 实现 [人工事项规则](contracts/scoring.md#3-人工事项和汇总)及 [命令校验](contracts/web.md#写入命令)。按 [`t_review_event.indicator`](data-model.md#既有字段对照)、[`t_review_event.kind`](data-model.md#既有字段对照)、[`t_review_event.quantity`](data-model.md#既有字段对照)、[`t_review_event.recognized_points`](data-model.md#既有字段对照)、[`t_review_event.provider`](data-model.md#既有字段对照)、[`t_review_event.evidence_ref`](data-model.md#既有字段对照)、[`t_review_event.status`](data-model.md#既有字段对照) 核对每笔事项，同时校验适用岗位、说明及提案唯一性，区分无记录、明确零次和显式零分。
- [X] T043 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventMapper.java` 按 [`t_review_event.sheet_id`](data-model.md#既有字段对照)、[`t_review_event.event_key`](data-model.md#既有字段对照) 定位候选版事项，实现按键增改删、显式零次增撤及完整读回，保留 T028 已复制的 [`t_review_event.adjustment_change_id`](data-model.md#22-版本内归属与显示)、[`t_review_event.description`](data-model.md#22-版本内归属与显示) 和 [`t_review_event.version`](data-model.md#22-版本内归属与显示)，旧值缺失时不猜测操作人。禁止再次跨版复制。
- [X] T044 [P] [US3] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 扩充逐条人工命令与旧整组事件类型，保留事件键、原说明、确认标志及依据，支持获取同版完整指标事件和核实零次状态。传递 auditVersion、removalReasons 和替换零次确认，识别服务端生成的 eventKey 和删除标记。
- [X] T045 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java` 将清单单笔维护与月表整组提交转换为统一的事件差异，识别被删项和未变项。按 T006 及实际动作逐条验权，避免整组清空、跨指标复用旧键、用局部分页覆盖全组或无确认替换零次。按[整组审计](contracts/web.md#整组变更与审计)检查原因与被删键一一对应，拒绝新格式缺失、重复、越组或多余原因。
- [X] T046 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 将 T045 纳入 T029 的事务与计分。逐项写入变更并绑定新版本，删除保留原依据和原因，按批次只算一次实际分差。原 PUT 正常重算时拆分刷新差额与人工净影响，先拒绝会升级规则或影响非目标人员的组长操作，删除末条按本次生效规则计算。
- [X] T047 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java` 分别接入清单三种人工命令及原月表整组入口。保持原回执兼容，不再按全局 EVENT 放行，确保清单、月表越权拒绝及签批保护一致，按入口区分规则升级条件，在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java` 按岗位和操作权限返回 allowedCreates 与行操作。由 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java` 解析新增及删除回执，按 changeId 提供有权差异摘要，删除无需当前行存在。
- [X] T048 [P] [US3] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewManualForm.vue` 实现人工新增、详情回填、编辑和删除确认。全部类型时只选人工项，指定类型时预填，已有项锁定归属，展示替换零次提示和删除影响。校验新录字段，保留旧长值。清单删除逐笔填写原因，通过 description 提交。
- [X] T049 [P] [US3] 在 `prdmanage-frontend/src/views/performance/review/ReviewEventForm.vue` 和 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue` 复用一致的指标提示与数据结构，保留完整事件键、依据、说明和未改事项，显示默认、已核实零次及实际零分差异，按真实增删改能力控制操作。对比原事件集收集逐条说明和删除原因，提交新版审计格式，替换零次须确认。
- [X] T050 [US3] 在 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 和 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 接入 T048，按类型和候选人能力控制新增与行操作，保存后刷新双方并显示实际分差。删空末页时回到最近有效页，新增按回执 eventKey 打开，删除后按 changeId 读摘要，无须等待 T056。
- [X] T051 [US3] 复跑 T040～T041，按 SC-003 在两个入口交替保存和删除，复查其他事项、员工、月份和已确认记录不变。将五类逐笔复算及拒绝场景结果写入 `specs/003-unify-performance-adjustments/acceptance.md`。逐项核对新旧客户端审计、来源刷新差额和签批保护。核对没有全员权限的两类组长可以处理同类组员，管理员才可维护组长事项。

**检查点** 五类在两个入口可交叉维护，任意一笔保存后都能在清单与月表核对同一事实。

## Phase 6 · US4 保护已确认成绩并追溯调整（P2）

**目标** 补齐受权历史查询、操作追踪和跨入口保护复验。写入保护随 US2、US3 生效。  
**独立验收** 使用已有调整历史、可编辑乙、已签或已批甲、冻结月及受限账号。可独立修改乙，涉及甲或冻结月时拒绝。两人提交同版修改只接受首笔有效写入，同号重试不重复。失败时调整与成绩都停留在原版。

### 验收场景

- [X] T052 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentHistoryContractTest.java` 验证 GET /history 按当前行、变更号或个人指标分页查阅，覆盖已删除、失去资格、原单权限收回、历史月份和隐藏分差，比较受限身份的计数、详情、重试与原单访问。
- [X] T053 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentConcurrencyTest.java` 用隔离会话覆盖同号同文与异文、同时核算、签字、批准、反馈、冻结、来源改变及发布前异常。验证旧版拒绝、无单边落库、已签人员依据不变及无关人员可写。覆盖组长资格失效、调岗、待生效角色及撤权后重试，两入口均无越权。

### 实现

- [X] T054 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentHistoryMapper.java` 由稳定业务键或 changeId 定位同人同指标历史，复核原归属和当前权限后再分页。按 [`t_review_adjustment_change.before_value`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.after_value`](data-model.md#21-逐项变更历史-t_review_adjustment_change)、[`t_review_adjustment_change.to_revision`](data-model.md#21-逐项变更历史-t_review_adjustment_change) 还原每版差异，支持无当前行的历史，不合并不同流程同号记录。
- [X] T055 [P] [US4] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 增加历史分页、已失效目标查询及受限差异响应，分别处理空结果、404、冲突、冻结与证据字段缺失。
- [X] T056 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java` 接入 GET /api/performance/reviews/{month}/adjustments/history。按批次展示实际分差、原始依据、时间和操作人。重验权限，不能根据缺失的历史值反推总分。
- [X] T057 [US4] 在 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentHistory.vue`、`prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 和 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 增加行历史及按月份、员工、指标查历史的入口，让删除或不再计分的事项仍可追溯。可见但受保护的记录只读，显示冲突处理提示，长文本换行且分页右对齐。
- [X] T058 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java` 复核并补齐两入口对删除后重试、旧版、来源变动及授权收回的检查。仅留必要日志引用，核查旧详情、已有导出与直达请求无旁路。复查旧 EVENT、通用动作及伪造目标员工均不能绕过人员写入范围。
- [X] T059 [US4] 复跑 T052～T053 和此前全部拒绝路径。在 `specs/003-unify-performance-adjustments/acceptance.md` 列出 SC-004 的身份、动作、版本、保护状态、预期结果与实际结果，逐项核对不可见信息、重复变更和部分提交均为零。

**检查点** 允许的每一项变更可复原原因与前后分差。受限账号和并发失败路径无法改变或读出受保护结果。

## Phase 7 · 集成验收与交付

**目标** 从真实入口完成回归、性能核对、恢复演练与本地发布。

- [X] T060 [P] 在 `design/详细设计.md` 对照 [页面与接口契约](contracts/web.md)及 [计分与发布契约](contracts/scoring.md)更新入口、接口、授权、事务、重试和错误处理，复核 T008 两份设计与最终实现一致，按文档分别递增版本并追加记录。
- [X] T061 [P] 在 `specs/003-unify-performance-adjustments/query-review.md` 保存独立环境下 100 人、1 万任务和混合事件的执行计划、查询次数、列表、详情与保存耗时。比较既有月表基准，复查逐行查询、额外 OA 调用、权限过滤顺序及 10/20/50/100 分页一致性。
- [X] T062 [P] 按 `specs/003-unify-performance-adjustments/quickstart.md` 在第三个隔离实例验证同批程序、配置、数据库及文件可恢复，涵盖新增调整后的增量留存、旧包停写和恢复后版本、历史、成绩、签批、附件对账，在 `specs/003-unify-performance-adjustments/recovery.md` 记录可执行的恢复步骤和结果。
- [X] T063 同步 `prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json` 的版本及 releaseInfo 更新简要，更新 `prdmanage-frontend/package-lock.json`。核对前后端一致且新版本未占用，记录候选版本。
- [X] T064 按 `specs/003-unify-performance-adjustments/quickstart.md` 重跑候选包 Maven 构建、隔离集成回归、前端类型检查及打包。使用真实登录验收两个入口及新旧制度。仅在此阶段验收 SC-005，以已知工号和单号完成 10 次查改复核，至少 9 次在 60 秒内正确复述前后扣分。在 `specs/003-unify-performance-adjustments/acceptance.md` 关联 SC-001～005 的证据、跳过项与实际结果。复核管理员、两类组长、组员和仅有旧 EVENT 的用户，保留两个入口正反例。
- [X] T065 按 `deploy/README.md` 复查 T002 的发布依赖、获准的本地目标、迁移方式及同批备份。按工作区配置执行 `python3 deploy/publish-local.py` 并核对候选版本增量迁移，若需独立迁移则在启用新版前使用同版包完成。复核原运行状态、运行中工作区重启、就绪、版本、更新简要和两处正常入口。迁移或运行验证失败时停止切换，按 T062 处理。
- [X] T066 在 `plan/plan-20261223-02-绩效调整清单七类事项与月度成绩联动.md` 汇总执行状态、复算差异、构建及发布结果、未完成项和证据路径，递增版本并追加修订。停止本次测试进程和子进程、确认端口释放，按归属清理临时资源。核对 `release/current` 与最近一个历史版本，保留有效备份和验收证据。

**检查点** 逐项复核 SC-001～005 和运行版本。未执行或失败的步骤保留未完成状态，列明原因。

## 依赖关系与执行顺序

```text
准备 T001～T003
  └─ 基础 T004～T009
       └─ US1 统一查询 T010～T022（首次独立验收）
            └─ US2 验收场景与共用写入保护 T023～T029
                 ├─ US2 自动修正 T030～T039
                 └─ US3 人工事项 T040～T051
                      ↓ 两类写入均通过
                 US4 追溯与保护 T052～T059
                      └─ 集成与交付 T060～T066
```

- 准备与基础阶段各自完成后再进入下一阶段。T007 等待 T004～T006，T008、T009 紧随其后。US1 只依赖准备和基础能力。通过 T022 后可直接验证原始数据。US2、US3 共享 T029 的发布服务，两者可用独立数据分别验收。T006 完成按目标授权，T029、T034、T037 接通旧入口、个人动作和界面后，T039 必须先通过目标权限及旧接口兼容回归。
- US3 的事件规则、存取和表单可脱离自动扣分样本验证。共用文件按 T031 → T044、T035 → T046～T047、T037 → T049、T038 → T050 的顺序合并。T051 还须等待 T039 释放验收记录。T040～T045 可先独立准备并验证事件差异，最终联调使用仅含人工记录的样本。
- US4 的历史查询在两种变更都能留痕后联调。人员、权限、版本、签批与来源保护从首次写入起即为验收条件。最终集成依赖四个故事验收完成。
- 下表中同一行的并行组从指定前置项完成后启动。组内各项修改不同文件，下一组等待所列依赖完成。其余任务按编号和上述依赖串行合并。共用数据库、工作区、发布目录和验收记录各自只允许一个写入者。

### 并行执行示例

| 阶段 | 前置完成 | 同组任务 | 分工 |
| --- | --- | --- | --- |
| 准备 | T001 | T002、T003 | 环境与样本 |
| 基础 | T002、T003 | T004、T005、T006 | 历史结构、公共类型、授权 |
| US1 | T009 | T010、T011、T012 | 读取契约、分页对账、页面流程 |
| US1 | T010～T012 | T013、T014、T015 | 制度上下文、月表范围、读取客户端 |
| US1 | T018 | T019、T020 | 明细抽屉与菜单路由 |
| US2 | T022 | T023、T024、T025 | 调整契约、计分样例、写入保护 |
| US2 | T023～T025 | T026、T027、T028 | 变更存取、期间核对、已确认保护 |
| US2 | T029 | T030、T031 | 个人核定规则与前端命令 |
| US2 | T035 | T036、T037 | 修正表单与月表依据 |
| US3 | T022、T029 | T040、T041 | 逐条命令与整组联动验收 |
| US3 | T040～T041、T031 | T042、T043、T044 | 事件校验、事件存取、人工命令 |
| US3 | T037、T047 | T048、T049 | 清单表单与月表表单 |
| US4 | T039、T051 | T052、T053 | 历史可见范围与并发保护 |
| US4 | T052～T053 | T054、T055 | 历史查询与前端契约 |
| 交付 | T059 | T060、T061、T062 | 正式设计、性能采集、独立恢复演练 |

## 需求与验收对应关系

| 需求 | 实施任务 | 验收任务 |
| --- | --- | --- |
| FR-001～004 清单、当月与制度切换 | T013～T021、T048～T050 | T010～T012、T022（SC-001） |
| 综合操作效率 | T021、T038、T050 | T064（SC-005，最终集成） |
| FR-005～006 自动取数与逾期 | T014、T016～T017、T032～T034 | T011、T024、T039（SC-002） |
| FR-007～009 人员隔离、核定与奖励 | T026～T038 | T023～T025、T039（SC-002、SC-003） |
| FR-010～011 五类事项及零次 | T042～T050 | T040～T041、T051（SC-003） |
| FR-012～013 同步计分、留痕与对账 | T026～T035、T043～T050、T054～T057 | T039、T051～T053、T059（SC-003、SC-004） |
| FR-014～015 权限、只读与并发 | T006、T013～T018、T027～T029、T034～T037、T045～T047、T054～T058 | T010、T023、T025、T040、T051～T053、T059、T064（SC-004） |

## 实施策略

1. **首批交付** 完成 T001～T022，仅在原入口演示七类统一查询、当月默认值和历史只读。用同一版本的行键、总数与来源证明查询正确。
2. **逐步开放写入** 共用保护就绪后，按 US2、US3 的独立验收结果分别接入个人修正和五类人工维护。每批完成后回归前一批能力。
3. **最终交付** 补齐历史访问、保护复验、恢复和计时证据，确认候选包具备本地发布条件，再按项目规范发布并记录实际状态。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 建立四个用户故事的开发与验收任务，关联字段约束、依赖顺序、并行安排和交付步骤。 |
| 1.0.1 | 2026-12-23 | 细化九项审查意见涉及的实现、依赖与回归检查，保留原任务编号。 |
| 1.0.2 | 2026-12-23 | 登记编码、专库回归、浏览器验收及本地交付进展。 |

## Phase 8: Convergence

- [X] T067 [US4] CRITICAL 修正 `ReviewAdjustmentHistoryMapper.java` 的批次分差归属。清单替换已核实零次时保留 CLEAR_ZERO 和 ADD 两笔审计，按同月、同人、同指标、同一发布批次只展示一次分项和总分变化。扩展 `ReviewAdjustmentHistoryContractTest.java`，覆盖清单及月表、跨页、按事件查阅和受限账号，核对明细与实际成绩变化一致 per Constitution III, FR-013, T046, T056 (contradicts)
- [X] T068 [US2] HIGH 在 `ReviewAdjustmentHistoryMapper.java`、`ReviewAdjustmentQueryService.java`、`monthlyReview.ts` 和 `ReviewAdjustmentHistory.vue` 按变更关联的原版输入还原业务编号、计划日、完成日或当时截止日、逾期区间和天数。验证技术支持与研发任务改期、改派或退出计分后仍可查原依据，旧值缺失如实标示，撤回原单权限后不返回明细 per FR-008, FR-013, US2/AC4, US2/AC8, T054 (partial)
- [X] T069 [US4] HIGH 接通 `MonthlyReviewView.vue`、`ReviewEvidenceDrawer.vue` 和 `ReviewEventForm.vue` 的调整复核。利用受权变更号或批次定位信息，在月表按新版本直接核对同人同项的依据、原因和实际分差。整组保存含删除时保留逐笔定位，分开显示来源或规则刷新与人工净影响。兼容旧 PUT 调用方，回归零分差、受限字段和版本冲突 per FR-012, FR-013, plan §阶段 1 第四节, T034, T037, T046, T049 (partial)
- [X] T070 [US3] HIGH 在 `ReviewAdjustmentQueryMapper.java`、`PerformanceAdjustmentList.vue` 和 `ReviewAdjustmentDetail.vue` 区分既有事项说明和本次变更说明。旧月表编辑未提供说明时，明确标记本次缺失并保留原文，避免将原说明归给本次操作人。扩展 `ReviewAdjustmentEventContractTest.java`，核对两人先后修改后的清单、详情、历史及原事项内容 per FR-003, FR-013, US4/AC5, T017, T045 (partial)
- [X] T071 [US3] HIGH 扩展 `ReviewAdjustmentEventIntegrationTest.java` 与两入口验收，逐类验证五项人工事项的新增、查阅、编辑、删除。补齐培训 5→7→0→5、客户满意度编辑、人员管理删除恢复 5 分、提案对总分贡献 3→5→0 等路径。逐步比对清单、个人依据、分项、总分及其他事项不变，在 `acceptance.md` 记录逐笔复算结果 per SC-003, US3/AC1–AC6, T041, T051 (partial)
- [X] T072 [US2] MEDIUM 在 `ReviewAdjustmentDetail.vue` 和 `ReviewAdjustmentImpact.vue` 标明最近一次调整分差所属的起止版本及来源，与当前版本的实扣、分项和总分分开显示。验证核定 1 分后重算使原扣降至 0.5 分，当前实扣为 0.5 分，旧调整差额仍归原批次 per FR-008, FR-013, US2/AC8, T019, T038 (partial)
- [X] T073 [US2] MEDIUM 在 `ReviewAdjustmentChangeContractTest.java` 与 `e2e/adjustments-write.cjs` 补测按旧说明筛选再修改说明的场景。断言保存后该行退出筛选、条件保留、页码有效，凭新版本回执直接定位原员工原任务并核对实扣和分差，不能误开相邻行 per US2/AC9, FR-013, T023, T038 (partial)
- [X] T074 MEDIUM 在隔离恢复演练中加入可辨识的非空测试附件，按同批应用、配置、数据库及文件备份恢复，核对文件内容、业务关联和授权读取，在 `recovery.md` 补记前后清单与实测结果 per plan §验收、迁移与交付, T062 (partial)
- [ ] T075 MEDIUM 使用隔离样本由经办人按已知工号和单号完成 10 次查找、修正和复核，在 `acceptance.md` 单独记录实操耗时及原扣和修正结果复述正误，核验至少 9 次在 60 秒内完成且复述正确。保留自动化计时并与真人结果分列 per SC-005, T064 (partial)
- [X] T076 MEDIUM 使用有效且获授权的本地登录会话，从正常菜单只读复核当前发布版本的绩效调整清单与月度考核，核对同月版本、可见依据和授权操作，在 `acceptance.md` 记录实际结果。保持真实成绩、签批和账号配置不变 per plan §验收、迁移与交付, T065 (partial)

本轮 T075 已完成 7 次计时提交，其中 5 次在规定时间内复述正确，另 2 次复述正确但超时。经办人决定暂不重测。T076 尚未使用本地授权登录会话复核。两项均保留未完成，详见[验收记录](acceptance.md)。

### 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.3 | 2026-12-23 | 追加第 8 阶段 T067～T076，登记分差对账、依据追溯、两入口复核及待补验收。 |
| 1.0.4 | 2026-12-23 | T067～T074 完成。经办人计时、切换后登录验证分开登记。 |
| 1.0.5 | 2026-12-23 | 登记 T075 部分完成且暂不重测，T076 等待授权登录后复核。 |

## Phase 9: Convergence

- [X] T077 [US4] CRITICAL 裁剪原月表整组保存回执中的全月待核人数。在 `MonthlyReviewService.publish` 区分显式核算与事件保存，保证只有获准查看全月统计的人员能收到全月 pendingCount。复查 `ReviewWriteGuard.once` 读取既有回执及重试时的当前授权，避免权限缩小后继续返回旧统计。保留获权核算调用方契约。在 `ReviewAdjustmentConcurrencyTest.java` 和 `ReviewAdjustmentEventContractTest.java` 加入可见组员之外另有待核人的对照，验证两类受限组长首次保存、同号重试与权限收窄，核对不暴露范围外人数且不重复发布 per Constitution III, FR-014, US4/AC3, SC-004, T029, T047, T058 (contradicts)
- [X] T078 [US4] HIGH 修正 `ReviewAdjustmentQueryService.history` 对当前清单行的依赖。按来源类型和稳定来源键、人工事项键查询时，在 `ReviewAdjustmentHistoryMapper.java` 依据变更对应版本核对原归属和当前权限。保留当前详情与 inputId 的版本校验。扩展 `ReviewAdjustmentHistoryContractTest.java`，核对任务改派、退出计分、事项删除后按原键和变更号查询的一致性，同号不同流程互不混用，不可见对象与不存在对象的响应一致 per FR-008, FR-013, FR-014, US2/AC4, US2/AC8, T052, T054, T068 (partial)
- [X] T079 [US2] HIGH 补齐清单保存回执在新版本冲突后的直接定位。在 `PerformanceAdjustmentList.vue`、`ReviewAdjustmentHistory.vue` 和对应查询服务中，凭已授权 changeId 直接取回本次变更或定位所在页，保留同条记录的分页历史。用同一任务后续再变更超过一页的样本验证刷新后可直接核对原回执的依据、原因和分差，原筛选保留，撤权后停止展示 per FR-013, US2/AC9, T031, T038, T055, T057, plan §阶段 1 第四节 (partial)
- [X] T080 [US2] HIGH 补全研发任务免扣、恢复和连续重算的逐步对账。在 `ReviewAdjustmentWriteIntegrationTest.java` 和 `e2e/adjustments-roles.cjs` 复用跨月共享研发任务，每步核对同版清单、个人产品研发依据、原扣与实扣、分项及月度总分。验证原扣 1 → 实扣 0 → 恢复 1，技术支持奖励、其他责任人和组长不受影响，三次重算无重复。将复算值和实测值写入 `acceptance.md` per SC-003, FR-007, FR-008, FR-012, US2/AC2, T025, T039 (partial)
- [X] T081 [US4] MEDIUM 完善组长遇到规则升级或需刷新他人成绩时的拒绝提示。在 `MonthlyReviewService.java`、`ReviewSheetMapper.java` 与两入口表单中保留整笔拒绝，明确提示无核算权限者联系有核算权限的人员。覆盖两类组长的 409 提示、版本不变、没有自动重放和不披露他人信息，保留管理员的既有核算路径 per US4/AC7, FR-012, FR-015, T025, T029, T036, T049 (partial)
- [X] T082 [US1] MEDIUM 在 `MonthlyReviewView.vue` 和个人月表 `MonthlyReviewSheet.vue` 的正常查看路径显示当前发布版 revision，与调整清单使用同一口径，区分预览、未核算与已发布。通过两入口测试核对无调整历史时和保存刷新后的版号。与 T076 共用一次由用户在本地浏览器执行的授权只读复核，按实际发布版本和同月同人登记版号、依据和可用操作，不在真实工作区提交变更 per FR-013, T037, T065, T076, plan §验收、迁移与交付 (partial)
- [X] T083 [US4] MEDIUM 在 `acceptance.md` 补齐 SC-004 验收对照表。关联现有契约、双会话和两入口验证证据，按身份、目标、动作、版本、签批或冻结状态分别列出预期与实际结果，包含拒绝、重复提交、撤权、并发及失败回滚。缺少证据的路径在隔离环境核实，标明未执行项，避免记录敏感正文 per SC-004, T053, T058, T059 (partial)
- [ ] T084 MEDIUM 暂缓执行，按经办人决定本次不重测。后续经办人明确恢复验收时，与 T075 共用一组完整的 10 次隔离操作。使用 `e2e/adjustments-operator.cjs` 记录按工号和单号查改复核的用时及原扣、实扣复述正误，按至少 9 次在 60 秒内答对判定。在 `acceptance.md` 保留首组 7 次提交、5 次限时达标的记录，新组与自动化分列，不用保存间隔补算 per SC-005, T064, T075 (partial)
- [X] T085 [US2] LOW 在 `ReviewTemplates.java` 与月表展示处明确技术支持无逾期奖励按有效单实际扣分判断。说明有有效单且逐单实扣全为零时加 5 分，含全部免扣，恢复正扣分后撤奖。核对原始逾期天数仍可见，文案与 `MonthlyReviewScorer` 结果一致，保留历史发布数据 per FR-009, US2/AC7, T033, T037 (partial)

### 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.6 | 2026-12-23 | 追加第 9 阶段 T077～T085，跟踪统计授权、历史定位、研发对账、两入口提示及验收。T075 暂缓，T076 等待本地授权只读复核。 |
| 1.0.7 | 2026-12-23 | 实施第九阶段权限裁剪、历史定位、研发对账、月表版号与提示。按隔离验证和本地只读复核的实际结果更新任务状态。 |

## Phase 10: Convergence

- [X] T086 [US4] CRITICAL 修正组长个人月表的有效人数授权。在 `ReviewQueryService.sheet` 与 `ReviewQueryMapper.countRole` 中独立核实人员查看范围，禁止只凭三类原单均可查看就返回全月同类组员人数。无权查看完整计分人数时不返回该统计，`MonthlyReviewSheet.vue` 保留空标记，不能将可见子集冒充实际计分人数。保持组长任务去重和计分范围不变。在 `ReviewAdjustmentReadContractTest.java` 增加原单全可见、绩效人员仅本人或本部门、范围外同类组员增减的对照，核对两类组长的直达请求、正常页面与完整授权结果 per Constitution III, FR-014, US4/AC3, SC-004, T058, T077 (contradicts)
- [X] T087 [US2] HIGH 补齐跨版本定位回执时的被调整人信息。在 `PerformanceAdjustmentList.vue` 和 `ReviewAdjustmentHistory.vue` 使用经当前权限复核且与回执 userId 一致的姓名和工号，不依赖顶部员工筛选或当前页行，保留变更号和本次保存标记。必要时在 `ReviewAdjustmentQueryService.java` 复用同版已授权人员信息。扩展 `e2e/adjustments-write.cjs`，用未选员工、同名不同工号、共享任务、修改后退出筛选及后续变更跨页的样本，核对页面显示的员工、单号、实扣和分差，撤权后不显示受限信息 per FR-013, FR-014, US2/AC9, T038, T079 (partial)
- [X] T088 [US4] MEDIUM 在 `PerformanceAdjustmentList.vue`、`ReviewAdjustmentHistory.vue` 接通同月更新通知与历史抽屉的过期提示。历史打开时收到新版通知即明确提示核对，刷新时按稳定来源键、事项键或回执变更号重新授权并定位，保留原查询条件，拒绝迟到的旧版结果。用两个浏览器页验证行历史、已删除事项和保存回执，覆盖刷新成功与权限收回，不自动重放写请求 per FR-013, FR-015, T037, T057, T079, plan §阶段 1 第四节 (partial)
- [X] T089 [US1] MEDIUM 与 T076、T082 共用一次本地授权只读复核。通过正常菜单打开绩效调整清单、月度考核列表和个人月表，在 2026-12 选择同一名有扣分的员工，核对三处实际发布版号、计分依据、原扣、实扣及可用操作。保留已反馈的第 10 版及后台核对结果，不预设复核时的版号，不提交调整、核算或签批。在 `acceptance.md` 分列页面结果和未验证内容 per FR-013, T065, T076, T082, plan §验收、迁移与交付 (partial)
- [ ] T090 MEDIUM 按经办人决定继续暂缓，明确恢复验收后才与 T075、T084 共用一组完整的 10 次隔离操作。由经办人按工号和单号查找、修正并复述原扣和实扣，使用 `e2e/adjustments-operator.cjs` 计时。至少 9 次在 60 秒内完成且复述正确才达标。在 `acceptance.md` 单列新组结果，保留首组 7 次提交、7 次复述正确、5 次限时达标的记录，不用自动化补数 per SC-005, T064, T075, T084 (partial)

### 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.8 | 2026-12-23 | 追加第 10 阶段 T086～T090，跟踪组长月表人数授权、回执员工识别、历史版本提示及两组未完成验收。真人计时按经办人决定继续暂缓。 |
| 1.0.9 | 2026-12-23 | 完成 T086～T088 人数授权、回执人员核对与历史更新提示，通过专库契约及双页面验收。 |
| 1.0.10 | 2026-12-23 | 用户完成第 11 版登录复核，关闭 T076、T082、T089。仅剩暂缓的真人计时。 |

## Phase 11: Convergence

- [X] T091 [US4] HIGH 在 `PerformanceAdjustmentList.vue` 和 `useAdjustmentList.ts` 中保留待复核记录的月份、员工、类型及稳定来源键、事项键或回执变更号。刷新清单期间再次收到同月通知、自动回到有效页或请求失败后重试时，等最新有效请求成功，再按当前权限和新版定位同一笔历史或保存回执。保留原筛选，显式关闭、切月、另选记录或撤权后停止恢复，忽略迟到响应，不重放写请求。在 `e2e/adjustments-write.cjs` 中延迟清单请求，用双页覆盖连续通知、失败重试及撤权，核对移出筛选的扣分和删除末页事项的员工、依据、实扣及分差 per FR-013, FR-014, FR-015, US2/AC9, US3/AC7, T079, T088, plan §阶段 1 第四节 (partial)
- [ ] T092 MEDIUM 继续暂缓 SC-005，仅在经办人明确恢复后与 T075、T084、T090 共用一组 10 次隔离查改复核。用 `e2e/adjustments-operator.cjs` 逐次记录按工号和单号查改的用时、原扣和实扣复述结果，至少 9 次在 60 秒内完成并答对才通过。在 `acceptance.md` 保留首组 7 次提交、7 次答对、5 次限时达标的记录，新组单列，不用自动化或保存间隔补数 per SC-005, T064, T075, T084, T090 (partial)

### 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.11 | 2026-12-23 | 追加第 11 阶段 T091、T092，跟踪连续更新和重试后历史及回执定位丢失的问题，延续真人计时暂缓决定。 |
| 1.0.12 | 2026-12-23 | T091 双页验证及本地发布完成。T075、T084、T090、T092 所指的同一组真人计时继续暂缓。 |
