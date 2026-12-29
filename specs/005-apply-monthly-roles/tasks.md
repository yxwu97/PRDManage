---
description: "功能 005 绩效角色当月生效与月度自动核算实施任务"
---

# Tasks: 绩效角色当月生效与月度自动核算

**版本** 1.0.6　**日期** 2026-12-29　**状态** 第七阶段已验证，1.29.1 已本地发布，2 项人工复核待办

**Input** [功能规格](spec.md) · [实施计划](plan.md) · [项目实施安排](../../plan/plan-20261224-06-绩效角色当月生效与自动核算.md)

**Prerequisites** [研究结论](research.md) · [数据模型](data-model.md) · [角色与月考接口](contracts/roles-and-reviews.md) · [隔离验证指南](quickstart.md) · [项目原则](../../.specify/memory/constitution.md)

**Tests** 按规格的 13 个验收场景及 SC-001～005 编排。先运行能暴露现状差异的用例，保留旧规则下仍有效的对照，再实施并复跑。结果见 [验收记录](acceptance.md)。

## Format: `[ID] [P?] [Story] Description`

`[P]` 表示同一并行组内的任务可在前置完成后同时开展。`[US1]`～`[US3]` 对应三个 P1 故事。执行依赖见文末。每项完成后凭可复核证据勾选。

## Path Conventions

路径均相对仓库根目录。后端沿用 Java 21、Spring Boot、JdbcClient、Flyway 和 MySQL，前端沿用 Vue 3、TypeScript 和 Element Plus。005 新样本放在本功能的 `e2e/`，脱敏记录写入本功能的 `acceptance.md`。新增及修改的规范、设计和验收文档随变更维护版本与修订记录。

## Phase 1: Setup（隔离环境和基线）

**目标** 固定可重放的升级前样本和观察方法，禁止测试连接业务库、126 或真实 OA。

- [X] T001 按 `specs/005-apply-monthly-roles/quickstart.md` 第 1～3 节核对 1.28.5、V35、工具链、端口归属、数据库、Redis 前缀、文件目录及 OA 隔离，在 `specs/005-apply-monthly-roles/acceptance.md` 建立环境、执行数、失败和人工验收记录。
- [X] T002 [P] 在 `specs/005-apply-monthly-roles/e2e/monthly-roles.sql` 基于 002、003 样本准备按测试月份可重建的 169 人、至少 170 条有效支持明细、研发任务、共同任务、无任务、七人对账组和已排定撤销。另从其余 162 人中选支持组员乙与核心组员甲合办，甲转组后乙留原组。分开准备预置、空月及受保护副本。
- [X] T003 [P] 在 `specs/005-apply-monthly-roles/e2e/observe-roles.ps1` 复用 `specs/004-automate-oa-performance/e2e/check-isolation.ps1` 的隔离检查，建立只读计时与快照采集，记录匿名人员、业务月、角色、任务键、版号、起点 t0、后台完成 t1、页面可见 t2、两段自起点耗时及最后成功时间，汇总 T067 同一单调时钟的事件，不输出凭据。
- [X] T004 用 `specs/005-apply-monthly-roles/quickstart.md` 对 V35 副本演练备份及异库恢复，在 `specs/005-apply-monthly-roles/acceptance.md` 记录两入口次月保存、纯角色变化漏算、旧职责延迟的复现步骤和迁移前历史、签批、附件及未来计划基线。

## Phase 2: Foundational（全部故事的前置条件）

**目标** 先建立名单比较、即时职责及受保护版本的共同边界。完成前不接入当月写入口。

- [X] T005 [P] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRosterIntegrationTest.java` 写出有角色入选、缺角色待核、退出再入、月初人事延续及旧版名单不一致的反例，覆盖 FR-004。
- [X] T006 [P] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewFreezeIntegrationTest.java` 覆盖已签或批准人员退出、冻结及归档保护、未核对时拒绝办理和上月不变，覆盖 FR-011。
- [X] T007 [P] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentScopeContractTest.java` 建立同版转组、撤任即失权和独立查看权保留的对照，覆盖 FR-009。
- [X] T008 在 `prdmanage-backend/src/main/resources/db/migration/V36__review_monthly_roles.sql` 新增变更表及关联、唯一键、查询索引和预置标志，按 [data-model.md `t_review_role_change.id`](data-model.md)、[data-model.md `t_review_role_change.user_id`](data-model.md)、[data-model.md `t_review_role_change.effective_month`](data-model.md)、[data-model.md `t_review_role_change.before_role_id`](data-model.md)、[data-model.md `t_review_role_change.after_role_id`](data-model.md)、[data-model.md `t_review_role_change.assignment_id`](data-model.md)、[data-model.md `t_review_role_change.assignment_version`](data-model.md)、[data-model.md `t_review_role_change.actor_id`](data-model.md)、[data-model.md `t_review_role_change.request_id`](data-model.md)、[data-model.md `t_review_role_change.changed_at`](data-model.md)、[data-model.md `t_review_role_change.is_preset`](data-model.md) 实施，不补造旧记录。
- [X] T009 在同一 `prdmanage-backend/src/main/resources/db/migration/V36__review_monthly_roles.sql` 增量扩展在册标志和刷新进度，按 [data-model.md `t_review_member.in_roster`](data-model.md)、[data-model.md `t_review_refresh.role_seq`](data-model.md)、[data-model.md `t_review_refresh.applied_role_seq`](data-model.md) 建约束与索引，保留原历史外键。
- [X] T010 [P] 在 `design/model.md` 同步分配、变更、应考人员、发布快照和即时经办资格关系，标明替代的角色生效条款和保留的人事边界。
- [X] T011 [P] 在 `design/数据库设计.md` 同步 V36 关系、默认值、索引、存量处理及出现新写入后的恢复限制。
- [X] T012 按 `specs/005-apply-monthly-roles/quickstart.md` 第 2 节分别运行空库、V35 副本升级和重复迁移，核查执行计划、外键、在册状态、刷新进度及 T004 基线，结果登记 `specs/005-apply-monthly-roles/acceptance.md`。
- [X] T013 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAssignmentMapper.java` 封装按月读取、升序锁定、核对编辑版本与分配写入，分离未来安排和当月编辑基线，遵循 [data-model.md `t_review_assignment.id`](data-model.md)、[data-model.md `t_review_assignment.user_id`](data-model.md)、[data-model.md `t_review_assignment.effective_month`](data-model.md)、[data-model.md `t_review_assignment.role_id`](data-model.md)、[data-model.md `t_review_assignment.version`](data-model.md)、[data-model.md `t_review_assignment.changed_by`](data-model.md)、[data-model.md `t_review_assignment.changed_at`](data-model.md)。
- [X] T014 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshMapper.java` 实现角色批次登记、尝试失效、清除退避及保留最近成功结果的原子操作，依据 [data-model.md `t_review_refresh.attempt_seq`](data-model.md)、[data-model.md `t_review_refresh.role_seq`](data-model.md)、[data-model.md `t_review_refresh.applied_role_seq`](data-model.md)。
- [X] T015 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRosterHistoryMapper.java` 分开读取目标分配与月初人事依据，将 [data-model.md 第 1 节](data-model.md) 的月初部门、在职、入离职日、系统管理员、姓名和可信状态按 `prdmanage-backend/src/main/resources/db/migration/V30__review_roster_history.sql` 的实际列依次映射到 [data-model.md `t_review_roster_history.department_id`](data-model.md)、[data-model.md `t_review_roster_history.employment_status`](data-model.md)、[data-model.md `t_review_roster_history.hire_date`](data-model.md)、[data-model.md `t_review_roster_history.departure_date`](data-model.md)、[data-model.md `t_review_roster_history.is_system_admin`](data-model.md)、[data-model.md `t_review_roster_history.display_name`](data-model.md)、[data-model.md `t_review_roster_history.verified`](data-model.md)，不以当前档案回填。
- [X] T016 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipMapper.java` 实现有序目标名单、已发布集合和事务内增补、退出及重入，依据 [data-model.md `t_review_member.month`](data-model.md)、[data-model.md `t_review_member.user_id`](data-model.md)、[data-model.md `t_review_member.role_id`](data-model.md)、[data-model.md `t_review_member.assignment_id`](data-model.md)、[data-model.md `t_review_member.scope_kind`](data-model.md)、[data-model.md `t_review_member.in_roster`](data-model.md)，区分缺角色与退出。
- [X] T017 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessPolicy.java` 统一操作人现时身份、当月有效归属与已核对历史月留存归属，遗留月凭职责读取须同时满足截至该月有效分配与原发布版范围，单列管理员、月表、档案和原单独立授权，禁止用新职责读取旧组范围。
- [X] T018 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 实现 requireRoster 对原版在册与月表的双向核对、按在册生成及 protectConfirmed 对退出者的保护，依据 [data-model.md `t_review_sheet.month`](data-model.md)、[data-model.md `t_review_sheet.user_id`](data-model.md)、[data-model.md `t_review_sheet.revision`](data-model.md)、[data-model.md `t_review_sheet.role_id`](data-model.md)，区分正常变动与原版损坏。
- [X] T019 [P] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshInputs.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshTypes.java` 增加角色序号及人员与可空角色的有序比较，区分未首算和已发布空集合，保留原来源水位格式。
- [X] T020 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFeedbackService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeService.java` 统一核对期间、受保护状态及遗留序号差，拒绝旧版评定、反馈、确认、批准和冻结，保留授权核算的恢复路径，遵循 [data-model.md `t_review_period.revision`](data-model.md)、[data-model.md `t_review_period.version`](data-model.md)、[data-model.md `t_review_period.source_watermarks`](data-model.md)、[data-model.md `t_review_period.rule_version`](data-model.md)、[data-model.md `t_review_period.cutoff_date`](data-model.md)、[data-model.md `t_review_period.state`](data-model.md)。
- [X] T021 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java` 接入即时职责判断，先拒绝失权请求，再限制依赖未对齐名单的写入，复跑 T005～T007 的共享边界用例并在 `specs/005-apply-monthly-roles/acceptance.md` 记录结果。

**检查点** V36 可恢复，目标名单可与旧版独立比较，已签人员退出不会绕开保护，同版及遗留月撤权能在服务端验证。

## Phase 3: User Story 1 - 管理员当月分配和变更角色 (Priority: P1)

**目标** FR-001～003、FR-012。两个管理入口按服务器业务月编辑，保留预置、未来安排和逐人变更记录。

**独立验收** 在隔离的已启用 12 月，从两入口分别操作四岗及取消。比对角色、生效月、人数和版本，验证无效批次和上月不变。用刷新登记确认核算输入，分数变化在 US2 对账。

### 验收用例先行

- [X] T022 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewIntegrationTest.java` 替换 activeDecemberKeepsItsOwnRoleWhenJanuaryIsChangedAndRevoked 的旧断言，覆盖本月补配、转组、取消、重配、次月撤销保留、相同值、跨年重放、等待锁跨月后基线过期整批拒绝及刷新重提及整批冲突。
- [X] T023 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewCutoverIntegrationTest.java` 覆盖未启用、启用月未知、未到启用月、正式到期、同月同分配版本 PRESET 转 CURRENT 及仅启用配置版本变化的过期草稿，断言不提前切换、无多余刷新或变更记录。
- [X] T024 [P] [US1] 新建 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRoleContractTest.java` 按契约第 1、4 节验证目录、成员读写、变更查询、editContext 缺失或过期整批 409、旧成功回执跨月回放、无权重试、遗漏角色字段与显式取消、批量边界及 403、404、409、422。

### 实施与接入

- [X] T025 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleMapper.java` 统一目录、按人和列表筛选、UNASSIGNED、计数与分页，返回当前值、编辑版本、次月预测和首条显式未来安排，目录关联按 [data-model.md `t_review_role.id`](data-model.md)、[data-model.md `t_review_role.code`](data-model.md)、[data-model.md `t_review_role.department_id`](data-model.md)、[data-model.md `t_review_role.template_code`](data-model.md)。
- [X] T026 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRequestMapper.java` 保留 ROLE_ASSIGN 的 members 请求范围与摘要算法，旧格式沿用原字段，新格式摘要纳入 editContext，回放成功请求先于首次写入的基线校验，按 [data-model.md `t_review_write_request.actor_id`](data-model.md)、[data-model.md `t_review_write_request.action`](data-model.md)、[data-model.md `t_review_write_request.target_key`](data-model.md)、[data-model.md `t_review_write_request.request_id`](data-model.md)、[data-model.md `t_review_write_request.payload_digest`](data-model.md)、[data-model.md `t_review_write_request.result_ref`](data-model.md) 兼容旧回执。
- [X] T027 [P] [US1] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 扩展成员、保存回执和变更分页类型，定义 editContext（mode、effectiveMonth、cutoverVersion），保留字符串编号、版本及含时区时间，区分未来撤销与无安排。
- [X] T028 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleMapper.java` 实现逐人追溯的追加和分页查询，关联当时角色、经办人及预置标志，支持月份过滤、同时间稳定排序和空页。
- [X] T029 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleService.java` 实现 CURRENT、PRESET、READ_ONLY 的查询及编辑基线，随成员返回 cutoverVersion，先验管理员身份和功能可用性再读总数或回放，已生效角色按上海自然月整月适用并持续至下一次变更，旧回执按原决定和原月份解释。
- [X] T030 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleService.java` 实现批次校验和锁内保存，按请求、启用配置、已有期间、升序人员与分配、刷新行加锁，重读上海月并在提交前复核。按 [data-model.md `t_review_cutover.state`](data-model.md)、[data-model.md `t_review_cutover.activation_month`](data-model.md)、[data-model.md `t_review_cutover.version`](data-model.md) 重建 editContext 并核对逐人版本。全批校验通过后同事务写分配、逐人记录、审计、回执和刷新登记，仅当月真实变化登记一次，首次提交缺基线或锁内复核失配时整批回滚并提示刷新，禁止用未来版本覆盖本月。
- [X] T031 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleController.java` 增加精确管理员 GET /api/performance/review-roles/changes，校验 userId、月份和分页，成员命令解析 editContext 并区分旧请求，拒绝越权指定生效月、遗漏 roleCode 及非 1～100 人有效批次，查询禁止共享缓存。
- [X] T032 [US1] 在 `prdmanage-frontend/src/views/system/role/ReviewMembers.vue` 按 mode 初始化草稿并原样保存同批 editContext 与逐人版本，按完整载荷生成请求号，基线冲突须刷新重选，独立展示当前值、生效月和未来计划，接入记录分页、保存中禁用、无变化及待核算提示、冲突刷新和超时先查。切换人员或月份丢弃迟到响应，移出筛选后修正页码及总数。
- [X] T033 [US1] 在 `prdmanage-frontend/src/views/system/role/ReviewRoles.vue` 和 `prdmanage-frontend/src/views/system/UserRoleSection.vue` 复用成员组件与变更记录，移除新变更次月生效文案，区分普通角色和绩效职责，名称和文字按钮限宽换行，分页右下对齐。
- [X] T034 [US1] 复用 004 的 Edge 与 Playwright 环境，在 `specs/005-apply-monthly-roles/e2e/role-entries.spec.ts` 编排 SC-002 双入口各五次操作，复跑 T022～T024 并记录到 `specs/005-apply-monthly-roles/acceptance.md`，核对 10/10 无需重新登录、打开月表或手动核算，非法批次零写入。

**检查点** US1 场景 1～4 的角色结果及原子性可独立复核。此阶段在隔离环境连调，持续核算由 US2 验证。

## Phase 4: User Story 2 - 角色生效时自动核算当月成绩 (Priority: P1)

**目标** FR-004～008、FR-011～012。初次启用、新月和有效变化均能后台计算，整月一致发布，失败或受阻时区分最近成功版。

**独立验收** 使用预置分配及刷新登记，在无人工核算权限且页面关闭时完成首算、跨组与升降职。复查四处授权结果、双方全部组长、空名单、失败恢复及月界。

### 验收用例先行

- [X] T035 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRefreshJobTest.java` 覆盖启动、启用月、新月、关闭开关、离线工具、单活和中断恢复，证明无人访问也能领取且不发起 OA 采集。
- [X] T036 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRefreshIntegrationTest.java` 构造仅变角色、变后还原、运行中连续调岗、手动并发、最后一人退出、失败重启、阻断去重和跨月未发布，核对过期尝试零覆盖。
- [X] T037 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewScorerTest.java` 编写个人与两组多位组长的独立期望，覆盖整月权重切换、独办与合办、零任务、奖扣上下限、缺角色和人员管理升降职。
- [X] T038 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentEventIntegrationTest.java` 验证退出再入复制完整事件集合，含已删空集、ZERO、调整引用、核定与恢复原扣，检查不转扣给组长。
- [X] T039 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewLiveContractTest.java` 按契约第 2 节覆盖四处版号、截止日、访问标记与 roleRefreshPending，区分首算等待、已发布空月、失败、受阻、同版对齐及历史月遗留。

### 实施与接入

- [X] T040 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPublicationMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPreviewService.java` 统一预览、组长人数、角色计数、待核和冻结人数的在册范围，排除退出者并保留其历史版本。
- [X] T041 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 从每人同月最近一张已有月表复制整套人工事件、版本和引用，保留空集与 ZERO，不逐键找回删除项。
- [X] T042 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java` 按被考核人、月份、指标、来源及稳定业务键取最新有效核定或恢复决定，组内按来源任务去重，保留多负责人个人口径。
- [X] T043 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTemplates.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java` 应用最新角色的整月模板，重算本人和原组、新组全部组长，区分组员登记与组长计分，缺角色不套分，补配仅消除对应待核原因。
- [X] T044 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshInputs.java` 将名单差异并入截止日、规则及来源比较。首次空月和最后一人退出均完成空名单发布，输入回到原集合时只核对进度，不重复出分。
- [X] T045 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshService.java` 实现领取、尝试及角色双序号条件更新、无变化确认、失败退避、重启恢复和含名单及角色序号的受阻去重，旧尝试不得写回新状态。
- [X] T046 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSourceLock.java` 统一手动及自动核算的启用锁、期间锁、候选名单、计分、签批保护、来源与上海截止日复验、版号切换和刷新确认事务。整笔失败回滚，另记失败或受阻。原月遗留仅由授权原月核算按原月分配处理。
- [X] T047 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshJob.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/config/BackgroundJobConfiguration.java` 接入正常 Web 启动与原 10 秒单活调度，遵守 PRD_REVIEW_REFRESH_ENABLED、启用月及冻结限制，新月自动领取当前月，禁用及迁移工具不运行。
- [X] T048 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshStatusService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshTypes.java` 输出角色待核对标志、最近成功时间、失败及受阻原因、版号、期间版本与尝试信息，历史月单独标明月末遗留，不返回人员集合。
- [X] T049 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceService.java` 及 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java` 将状态与同版列表、个人表、依据和调整结果关联，依据核对双版本，读请求不触发计算，手动 POST 仍校验 CALCULATE。
- [X] T050 [US2] 在 `prdmanage-frontend/src/api/monthlyReview.ts` 和 `prdmanage-frontend/src/views/performance/review/reviewRefresh.ts` 接收状态及授权标记，按查询月、服务端月、版号、期间版本和尝试顺序更新，同版核对完成也刷新。
- [X] T051 [P] [US2] 在 `prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 和 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue` 展示等待首算、无应考人、核算中、失败、受保护和具体待核原因，旧成绩注明截止日及成功时间，禁用未开放的办理操作。
- [X] T052 [P] [US2] 在 `prdmanage-frontend/src/api/performanceAdjustment.ts`、`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentList.ts` 和 `prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 同步展示同版状态，名单未对齐时关闭依赖旧结果的操作，避免将旧分标为最新。
- [X] T053 [US2] 在 `specs/005-apply-monthly-roles/e2e/monthly-scores.spec.ts` 跑通缺角色补配支持组员的首条路径，复跑 T035～T039，按 SC-003 将七人转岗前后独立试算与四处结果登记到 `specs/005-apply-monthly-roles/acceptance.md`，单独核对乙保留合办、甲独办只转新组及两组去重，核对 50/20 转 20/50、晋升后 5 扣至 3、降职仅登记、分差和组内重复均为零。

**检查点** US2 场景 1～5 及 US1 的成绩联动均可验证。核算、状态展示和失败恢复通过后再进行全范围权限验收。

## Phase 5: User Story 3 - 按新职责办理调整并保留历史 (Priority: P1)

**目标** FR-008～011。角色提交立即改变职责，失权不等核算完成。历史分差按原快照解释，当前授权决定能否查看。

**独立验收** 预置当月分配与上月已签成绩，以原组长、新组长、管理员及无权人员分别查改。模拟同版待刷新、失败和受保护，直达与旧请求立即被拒，复核后无残留，上月不变。

### 验收用例先行

- [X] T054 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentReadContractTest.java` 覆盖调整清单、总数、人员、详情、编辑上下文、历史、附件、已有导出和不可见直达地址，验证月底已保存未发布跨年后原组无权、新组看不到旧组依据、原月核对后按原月新归属查阅。
- [X] T055 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentWriteIntegrationTest.java` 验证管理员及两类组长的七类权限、恢复原扣、组长本人和其他组长的限制，覆盖原月表和调整清单两种写入口。
- [X] T056 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentConcurrencyTest.java` 模拟撤任、晋升、等待期间锁后转组、旧请求重放和受阻后提交、跨月遗留期间调整与签批拒绝，验证先拒绝失权，再拒绝过期名单，整批不落库。
- [X] T057 [P] [US3] 在 `specs/005-apply-monthly-roles/e2e/role-access.spec.ts` 建立同版撤权、会话复核、后台恢复、重开旧链接、迟到响应及纯数据更新保留草稿的浏览器断言，覆盖 SC-004，另提供可由 T067 驱动的跨年未核对子场景。

### 实施与接入

- [X] T058 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessStamp.java` 将当前职责、目标月待核对状态、可见人员归属纳入两版授权标记，确保成绩版号未变时也能发现失权，不对外返回人员集合。
- [X] T059 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentHistoryMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java` 按当时快照还原原角色、删除事项、计分方式和分差，修正 deletion 与 impact 使用现角色覆盖历史的问题。
- [X] T060 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java` 统一管理员全体在册范围及两类组长同类组员范围，复用 T017 对未核对历史月的双重范围校验，过滤人员、计数和记录，保留独立读权，排除凭职责操作本人及其他组长。
- [X] T061 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java` 对核定、恢复原扣、五类人工事项、整组保存及删除执行同一范围检查。重放前、取得期间锁后和提交前重验，保留逐项删除原因、只读和签批限制。
- [X] T062 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceService.java` 逐一接入查询、编辑上下文、历史定位、月表、依据、附件和已有导出的独立授权，屏蔽转岗前整组数据和未授权原单，统一拒绝响应。
- [X] T063 [US3] 在 `prdmanage-frontend/src/stores/session.ts` 和 `prdmanage-frontend/src/views/performance/review/reviewRefresh.ts` 接入同版授权变化，保持可见页 10 秒、工作区 30 秒及恢复前台复核，区分失权、普通版本变化与请求失败。
- [X] T064 [P] [US3] 在 `prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentList.ts`、`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentChange.ts`、`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 和 `prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue` 按最新职责更新七类按钮，失权清列表、选项、详情、历史、链接及草稿，作废在途响应。仅数据变化时保留草稿并阻止过期提交。
- [X] T065 [P] [US3] 在 `prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 和 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue` 处理失权、人员切换及原单权限收窄，清除受限内容及在途响应，保留仍获独立授权的信息。
- [X] T066 [US3] 按 `specs/005-apply-monthly-roles/quickstart.md` 第 4 节复跑 T054～T057（跨年页面子场景由 T071 执行）和 T006～T007，记录 `specs/005-apply-monthly-roles/acceptance.md` 中的 SC-004 权限矩阵，确认越权成功与复核后残留均为零，受保护、重启及跨月时撤权持续生效，复核管理员和独立读权。

**检查点** US3 场景 1～4 可在旧成绩尚可见时验证。已核对历史按目标月留存归属授权，遗留月叠加该月有效分配限制，职责之外的原单访问和档案访问分别核对。

## Phase 6: Polish & Cross-Cutting Concerns（综合验收与本地交付）

- [X] T067 [P] 在 `specs/005-apply-monthly-roles/e2e/role-latency.spec.ts` 与 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRoleClockIntegrationTest.java` 联动。按验证指南第 3.1 节在独占页面库注入 MutableBusinessClock，保留正常 Web 真实调度，禁止手动 tick。结合只读观察脚本实现 SC-001 八类各两轮计时，覆盖启用首算、新月首算、首次分配、跨组、升降职、取消、批量及运行中再变更。每类一轮前台、一轮关页后重开。统一采集 t0、t1、t2，分别记录后台与页面耗时，按 t2−t0 判定，禁止重置起点。
- [X] T068 [P] 在 `design/详细设计.md` 更新两入口契约、启用边界、授权时序、整月发布与恢复说明，核对三份设计文档各自的版本和修订记录。
- [X] T069 [P] 同步 `prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json` 及 `prdmanage-frontend/package-lock.json` 的候选版本，更新 releaseInfo 的发布时间与本次更新简要。
- [X] T070 按 `specs/005-apply-monthly-roles/quickstart.md` 运行候选包构建、前端类型检查、V36 迁移和专库回归，补跑新增角色契约、启用切换及调整读取测试与 PostOnlyContractTest，核对 Surefire 实际执行、跳过和失败数，记录至 `specs/005-apply-monthly-roles/acceptance.md`。
- [X] T071 在独立页面库运行 T034、T053、T057 的常规浏览器用例，停止普通后端后按第 3.1 节单独运行 T067 及 T057 跨年子场景 并核实实际执行轮数，在 `specs/005-apply-monthly-roles/acceptance.md` 填报 SC-001～004 的最终候选实测明细。核对 169 人及至少 170 条有效支持明细，16/16 页面可见耗时各不超过 60 秒且出现最新结果或具体待核原因，10/10 双入口一致，七人四处零分差，越权与残留为零。计算中、失败或旧版不计达标。
- [ ] T072 按 `specs/005-apply-monthly-roles/quickstart.md` 的 SC-005 用测试时钟验证同版本预置转正式、跨月撤权、月界、跨年幂等、并发冲突、失败恢复与保护，登记历史误改、重复计分和自动签批均为零的实测证据。请管理员复述生效月和最终角色，组长解释分差，在 `specs/005-apply-monthly-roles/acceptance.md` 单列真人结果和未完成项。
- [X] T073 在 `specs/005-apply-monthly-roles/acceptance.md` 登记停写备份、隔离恢复和新写入后对账演练。确认已有新写入时不直接回切旧程序，完成测试进程、端口和可丢弃样本归属复核。
- [ ] T074 按 `deploy/publish-local.py` 的本地流程执行 `python3 deploy/publish-local.py`，前后端同窗升级，核对运行中工作区重启、健康、登录页和工作区版本说明，刷新旧页面并从正常入口只读复核两处角色与四处成绩，发布证据写入 `specs/005-apply-monthly-roles/acceptance.md`。
- [X] T075 在 `plan/plan-20261224-06-绩效角色当月生效与自动核算.md` 回填实施、验收、遗留风险和本地发布状态，关联 `specs/005-apply-monthly-roles/acceptance.md`，核对版本记录、端口释放及 release 仅保留当前与最近一个历史版本，清理本次确认可丢弃的中间产物并保留回退资料。

## Dependencies & Execution Order

主线为 T001～T004 → T005～T021 → US1（T022～T034）→ US2（T035～T053）→ US3（T054～T066）→ T067～T075。三个故事均为 P1。US2 集成依赖 US1 的保存登记，US3 完整页面验收依赖 US2 的状态和版本。独立验证可分别用隔离的角色记录、刷新登记、已发布版本与新分配建立起点。

| 阶段 | 执行顺序（括号内为同组并行） | 完成依据 |
| --- | --- | --- |
| 准备 | T001 → (T002、T003) → T004 | 样本可恢复且能复现旧行为 |
| 基础 | (T005～T007) → T008 → T009 → (T010、T011) → T012 → (T013、T014) → T015 → T016 → (T017～T019) → T020 → T021 | 迁移、名单、权限和保护共用边界 |
| US1 | (T022～T024) → (T025～T027) → T028～T034 | SC-002，SC-005 的保存与回放 |
| US2 | (T035～T039) → (T040～T042) → T043～T050 → (T051、T052) → T053 | SC-003，SC-001 和 SC-005 的核算路径 |
| US3 | (T054～T057) → (T058、T059) → T060～T063 → (T064、T065) → T066 | SC-004，SC-005 的撤权与历史 |
| 交付 | (T067～T069) → T070～T075 | SC-001～005 逐项登记及本地复核 |

每组先完成上一组并检查结果。并行编写用例时，共用同一可写专库的执行须串行或分库。每个故事先验证失败场景，再接入数据访问、服务、接口和前端，最后通过正常入口验收。使用测试时钟，不更改宿主机时间。005 的页面脚本及样本、验收记录、V36 迁移、ReviewRoleClockIntegrationTest 和 ReviewRoleContractTest 均为计划新增文件。

## Parallel Example: User Story 1

T022～T024 的测试基线完成后，T025 实现角色分页，T026 兼容幂等请求，T027 对齐前端类型。三者分别修改不同文件，T028 再接续角色查询。

## Parallel Example: User Story 2

T035～T039 的反例具备后，T040 核对人数，T041 处理事件复制，T042 处理任务核定与去重，汇合后由 T043 验证新模板的个人与组长结果。

## Parallel Example: User Story 3

T063 完成统一复核后，T064 处理调整页面，T065 处理月考页面。T066 在同一次转组中对照两个页面及直接请求。

## Implementation Strategy

1. **首条可验收路径** 先完成基础保护和 US1。在隔离样本将一名缺角色人员补配为支持组员，用 US2 的 T053 验证双入口一致、无人打开页面也能核算本人和组长、其他待核原因保留，并核对即时职责。单独的角色保存只作为阶段成果。
2. **增量验收** 用同一路径扩展转组、升降、取消、再入及批量，逐次检查原组和新组。继而验证签批保护、月末遗留、同版撤权及延迟响应。历史人事、既有未来安排及普通权限角色保持原边界。
3. **交付** 待完整权限与核算链路通过后，按最后阶段复跑候选版本并登记证据。人工结果未取得时如实列为未完成。只安排本地发布，不涉及远程部署或重新启用正式核算。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-24 | 建立角色当月生效、月度自动核算和职责联动的任务、依赖、并行分组及验收顺序。 |
| 1.0.1 | 2026-12-24 | 细化 T002～T003 样本与计时、编辑基线、遗留月权限回归和 T067 真实调度联调，保留任务编号。 |
| 1.0.2 | 2026-12-29 | 记录隔离基线、V36 与共享边界、角色维护实现、名单发布及首轮核算回归。 |
| 1.0.3 | 2026-12-29 | 记录双入口与对账、权限和并发测试、调度计时实现及 1.29.0 构建结果。 |
| 1.0.4 | 2026-12-29 | 记录最终 16 轮计时、恢复演练与本地交付。T072 真人复述和 T074 登录后只读复核按用户决定待办。 |
| 1.0.5 | 2026-12-29 | 追加 F1～F5 的修复与回归任务。T072、T074 的人工复核仍按原任务跟踪。 |
| 1.0.6 | 2026-12-29 | 回填第七阶段开发、专项回归、16 轮计时与本地交付进度。 |

## Phase 7: Convergence

- [X] T076 CRITICAL 在 `ReviewAdjustmentQueryMapper.java`、`ReviewAdjustmentQueryService.java` 与 `ReviewAdjustmentHistoryMapper.java` 统一历史核定授权。原组长转为组员、同月同来源同业务键沿用原核定时，保留当前职责允许的原扣、核定与实扣，拒绝仅凭新职责读取旧整组核定说明、变更标识、前后快照和分差，检索与计数不得命中受限说明。在 `ReviewAdjustmentReadContractTest.java` 对照仅有组长职责、具有独立档案和原单权限、管理员三种身份，验证清单、详情、搜索计数与历史定位一致 per Constitution III、FR-009、SC-004、T059、T062 (contradicts)
- [X] T077 HIGH 在 `ReviewQueryService.java`、`ReviewRevisionMapper.java` 和 `MonthlyReviewService.java` 区分缺角色与既有月初归属待核。对原先两项均待核且归属仍未核实的在册人员，补配后按新角色核算，仅消除缺角色原因，保留独立待核及原冻结限制。在 `ReviewRosterIntegrationTest.java` 覆盖补配前后个人月表、名单原因、就绪状态及冻结校验，并以归属已核实人员对照 per FR-004、US1/AC1、T015、T043 (partial)
- [X] T078 HIGH 修正 `ReviewAdjustmentQueryMapper.java` 和 `ReviewAdjustmentQueryService.java` 对已取消角色但仍在册人员的人工事项展示。保留原记录及授权历史，当前清单与详情不得将留存事项标为已计分或套用分值，明确缺角色待核。扩展 `ReviewAdjustmentReadContractTest.java` 和 `e2e/monthly-scores.spec.ts`，用有人员管理及其他人工事项的人员验证取消、重配组员、重配组长后与同版月表一致，事项无丢失或重复 per FR-004、FR-007、FR-008、US1/AC3、T043、T052 (partial)
- [X] T079 HIGH 在 `MonthlyReviewView.vue` 展示具体缺角色待核原因，完善 `e2e/role-latency.spec.ts` 与 `ReviewRoleClockIntegrationTest.java` 的 16 轮判定。升降职两轮分别覆盖升任与撤任，保持每类前台和关页重开各一次。按首次可见的正确版号、角色和预期成绩或具体待核原因采集 t2，核准发布状态及批量受影响人员后才登记达标，排除计算中、失败与旧版。按同一起点复跑 8 类各两轮，在 `acceptance.md` 记录 t0、t1、t2 与逐轮 60 秒判定，保留原实测记录 per SC-001、FR-008、T051、T067、T071 (partial)
- [X] T080 MEDIUM 修改 `MonthlyReviewView.vue` 的默认选月流程，首次进入及重置使用服务端返回的上海业务月，避免按浏览器时钟预选月份，后续刷新不覆盖用户手选历史月。增加浏览器时间超前和滞后服务端且跨月、跨年的页面用例，核对首次查询月份、月度考核与绩效调整默认月份一致及手选历史月保持 per plan Structure Decision、FR-008、T050、T051 (partial)
