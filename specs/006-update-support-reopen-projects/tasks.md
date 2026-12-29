---
description: "功能 006 技术支持、月度考核与研发项目重开开发任务"
---

# Tasks: OA 技术支持只读、预计完成日期、月考与研发项目重开

**版本** 1.0.3　**日期** 2026-12-29　**状态** 已发布 1.30.1，95/97，T088、T097 待登录后版本复核，见[验收记录](acceptance.md)

**Input**　[功能规格 1.0.5](spec.md) · [实施计划](plan.md) · [执行安排](../../plan/plan-20261229-01-技术支持预计完成日期与研发项目重开.md)

**Prerequisites**　[调研](research.md) · [数据模型](data-model.md) · [技术支持契约](contracts/support.md) · [月考与项目契约](contracts/review-and-project.md) · [隔离指南](quickstart.md) · [项目宪法](../../.specify/memory/constitution.md)

**Tests**　依据规格各故事的独立测试和 SC-001～SC-009 编排。先复现旧行为差异，确认目标反例能失败、原有正向对照可通过，再实施并复跑。未执行、环境错误或跳过均不得记为通过。以最终选项 A 为准，管理员无历史状态更新例外。

## Format 与路径

编号按默认执行顺序排列。`[USn]` 指向规格故事，`[P]` 仅在文末指定组内、前置已通过且资源隔离时可并行。路径从仓库根目录起算。后端沿用 Java 21、Spring Boot、JdbcClient 与 Flyway，前端沿用 Vue 3、TypeScript 和既有构建配置。新增验收资料放在本功能目录，文档更新须维护版本与修订记录。

## Phase 1: Setup（基线和隔离环境）

**目标**　锁定代码、迁移和现有行为。禁止将工作区业务库、真实 OA 或 126 用作测试环境。

- [X] T001 按 `specs/006-update-support-reopen-projects/quickstart.md` 核实 1.29.1、V36、工具链、隔离库、回环地址、端口归属、Redis 前缀和附件目录，新建 `specs/006-update-support-reopen-projects/acceptance.md` 记录基线、环境、命令、失败及未执行项。
- [X] T002 [P] 新建 `specs/006-update-support-reopen-projects/e2e/oa-fixture.cjs` 复用 004 的回环协议与日期边界，支持五类同号、日期变更、缺键、空值、矛盾行、归档、失败及延迟，提供稳定的处理人和节点证据。首次验收前提供 quickstart.md 第 3 节全部 FIXTURE_006 场景，保持跨次同号并可重放独立快照。
- [X] T003 [P] 新建 `specs/006-update-support-reopen-projects/e2e/baseline.sql` 准备 V36 合成数据，含人工旧日、同号来源与手工单、历史关闭、项目层级、归档、不同权限、跨组负责人和已保护月表，标明可复原基线。在独立样本内预置两类无来源手工单与普通需求、Bug，旧手工数据不通过已禁用的创建接口构造。
- [X] T004 [P] 新建 `specs/006-update-support-reopen-projects/e2e/observe.ps1` 复用 `specs/004-automate-oa-performance/e2e/check-isolation.ps1` 核对专库，采集脱敏批次、日期、版本、前后行数和从成功生效到页面可见的耗时。
- [X] T005 在 `specs/006-update-support-reopen-projects/acceptance.md` 记录旧版丢失预计日期、申请日加七天、人工写入口、运维按钮缺失、项目不可重开及备份异库恢复基线，核实五类样本可重放。

## Phase 2: Foundational（所有故事的共同前置）

**目标**　先验证升级安全，建立可信来源判定与共用错误语义。通过本阶段后再接入业务入口。

- [X] T006 [P] 新建 `specs/006-update-support-reopen-projects/e2e/migration-check.sql` 按模型核对旧值、来源外键、版本、切换月、历史摘要、受保护成绩与非目标流程，先在 V36 证明缺少新增列。
- [X] T007 [P] 新建 `prdmanage-backend/src/test/java/com/prdmanage/module/access/OaSourcePolicyTest.java` 验证真实关联、无来源、来源异常、伪造类型、失权、过期版本和管理员的读写边界，记录旧行为差异。
- [X] T008 新建 `prdmanage-backend/src/main/resources/db/migration/V37__support_expected_dates.sql` （落地前复核序号），落实 [data-model.md §二](data-model.md#二预计完成日期与迁移) 的 `t_presales_support.legacy_expected_completion_date`、`t_review_oa_fact.expected_state`、`t_review_cutover.expected_from_month` 及月首约束、列注释和异常来源预检，按 [data-model.md §二](data-model.md#二预计完成日期与迁移) 的 `t_presales_support.expected_completion_date` 隔离旧值并维护 `t_presales_support.version`、`t_presales_support.update_time`，保持既有迁移校验和。
- [X] T009 [P] 在 `prdmanage-backend/src/main/resources/db/schema-descriptions.json` 补齐三列中文语义及历史值访问边界，在 `prdmanage-backend/src/test/java/com/prdmanage/module/database/DatabaseViewerIntegrationTest.java` 验证字段说明与受限访问。使用独立 MySQL 8.0 专库 prdmanage_dbviewer_it 及 PRD_DATABASE_VIEWER_IT 开关。
- [X] T010 [P] 在 `design/model.md`、`design/数据库设计.md` 和 `design/database-objects.html` 同步新字段、关系、日期依据、升级与回退，按文档分别递增版本并保留修订记录。
- [X] T011 新建 `prdmanage-backend/src/main/java/com/prdmanage/module/access/OaSourcePolicy.java` 统一可见性检查后的来源判定与 OA_SOURCE_READ_ONLY 拒绝语义，提供已锁定对象复核入口，不接受客户端豁免。依据 [data-model.md §一](data-model.md#一身份和权限) 的 `t_presales_support.id`、`t_presales_oa_source.support_id`、`t_issue.id`、`t_issue_oa_source.issue_id` 及 `t_issue_oa_source.danh`、`t_issue.version`。
- [X] T012 按 `specs/006-update-support-reopen-projects/quickstart.md` 对空库、V36 副本、重复迁移及异库恢复执行 T006、T007 和元数据验证，在 `specs/006-update-support-reopen-projects/acceptance.md` 记录行数、版本、旧值、纯迁移无调度及历史不变结果。单独执行 DatabaseViewerIntegrationTest，核对本轮 Surefire 执行数大于零，失败、错误、跳过均为零。

**检查点**　迁移可复核、备份可恢复、来源策略可调用。未通过不得继续。

## Phase 3: User Story 1 - 在售前和售后核对 OA 预计完成日期（P1，MVP）

**目标**　同号分流程同步、查询和再同步，覆盖 FR-001、FR-002、FR-005、FR-014。

**独立验收**　两类各六组同步结果一致，各用两种身份填、改、清空日期全部拒绝。可独立核对旧人工日与新 OA 日，无需启动月考或重开项目。

### 先验证现状

- [X] T013 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/presales/OaPresalesBatchTest.java` 覆盖大小写、重复值、同键矛盾、非法日、空值与缺键的摘要差异及同号分组。补测有效日后异常沿用、清空后异常不恢复、从未提供日期时的异常。
- [X] T014 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesOaSyncIntegrationTest.java` 覆盖手动、定时、终态、仅改日期、重放、事务失败、来源查询和旧接口人工改期，验证来源及版本一致。拆分旧人工编辑、确认来源、绑定客户及历史关闭成功断言，改验 OA 拒绝与原单不变，保留同步更新和旧手工单正例。在 T028、T055、T072 按入口交付顺序分别复跑。
- [X] T015 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesFilterTest.java` 验证预计日期闭区间、空值、单边、倒序、日期筛选与导出条件一致，增加授权清单与导出对照样本。核对无来源手工单日期投影为空、旧日不参与逾期及计数。
- [X] T016 [P] [US1] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewOaBackfillIntegrationTest.java` 验证可还原的缺失观察、已认证缺口、已有观察、失权、重复请求和批次不符，保留旧事实对照。

### 实施

- [X] T017 [US1] 新建 `prdmanage-backend/src/main/java/com/prdmanage/common/OaExpectedDate.java` 统一解析与合并判定，按 [data-model.md 同一单据的合并](data-model.md#同一单据的合并) 对应 `t_review_oa_fact.expected_state` 和 `t_review_oa_fact.plan_on` 生成可复用结果。区分有可信日和无可信日两种 INVALID，明确清空后不再沿用旧日。
- [X] T018 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesBatch.java` 接入 SER01 与 SER02 的 YUJWCRQ 白名单、分组、日期和摘要，按 [data-model.md 合并](data-model.md#同一单据的合并) 识别 `OA.DANH`、`OA.YUJWCRQ`，按 [data-model.md §一](data-model.md#一身份和权限) 的 `t_presales_oa_source.workflow_type`、`t_presales_oa_source.danh`、`t_presales_oa_source.raw_rows`、`t_presales_oa_source.content_hash` 与 `t_presales_support.workflow_type`、`t_presales_support.support_no` 保留单号与来源边界。
- [X] T019 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesMerge.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceMapper.java` 处理普通、冻结与旧 SER01 分支，按 [data-model.md §二](data-model.md#二预计完成日期与迁移) 的 `t_presales_oa_source.mapping_values`、`mapping_values.expectedDate`、`t_presales_support.expected_completion_date` 更新可信值，保留 [data-model.md §一](data-model.md#一身份和权限) 的 `t_presales_support.proposer_missing`、`t_presales_support_participant.role` 和原参与人。仅从可信映射延续基线，清空后禁止回退历史人工日或更早的 OA 日。
- [X] T020 [P] [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaEvidence.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaFactMapper.java` 保存新来源状态、可信日及摘要，保留旧规则读法，按 [data-model.md §三](data-model.md#三月考事实与历史重放) 的 `t_review_oa_fact.expected_state`、`t_review_oa_fact.plan_on`、`t_review_oa_fact.digest`、`t_review_observation.workflow_type`、`t_review_observation.run_id`、`t_review_observation.danh`、`t_review_observation.fact_id` 处理同值不同依据、倒序和重复批次。将预计日异常标识与其他来源冲突分开，允许有可信日的异常样本按该日期计分。
- [X] T021 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncApplier.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesService.java` 串联 createFromOa、普通与冻结同步、来源和观察，覆盖 legacy 跳过及 unchanged 分支，单据事务按实际变化至多递增一次版本，留存前后日期与批次，任一步失败回滚。
- [X] T022 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaBackfillService.java` 复用 T017 的快照判定，仅按原管理员及核算权限恢复可验证的缺失观察，无法复原时返回重同步提示，不改业务单或既有事实。
- [X] T023 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesRules.java` 拒绝手动创建四类支持单及修改已有 OA 单，保留同步专用路径。无来源 SER01、SER02 手工单允许普通资料更新，省略预计日时保持物理旧值，显式填改或清空按字段校验拒绝。
- [X] T024 [US1] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesFilter.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesExportAdapter.java` 接入 expectedFrom、expectedTo，统一来源、查询、逾期条件、计数及 XLSX 取值，验证导出权限。在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesMapper.java` 对两类存量手工单隐藏当前预计日，联查 `prdmanage-backend/src/main/java/com/prdmanage/module/overview/WorkbenchPresalesReader.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/overview/CockpitSql.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/system/PersonProfileMapper.java` 相关日期读取及聚合，不改变其他流程。
- [X] T025 [US1] 在 `prdmanage-frontend/src/api/presales.ts`、`prdmanage-frontend/src/views/presales/PresalesList.vue` 和 `prdmanage-frontend/src/views/presales/PresalesInfo.vue` 接入日期查询与回显，保留空值，去掉新建入口，导出传递同组筛选条件。
- [X] T026 [P] [US1] 在 `prdmanage-frontend/src/views/presales/OaPresalesSourcePanel.vue` 增加 YUJWCRQ、差异、清空与异常提示，按原授权显示来源，移除会写来源的处理操作。
- [X] T027 [P] [US1] 在 `prdmanage-frontend/src/views/presales/PresalesForm.vue` 和 `prdmanage-frontend/src/views/presales/PresalesDetail.vue` 根据详情 hasOaSource 阻止旧表单改期，已同步单仅显示详情，无来源售前、售后手工单仅编辑普通资料，提交时省略 expectedCompletionDate，禁止以 null 清除历史值。
- [X] T028 [US1] 按 `specs/006-update-support-reopen-projects/quickstart.md` 使用 T002 的 006 样本复跑 T013～T016 中已实施的日期、编辑和查询用例，核对两类同号日期、补采、筛选及导出，在 `specs/006-update-support-reopen-projects/acceptance.md` 登记 SC-001 的 12 组、SC-008 第一步的 12 次拒绝、两张旧值 OA 单和两张无来源手工单，核实日期之外的申请日及完成证据不变。保存补齐前后隔离快照及单号给 T045，暂不宣告 SC-008 全项通过。

**检查点**　以 OA 原始行和实际页面逐单核对。此处可演示首批功能，整体验收前不单独发布。

## Phase 4: User Story 2 - 按真实预计完成日期核对月考（P1）

**目标**　消除旧推算值对新成绩的影响，区分单量、完成率与可判延期单，覆盖 FR-003、FR-004、FR-005、FR-006、FR-007、FR-014、FR-015。

**独立验收**　用隔离事实和月表核对个人、组长、空日期、旧单、已签批人员及四处同版成绩。无需实时访问 OA。

### 先验证现状

- [X] T029 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/MonthlyReviewScorerTest.java` 和 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewOaNodeTest.java` 建立 SC-002、SC-007 参数样本，覆盖节点别名、多人去重、零样本、全空日期、混合及旧版兼容。验证预计日非法或冲突且有可信日时按旧日计量、计扣，清空后再异常按来源冲突处理。
- [X] T030 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRefreshIntegrationTest.java` 和 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewFreezeIntegrationTest.java` 验证切换、重启、月界、过期输入、签字与冻结保护、重复运行及历史读取不变。加入规则变化但成绩相同、预检后发生签字、已批准及无保护对照场景，分别断言旧版保留或正常发布。
- [X] T031 [P] [US2] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentReadContractTest.java` 与 `prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentWriteIntegrationTest.java` 验证同版证据、旧核定退出、恢复日期、并发过期提交、调整历史和查看范围。验证 SET → 无延期 → 再次逾期、核定上限、最新 RESTORE、跨月及跨人员隔离。
- [X] T032 [P] [US2] 新建 `specs/006-update-support-reopen-projects/e2e/review-dates.sql` 构造 169 人、至少 170 条有效支持明细及独立未启用和保护副本，准备 34/35、20/35、同日新旧来源和未重同步对照组。

### 实施

- [X] T033 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodMapper.java` 和新建的 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewExpectedMonthInitializer.java` 对接正常 Web 启动，在开放请求及调度之前按 [data-model.md §二](data-model.md#二预计完成日期与迁移) 的 `t_review_cutover.id`、`t_review_cutover.expected_from_month`、`t_review_cutover.activation_month`、`t_review_cutover.state`、`t_review_cutover.version` 确定切换点并审计。验证其他命令、并发启动和重启不会重复初始化。
- [X] T034 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRuleSet.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java` 按 [data-model.md §三](data-model.md#三月考事实与历史重放) 的 `t_review_period.rule_version`、`t_review_sheet.rule_version` 解析基础版与扩展版，拆分能力判断，保留各基础版来源与人工计分策略。
- [X] T035 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewOaFactMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java` 按目标规则解释旧事实及新来源，按 [data-model.md §三](data-model.md#三月考事实与历史重放) 的 `SER01.TJRQ05D`、`SER02.TJRQ05`、`t_review_oa_fact.node_name`、`t_review_oa_fact.completed_at` 保留已有节点、完成证据、归属与月份判定，空日不调用延期算法，三类其他流程和研发任务保持原行为。INVALID 带可信日时继续计分并保留异常提示，无可信日按冲突处理。
- [X] T036 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTaskSelection.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 按 [data-model.md §三](data-model.md#三月考事实与历史重放) 的 `t_review_input.state`、`t_review_input.planned_on`、`t_review_input.completed_on`、`t_review_input.overdue_days`、`t_review_input.reason`、`t_review_task.effective_deduction`、`t_review_task.adjustment_change_id` 保存空日期证据并解除不适用核定。当前无延期时不删除历史决定，再次逾期恢复适用的最近决定，不引用其他人员或月份。
- [X] T037 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRuleSet.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRevisionMapper.java` 分开计算有效单量、完成数和可判数，接入完成率、单量奖和无逾期奖，保持核定、上下限和历史规则。
- [X] T038 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPreviewService.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshInputs.java` 贯通规则、截止日、来源水位、摘要与二次校验，保留旧版指纹，避免仅日期或仅规则变化漏算。
- [X] T039 [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPublicationMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java` 统一自动与手动路径，在最终锁内校验 [data-model.md §三](data-model.md#三月考事实与历史重放) 的 `t_review_period.revision`、`t_review_period.version`、`t_review_period.cutoff_date`、`t_review_sheet.revision` 和签批指纹，失败保留上一版并提供保护原因。首次升版前做只读预检，规则编号也参与保护。命中签批时即使同分也阻断整月发布，锁内再查以覆盖并发签字。
- [X] T040 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeService.java` 按已发布规则复核来源水位、受保护月表及待发布变更，避免仅缺预计日导致额外阻断。
- [X] T041 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentHistoryMapper.java` 核对正扣条件、撤销旧核定关联、历史追溯和旧版本拒绝，限制变更只影响绩效。联查 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentDecision.java`，从当月决定历史取同人、分项、流程和来源单号最近决定，SET 按新原扣封顶，RESTORE 按最新原扣。
- [X] T042 [P] [US2] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEvidenceMapper.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshStatusService.java` 统一规则提示、版本、延期依据和刷新结果，保持原人员范围并消除空日期虚构区间。提供可信日沿用、无基线冲突及规则升版触及签批的不同原因，不披露人员范围外信息。
- [X] T043 [US2] 在 `prdmanage-frontend/src/api/monthlyReview.ts`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue` 和 `prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue` 适配扩展规则与完成率，刷新后整体切换版本并保留原保护提示。规则切换受阻时显示整月保留旧版的原因与当前版号。
- [X] T044 [US2] 在 `prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue` 与 `prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentList.ts` 处理空日原因、无正额扣分、失效版本刷新和原核定历史，禁止跨版拼接或回写单据。
- [X] T045 [US2] 依据 `specs/006-update-support-reopen-projects/quickstart.md` 复跑 T029～T032，登记 SC-002 的 20 组、SC-007 的 12 组和 SC-003 补填、改期、清空各自 ≤60 秒的页面耗时及四处同版证据到新建的 `specs/006-update-support-reopen-projects/e2e/review-results.md`，保护样本覆盖数为零。执行故事 2 场景 8～10 及 SC-008 第二步，复用 T028 两张旧单核对补齐前 0 分、补齐后原扣实扣各 1 分。两步合并登记。

**检查点**　旧月不变，新月仅按可信预计日计扣。后台完成时间不能替代页面可见时间。

## Phase 5: User Story 3 - 在运维支持同步并查看最新结果（P1）

**目标**　复用原工单记录及运行实例，停用针对 OA 的历史状态更新，覆盖 FR-008、FR-009、FR-014。

**独立验收**　以管理员、仅查看和无工单查看权三种身份验证双入口、同批次、查询无写及历史更新排除，普通工单仍可办理。

### 先验证现状

- [X] T046 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/issue/OaSyncRunIntegrationTest.java` 增加两个入口同时启动、无记录、失败、旧终态落库失败后 GET 无写及归档同步对照。将运维与原工单双向人工改写成功用例改为两个入口都拒绝，验证 OA 同步后两处共同变化。保留普通手工工单成功对照。
- [X] T047 [P] [US3] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/issue/IssueHistoricalStatusAndDrillFilterTest.java` 与 `prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesExpectedDateAndHistoricalStatusTest.java` 覆盖历史预览、总数、选中、全部、预览后来源变化及普通手工记录。
- [X] T048 [P] [US3] 新建 `specs/006-update-support-reopen-projects/e2e/operations.cjs` 覆盖三种身份按钮、原工单与运维共享进度、同号其他类型隔离、切换页签、查询无副作用和完成刷新。

### 实施

- [X] T049 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueHistoricalStatusService.java` 统一候选、计数与全部锁定的来源排除条件，执行选中或旧请求时复核来源及版本，OA 行不计成功。
- [X] T050 [P] [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesHistoricalStatusService.java` 将同一排除规则应用于四类支持单并保留历史手工记录操作与旧审计。
- [X] T051 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunMapper.java` 将 get/latest 的终态补写移至完成回调及后台恢复，保持未完成批次互斥、按批次幂等、覆盖记录一致，不依赖打开结果页重试。
- [X] T052 [US3] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunController.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncSettingsController.java` 复核原管理员、工单查看权及权限收回，保留 HTTP 202、reused 和 BSCM04 结果范围。按 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueLifecycle.java` 核对归档证据、来源时间与双入口同一状态。
- [X] T053 [US3] 在 `prdmanage-frontend/src/api/oaSync.ts` 与 `prdmanage-frontend/src/views/issue/OaSyncDialog.vue` 复用工单模式、已有配置和批次，区分主动同步和查看最新结果，处理加载、无结果、失败、取消、切换类型与过期响应。
- [X] T054 [US3] 在 `prdmanage-frontend/src/views/presales/SupportWorkspace.vue` 和 `prdmanage-frontend/src/views/issue/IssueList.vue` 为有权用户单独开放运维同步及查看最新结果，结束刷新，不开放历史状态更新和新建。同步核对 `prdmanage-frontend/src/views/presales/PresalesList.vue` 仅保留适用的非 OA 历史操作。
- [X] T055 [US3] 按 `specs/006-update-support-reopen-projects/quickstart.md` 复跑 T046～T048 的同步、结果查询和历史状态用例，新建 `specs/006-update-support-reopen-projects/e2e/operations-results.md` 登记 SC-004 的批次、只读 GET、归档前后状态、五类候选和关闭数、普通工单成功及越权失败。使用 006 样本复验 T014 中的历史状态拒绝，原工单改写拒绝在 T072 复验。

**检查点**　原工单与运维共享 ID、版本、任务和结果。历史更新不能成为管理员例外。

## Phase 6: User Story 4 - 只读查看五类 OA 技术支持单（P1）

**目标**　所有页面和间接操作按真实来源执行只读，覆盖 FR-009、FR-010、FR-014、FR-015。

**独立验收**　五类各一单，两种身份分别试增改删。核对页面、旧链接和直接提交，另验原工单、无权用户、混合批次、普通工单及存量手工单。

### 先验证现状

- [X] T056 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/presales/SupportScopeIntegrationTest.java` 覆盖五类主路径与旧请求，验证来源伪造、越权保密、缺省类型、原单和参与人不变以及导出授权。将旧的四类人工创建成功断言改为拒绝，普通维护正例使用 T003 预置手工单，OA 样本由真实同步入口接收回环数据。
- [X] T057 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/issue/IssueHistoricalDateServiceTest.java` 与 `prdmanage-backend/src/test/java/com/prdmanage/module/issue/IssueObjectLinksTest.java` 覆盖历史补日期、混合选择、工单优先级、附件与客户绑定拒绝。
- [X] T058 [P] [US4] 在 `prdmanage-backend/src/test/java/com/prdmanage/module/rd/RdCascadeDeleteTest.java` 和新建的 `prdmanage-backend/src/test/java/com/prdmanage/module/integration/OaMergeGuardTest.java` 验证项目删除及合并原子拒绝、普通引用成功与来源映射不变。
- [X] T059 [P] [US4] 新建 `specs/006-update-support-reopen-projects/e2e/readonly.cjs` 实现 SC-005、SC-009 的两身份矩阵，覆盖列表、详情、关联页面、抽屉、旧表单、原工单和直接提交，校验拒绝前后数据。已开放写接口、无权限和无 DELETE 路由分组断言，不要求无路由返回业务提示。

### 实施

- [X] T060 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueTypes.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueMapper.java` 按 [data-model.md §一](data-model.md#一身份和权限) 的 `IssueTypes.Summary.hasOaSource`、`IssueTypes.Detail.hasOaSource` 批量投影真实工单来源及版本，保留原对象范围，验证详情展开 Summary 后来源标记仅序列化一次。
- [X] T061 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesTypes.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesMapper.java` 按 [data-model.md §一](data-model.md#一身份和权限) 的 `PresalesTypes.Summary.hasOaSource`、`PresalesTypes.Detail.hasOaSource` 同步清单及详情标记，避免逐行查询及详情展开 Summary 后重复输出同名标记。
- [X] T062 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueTransitions.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueBulkStatusService.java` 为原工单和运维共用写服务接入 T011，锁内阻止编辑、优先级、处理人、附件和批量变更，保留普通需求及 Bug 创建与工单同步。
- [X] T063 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesTransitions.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesBulkStatusService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesRelations.java` 对状态、参与人、附件及关联写入复核调用上下文，覆盖 T023 之外的入口，保留内部同步专用调用。
- [X] T064 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceService.java` 拒绝人工来源确认与客户绑定，保留授权读取、差异和同步内部匹配。
- [X] T065 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueHistoricalDateMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueHistoricalDateService.java` 排除 OA 补日期候选、总数、全选并复核指定记录，防止旧预览写入。
- [X] T066 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectMapper.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectService.java` 于删除前锁定待解除关联的支持单和工单，涉及 OA 引用时返回依赖冲突并回滚，普通关联沿用旧行为。
- [X] T067 [P] [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationProjectMergeMapper.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationProjectMergeService.java` 在迁移业务外键或来源映射前复查 OA 引用，受限时整笔回滚并校验无部分写入。
- [X] T068 [US4] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/issue/OperationsSupportController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueController.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java` 逐一核对旧接口权限、只读错误和未开放 DELETE 拒绝，保持原不可见对象响应与同步入口隔离。可见且原有维护权限者对已开放入口的 OA 人工写请求返回 409 OA_SOURCE_READ_ONLY。无主单删除路由保持 404 或 405，不新增 DELETE。
- [X] T069 [US4] 在 `prdmanage-frontend/src/api/issue.ts`、`prdmanage-frontend/src/api/presales.ts` 和 `prdmanage-frontend/src/router/index.ts` 共享来源字段与旧路由限制，来源未明时不显示写操作，旧支持新建提示仅 OA 同步，旧编辑走有权详情且不误伤手工单。
- [X] T070 [P] [US4] 在 `prdmanage-frontend/src/views/issue/IssueList.vue`、`prdmanage-frontend/src/views/issue/IssueActions.vue`、`prdmanage-frontend/src/views/issue/IssueForm.vue`、`prdmanage-frontend/src/views/issue/IssueDetail.vue`、`prdmanage-frontend/src/views/issue/IssueOverviewDrawer.vue` 和 `prdmanage-frontend/src/views/issue/OaIssueSourcePanel.vue` 按来源限制原工单与运维操作，包括历史、批量、优先级、客户和附件。
- [X] T071 [P] [US4] 在 `prdmanage-frontend/src/views/presales/PresalesList.vue`、`prdmanage-frontend/src/views/presales/PresalesActions.vue`、`prdmanage-frontend/src/views/presales/PresalesOverviewDrawer.vue` 和 `prdmanage-frontend/src/views/presales/PresalesDetail.vue` 统一四类行操作和勾选限制，混合清单保留手工单维护与原授权查看、历史及导出。
- [X] T072 [US4] 按 `specs/006-update-support-reopen-projects/quickstart.md` 复跑 T056～T059，新建 `specs/006-update-support-reopen-projects/e2e/readonly-results.md` 登记 SC-005 的 30 组拒绝与两次同步共新增 5 条、SC-009 旁路及非 OA 对照，并复验 SC-004。补跑 T014 和 T046 中依赖五类只读的全部旧写入口回归。

**检查点**　管理员和原维护人员均无法手改 OA 单，普通工单原权限不变。

## Phase 7: User Story 5 - 编辑已完成项目并恢复开发（P2）

**目标**　分离常规资料维护和显式恢复开发，覆盖 FR-011、FR-012、FR-013、FR-014。

**独立验收**　在一项目内完成资料更新、恢复开发、新增任务、任务处理和再次完成，核对历史及无权限、归档、祖先、过期和并发拒绝。

### 先验证现状

- [X] T073 [P] [US5] 新建 `prdmanage-backend/src/test/java/com/prdmanage/module/rd/RdProjectReopenTest.java` 先验证编辑、REOPEN、CLOSE 的状态、权限、层级锁和版本，检查普通编辑不能隐式改状态或更换编号。
- [X] T074 [P] [US5] 新建 `specs/006-update-support-reopen-projects/e2e/project-reopen.cjs` 以编辑权与任务新增权分离的身份测试页面及 POST，覆盖继承归档、已完成祖先、过期、双窗口竞争、再次完成和原任务不变。

### 实施

- [X] T075 [US5] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectMapper.java` 增加 REOPEN 和可见项目的 canReopen 投影，按 [data-model.md §四](data-model.md#四项目状态) 的 `t_rd_project.id`、`t_rd_project.project_no`、`t_rd_project.parent_id`、`t_rd_project.archived_at` 及祖先条件计算资格，不泄露上级资料。
- [X] T076 [US5] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectLocks.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectService.java` 保留全局 requireUsable，仅调整普通资料更新并独立处理 REOPEN。按 [data-model.md §四](data-model.md#四项目状态) 的 `t_rd_project.status`、`t_rd_project.version`、`t_rd_project.start_date`、`t_rd_project.actual_end_date` 校验树锁、祖先、状态和并发版本，保留 CLOSE 依赖检查。
- [X] T077 [US5] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectService.java` 和 `prdmanage-backend/src/main/java/com/prdmanage/module/system/OperationAudit.java` 复用审计并核对 [data-model.md §四](data-model.md#四项目状态) 的 `t_operation_log.change_summary`，记录资料与状态前后变化、旧完成事实及新版本。失败不得产生成功痕迹。
- [X] T078 [US5] 在 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectWorkController.java` 与 `prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java` 核对 POST 编辑、状态流转和独立任务权限，按 [data-model.md §四](data-model.md#四项目状态) 的 `t_rd_task.project_id` 限定原项目新增，确认旧任务、成员、移动与归档约束不变。
- [X] T079 [US5] 在 `prdmanage-frontend/src/api/rd.ts` 和 `prdmanage-frontend/src/views/rd/presentation.ts` 补充动作、可用性及显示名称，沿用 transition 请求和字符串版本。
- [X] T080 [P] [US5] 在 `prdmanage-frontend/src/views/rd/ProjectList.vue` 与 `prdmanage-frontend/src/views/rd/ProjectForm.vue` 开放符合条件的已完成项目资料编辑，保留归档只读、固定编号和父级移动限制。
- [X] T081 [P] [US5] 在 `prdmanage-frontend/src/views/rd/ProjectActions.vue`、`prdmanage-frontend/src/views/rd/ProjectDetail.vue` 和 `prdmanage-frontend/src/views/rd/ProjectWork.vue` 增加独立恢复确认、取消、冲突刷新及成功后按任务权限重新展示新增入口。
- [X] T082 [US5] 按 `specs/006-update-support-reopen-projects/quickstart.md` 执行 T073、T074，新建 `specs/006-update-support-reopen-projects/e2e/project-results.md` 登记 SC-006 完整路径、五种受限场景、并发仅一次成功及审计前后值，复验项目删除的 OA 引用保护。

**检查点**　同一项目可再次完成，项目副本和误改旧任务数均为零。

## Phase 8: Polish & Cross-Cutting Concerns（集成、验收和本地交付）

**目标**　五个故事都通过后统一复核，按实测结果判定交付。

- [X] T083 [P] 在 `design/详细设计.md` 更新两份接口约定、权限矩阵、规则切换与重开动作，按 `rule/UI设计规范.md` 核对只读及状态描述，递增版本并保留修订记录。
- [X] T084 [P] 新建 `specs/006-update-support-reopen-projects/e2e/query-review.md` 记录清单、计数、导出、历史候选、祖先资格与事实查询的执行计划、索引和数据规模。验证无逐行查询，异常先修正复验。
- [X] T085 [P] 新建 `specs/006-update-support-reopen-projects/e2e/layout.cjs` 验证五页签切换、空值与异常、窄容器标题和链接换行、分页右下对齐、重复点击与失权后刷新，保留脱敏证据。
- [X] T086 按 `specs/006-update-support-reopen-projects/quickstart.md` 补全新增样本、研发重开测试和专库回归命令，执行后端全量、前端类型检查与构建、四组业务专库、独立数据库查看专库和浏览器验收，复跑 `prdmanage-backend/src/test/java/com/prdmanage/module/access/PostOnlyContractTest.java` 及新增用例，在 `specs/006-update-support-reopen-projects/acceptance.md` 汇总 SC-001 至 SC-009 的实测、拒绝路径、跳过项和恢复结果。对比旧用例清单，确认旧场景均已有对应断言且未跳过。
- [X] T087 复核 `specs/006-update-support-reopen-projects/data-model.md` 与实际迁移、原包备份及停写方案，按当前版本同步 `prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json` 的版本与发布说明及 `prdmanage-frontend/package-lock.json`，核对登录页更新简要。
- [ ] T088 依 `specs/006-update-support-reopen-projects/plan.md` 核对本地实例、端口、备份和调度开关，仅本地执行 `python3 deploy/publish-local.py`（入口 `deploy/publish-local.py`），验证自动重启、健康、登录页和已授权工作区版本。保留进程 OA 定时停用、月考自动核算开启，不动持久计划，失败按原包与匹配备份恢复并登记。
- [X] T089 在 `specs/006-update-support-reopen-projects/acceptance.md`、`plan/plan-20261229-01-技术支持预计完成日期与研发项目重开.md` 和 `specs/006-update-support-reopen-projects/tasks.md` 按证据登记状态，标明无法完成的验证。停止本轮隔离进程并复核端口，按归属清理中间产物，发布目录仅保留当前与最近一个历史版本，保留必要回退资料。

## Dependencies & Execution Order

同一阶段默认按编号串行，相邻的并行组也要先完成上一组。实现依赖与验收按下图执行，箭头表示必须完成的前置。US1～US4 均为 P1，US5 为 P2。

```text
准备 T001–T005 → 基础 T006–T012 → US1 T013–T028
US1 → US2 T029–T045
US1 → US3 T046–T055 → US4 T056–T072
US2 + US4 → US5 T073–T082 → 集成 T083–T089
```

- 先完成 US1 日期和四类新增保护。US2 依赖可信日期和事实摘要，US3 复用 US1 已改的售前清单。US2 与 US3、US4 可分线实施，验证数据使用独立副本，共用页面库时排队执行。
- US4 接续 US3 的历史候选、授权与页面改动。US5 排在 P1 后，避免和 US4 同时改动研发项目服务与映射。所有故事的最终集成及发布须等五个检查点通过。
- 每个并行组在所在阶段前序任务或组完成后启动。仅并行不同文件，涉及数据库、构建目录和服务端口的运行使用不同实例或串行复跑。各阶段末的验收读取本阶段全部结果。

## Parallel Examples

| 阶段 | 可并行组，每组内部可同时开展 | 示例 |
| --- | --- | --- |
| 准备 | T002～T004 | 回环样本、旧库样本与计时采集 |
| 基础 | T006～T007，T009～T010 | 迁移核对与来源策略反例，随后分别维护元数据和设计 |
| US1 | T013～T016，T019～T020，T026～T027 | 日期解析完成后分别处理业务合并和月考事实 |
| US2 | T029～T032，T040～T042 | 发布事务完成后分别验证冻结、调整和月表查询 |
| US3 | T046～T048，T049～T050 | 工单和四类支持的历史候选各自修改 |
| US4 | T056～T059，T060～T061，T062～T067，T070～T071 | 来源投影完成后各写服务分开处理，最终分别接入两类页面 |
| US5 | T073～T074，T080～T081 | 项目接口就绪后分别做表单和恢复动作 |
| 集成 | T083～T085 | 契约说明、执行计划和窄屏检查 |

## Implementation Strategy

1. **最小可验收范围**　T001～T028。在隔离环境演示 SER01 和 SER02 同号不同日期，验证再同步、清空、旧值隔离、权限、筛选和导出。不以首批结果替代其他故事验收。
2. **增量集成**　复用 [隔离指南](quickstart.md) 的入口、专库和验收口径。每个故事按对应 [规格](spec.md) 的 Given、When、Then 记录成功与拒绝证据，保护历史数据。只读和重开的间接关联写入在 US5 再复核。
3. **统一交付**　五个检查点全部通过后进行合并回归、本地发布和正常入口复核。涉及失败时保留证据，修复后重验受影响路径，禁止将调度配置、测试身份或合成成绩带入正式环境。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 建立功能 006 的五故事任务清单、字段引用、依赖、并行组与验收顺序。|
| 1.0.1 | 2026-12-29 | 保留 89 项任务编号，落实已确认的核定、日期、写入限制、测试改造、专库、分步验收和签批预检。|
| 1.0.2 | 2026-12-29 | 按实际执行结果登记实施及分阶段验证进度。 |
| 1.0.3 | 2026-12-29 | 执行第九阶段，按实测更新进度与未验范围。 |

## Phase 9: Convergence

- [X] T090 CRITICAL F1 统一旧绩效调整向导与技术支持清单的售前预计日。修正 PerformanceAdjustmentWizardMapper.java 的 TICKET_DATES、PRESALES_SUPPORT 逾期谓词及共用计数条件，按真实 OA 关联投影有效日期。用仍可使用旧向导的隔离配置验证同一用户、同一截止日下手工旧日不显示也不入逾期池，有来源记录与清单一致，保留普通工单规则和旧入口启停限制。 per Constitution III、FR-002、FR-005、T024 (contradicts)
- [X] T091 CRITICAL F2 修复售前、售后单条写入已提交但批次未成功时的预计日一致性。核对 OaPresalesSyncApplier.java、OaPresalesSyncRunService.java 与 ReviewOaFactMapper.java 的生效边界，防止失败批次清空或替换可信日期及后续沿用基线。以首单清空或改期、后续单失败、取消和中断恢复为反例，验证单据、来源及月考按同一有效依据读取，保留失败审计，成功重试只生效一次，不改其他流程。 per Constitution IV、FR-001、FR-003、FR-007、US1/AC4、T021 (contradicts)
- [X] T092 HIGH F3 补齐 SC-002 的 20 组和 SC-007 的 12 组核对。扩充 review-dates.sql、review-dates.cjs 和专库测试，从两类 OA 节点、日期和旧事实经真实选取与核算路径生成结果，覆盖个人和组长去重，避免用预填延期天数替代。逐组核对月考列表、个人月表、依据、调整清单的版本、截止日及适用分数，检查无正扣条目、完成率和两项奖励，在 review-results.md 登记逐组结果。 per SC-002、SC-007、US2/AC1–3、US2/AC5–7、T029、T045 (partial)
- [X] T093 HIGH F4 在 oa-fixture.cjs、dates.cjs 及 PresalesOaSyncIntegrationTest.java 中让 SER01 与 SER02 同号且同时持有不同预计日。交替同步、单侧改期与清空后分别比对两单的来源、列表、闭区间筛选、详情、导出、版本、申请日及节点提交时间，证明另一单不受影响，登记交叉校验结果。 per US1/AC1、FR-001、FR-002、SC-001、T028 (partial)
- [X] T094 MEDIUM F5 在 OaPresalesSourceMapper.java 与 OaPresalesSourcePanel.vue 补齐旧来源尚无 expectedState 时的预计日和依据展示。仅对 SER01、SER02 标明暂无可信 OA 日期，与明确清空、缺键和异常沿用区分，不回显旧人工值。用迁移后首次同步前和补齐后的页面及接口验证。 per FR-002、FR-005、US1/AC6、T026 (partial)
- [X] T095 MEDIUM F6 扩充 baseline.sql 与 migration-check.sql，在 V36 预置非空历史事实及观察、COM04、BSAL05 和带来源 BSCM04 对照，并保留已签批冻结样本。比较 V37 初次升级、重跑和异库恢复前后的来源键、摘要、观察引用、非目标日期与版本、成绩和签批值，避免空表检查误判通过。 per T006、T012、plan A (partial)
- [X] T096 MEDIUM F7 按 T086 将受影响的旧场景逐项映射到现有断言及实际执行结果，区分默认跳过后已另跑和仍未验的场景。对相关时钟、并发等未覆盖项按对应开关隔离补跑。原始研发导入 32 页 616 行工作簿及附件可用时复验原件场景，不可用时保留阻塞说明，不能以合成样本替代原件通过结论。将证据补入 acceptance.md。 per T086、T089 (partial)
- [ ] T097 MEDIUM F8 在本轮修正后的本地发布验收中完成 T088 剩余的登录后复核。使用已授权会话从工作区点击版本号，核对与登录页、当前发布包的版本、时间和更新简要一致，在 acceptance.md 登记脱敏结果并同步 T088 状态。无可用会话时保留待核，不用登录页结果替代。 per T088、plan 本地交付 (partial)
