---
description: "功能 004 开发与验收任务清单"
---

# Tasks: OA 定时同步、当月实时考核、绩效调整授权与全系统 POST 切换

**版本** 1.0.13　**日期** 2026-12-24　**功能目录** `specs/004-automate-oa-performance/`

**输入** [规格 v1.0.4](spec.md) · [实施计划](plan.md) · [研究决策](research.md) · [数据模型](data-model.md) · [验证指南](quickstart.md) · [项目记录](../../plan/plan-20261223-04-OA定时同步与当月实时考核.md)

**范围** 三个 P1 故事沿用规格原编号。全系统提交方式为公共前置项，独立验收。初始 81 项，其中 49 项可在前置工作完成后分组并行。第 7～10 阶段追加 24 项，合计 105 项。已完成 102 项，T035、T073、T089 共用同一组延期真人验收。按规格明确要求的独立验收场景与 SC-001～006 编排验证。

## Format 与路径约定

- `[P]` 仅适用于文末列出的同批独立文件，开始该批前必须满足前置条件。其余按编号依次完成。故事标签仅用于阶段 3～5。核对实现和证据后才勾选。
- 所有文件路径相对仓库根目录，尚不存在的实现、验证脚本和证据文件在对应任务创建。先写场景并确认现有行为与预期的差距，再实现及执行。只在隔离样本写入，凭据由环境注入。真人未参加、未授权或用例未执行时如实记录，保留未完成状态。
- 字段链接指向 [data-model.md](data-model.md) 的定义段落。既有对象沿用原列名，对应 V4、V13、V23 同步批次、V25 请求去重、V27 事项及 V32 变更。before_value、after_value 后的点号表示快照内部字段。阅读字段时同时适用模型开头的日期、精度及编号约定。V33、V34 如已占用，按 T001 结果顺延并同步文档。
- 规范、设计与验收文档新建时建立版本记录，后续修改递增版本并追加当日修订。实施记录不含令牌、口令、真实个人资料或原始业务正文。

## Phase 1: Setup · 基线与隔离环境

**目标** 识别实际调用方、依赖版本、写入范围和可复现的测试环境。

- [X] T001 [P] 核对实际工作树版本、依赖锁、最新 Flyway 号与单活进程，登记隔离端口归属、备份位置和基线测试结果，分开标注未运行项。`specs/004-automate-oa-performance/acceptance.md`
- [X] T002 [P] 对照 Spring 映射、Vue 调用及在用脚本复扫原 PUT，建立逐地址、资源类型、主体、动作、成功与拒绝的验收矩阵并标识原 POST 静态路由。把通用导出与数字编号更新的七组交集按资源列入矩阵。`specs/004-automate-oa-performance/post-coverage.md`、`specs/004-automate-oa-performance/contracts/post-migration.md`
- [X] T003 [P] 按指南编制测试启动前检查，限定回环地址、专库、Redis 和文件根，拒绝源覆盖或工作区端口，清理互斥开关，禁止导出凭据。`specs/004-automate-oa-performance/e2e/check-isolation.ps1`

**检查点** 确认专库可丢弃、无真实 OA 出站，路径矩阵能追溯到控制器、前端和脚本。基础准备完成后不更换样本口径。

## Phase 2: Foundational · 全系统提交方式和后台运行基础

**目标** 按[全系统更新契约](contracts/post-migration.md)覆盖 FR-018、FR-019、FR-020。所有原 PUT 仅接受 POST，同址同动作，取消旧方法。先验收公共改造，再启用两项独立后台能力。

### 契约与回归准备

- [X] T004 [P] 先按路径矩阵编写契约检查，对照实际注册方法、原调用参数、授权动作、静态路径优先级、直达旧请求的拒绝与零副作用。通过 Spring 实际匹配结果逐一断言七类导出和编号更新的 HandlerMethod 及鉴权分支。`prdmanage-backend/src/test/java/com/prdmanage/module/access/PostOnlyContractTest.java`
- [X] T005 [P] 编排仅阻断 PUT 的浏览器回归，覆盖密码、OA 设置、月表事件、超时结果核对和旧页面刷新，采集脱敏方法与状态。`specs/004-automate-oa-performance/e2e/post-only.cjs`

### 方法、权限、调用方与独立验收

- [X] T006 增加显式更新动作标记并在已匹配的处理方法上判定 EDIT，保留独立鉴权及新增、批量删除、导出和合并分支。`prdmanage-backend/src/main/java/com/prdmanage/module/access/UpdateAction.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java`
- [X] T007 [P] 移除跨域 PUT，保证预检与有效 POST 工作，检查有权旧 PUT 直达时的 405 封装和无转发行为。`prdmanage-backend/src/main/java/com/prdmanage/config/SecurityConfiguration.java`、`prdmanage-backend/src/main/java/com/prdmanage/common/ApiExceptionHandler.java`
- [X] T008 [P] 统一写超时或响应丢失后的查证提示，禁止重发、换方法与敏感内容日志，检查调用方错误提示。`prdmanage-frontend/src/utils/http.ts`
- [X] T009 [P] 按契约第 1～2、12 项切换密码、评论及消息更新，保留密码校验、会话失效和各资源的可见范围。`prdmanage-backend/src/main/java/com/prdmanage/module/auth/AuthController.java`、`prdmanage-frontend/src/api/auth.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/comment/CommentController.java`、`prdmanage-frontend/src/api/comment.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/inbox/InboxController.java`、`prdmanage-frontend/src/api/inbox.ts`
- [X] T010 [P] 按契约第 3～5、10～11、25、35～38 项切换组织、字典、角色、用户和模块权限更新，保留各专用管理动作及原有新增分支。按导出分流契约限制 roles 的末段数字编号，保留原正数与范围校验。`prdmanage-backend/src/main/java/com/prdmanage/module/system/DepartmentController.java`、`prdmanage-frontend/src/api/system.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/DictionaryController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/PermissionController.java`、`prdmanage-frontend/src/api/permission.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/role/RoleController.java`、`prdmanage-frontend/src/api/role.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/system/UserController.java`
- [X] T011 [P] 按契约第 6～9、27～28 项切换设备、图片、兼容性及软硬件的全部地址和条件更新，复核新增与编辑分流。按导出分流契约限制 device-models 的末段数字编号，保留原正数与范围校验。`prdmanage-backend/src/main/java/com/prdmanage/module/catalog/DeviceController.java`、`prdmanage-frontend/src/api/catalog.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/catalog/ProductController.java`
- [X] T012 [P] 按契约第 13～16 项切换集成项目、联系人、设备与交付任务，保留父对象范围和原合并权限。按导出分流契约限制 integration-projects 的末段数字编号，保留原正数与范围校验。`prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationProjectController.java`、`prdmanage-frontend/src/api/integration.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationRecordsController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/integration/IntegrationTaskController.java`、`prdmanage-frontend/src/api/delivery.ts`
- [X] T013 [P] 按契约第 29～33 项切换研发项目、成员、任务包和任务编辑，保留批量及历史操作语义。按导出分流契约限制 rd-projects、tasks 的末段数字编号，保留原正数与范围校验。`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectController.java`、`prdmanage-frontend/src/api/rd.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectWorkController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskController.java`
- [X] T014 [P] 按契约第 17、19～23、26 项切换工单、运维、支持流程、两套 OA 设置及来源补正，保留各类型查询参数和出站协议。按导出分流契约限制 issues、presales-supports 的末段数字编号，保留原正数与范围校验。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueController.java`、`prdmanage-frontend/src/api/issue.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceController.java`、`prdmanage-frontend/src/api/oaSync.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSourceController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncSettingsController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OperationsSupportController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/PresalesController.java`、`prdmanage-frontend/src/api/presales.ts`
- [X] T015 [P] 按契约第 18、24、34 项切换月表事件、岗位分配和旧调整编辑，保持专属权限、请求号、版本及 PATCH 反馈。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-frontend/src/api/monthlyReview.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentController.java`、`prdmanage-frontend/src/api/performanceAdjustment.ts`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRoleController.java`
- [X] T016 [P] 同步修改现有月考和调整脚本中的旧调用、请求监听与断言，保留历史运行证据。`specs/002-monthly-performance-review/e2e/monthly-review.cjs`、`specs/003-unify-performance-adjustments/e2e/adjustments-roles.cjs`、`specs/003-unify-performance-adjustments/e2e/adjustments-write.cjs`
- [X] T017 按 SC-006 执行各模板有效 POST、有效旧 PUT 与适用的拒绝或校验失败，覆盖仅新增及仅编辑、旧版本、重复提交、静态路径、密码会话及受限链路三个正常入口。对账每项记录数、版本与审计，补齐自有调用示例及外部切换说明。核对七类导出与编辑双向拒绝、响应类型及审计，记录误入其他操作次数。`specs/004-automate-oa-performance/post-coverage.md`、`design/详细设计.md`

**SC-006 检查点** 基线 26 个控制器、38 处声明、40 个路径模板、15 个前端文件的 33 处调用及在用脚本均能追溯。共享类型逐一展开，原更新正常发 PUT 为零，直达旧 PUT 受理和业务写入均为零，误新增、越权及过期覆盖为零。测试代理丢包不能充当服务端拒绝证据。 按[导出分流](contracts/post-migration.md#编号更新与导出分流)另行核对七类资源。

### 后台生命周期

- [X] T018 为两个独立后台作业提供就绪、恢复后启动和关停机制，绑定计划中的环境开关。迁移、初始化及切换命令硬关闭，测试默认停用，排除与已有清理任务互相阻塞。`prdmanage-backend/src/main/java/com/prdmanage/config/BackgroundJobConfiguration.java`、`prdmanage-backend/src/main/java/com/prdmanage/PrdManageApplication.java`、`prdmanage-backend/src/main/resources/application.yml`
- [X] T019 在测试源码提取可推进业务时钟，验证选择性开启、工具模式零触发及上下文结束无遗留线程，保留原时钟回归。同步隔离时钟测试的 grants 与指南中四项办理样本，保留原权限和专库保护，禁止改动正式授权。`prdmanage-backend/src/test/java/com/prdmanage/common/MutableBusinessClock.java`、`prdmanage-backend/src/test/java/com/prdmanage/common/ReviewAdjustmentClockTest.java`、`prdmanage-backend/src/test/java/com/prdmanage/config/BackgroundJobConfigurationTest.java`

**检查点** 公共契约和运行隔离均通过后进入故事实施。运行开关与业务计划启停相互独立。

## Phase 3: User Story 1 - 每天按五类配置自动同步 (Priority: P1) · MVP

**目标** FR-001、FR-002、FR-003、FR-004。配置人员在[每日计划](contracts/oa-schedule.md)统一设置一次，五类沿用各自的日期和现有批次链路。

**独立验收** 月考关闭，五类只连回环 OA。连续两业务日在指定分钟各启动一轮。施工申请按申请日，其他按归档日，15 条样本仅各类次日数据入选。停用、撞期、失败互不阻断，重复同步无重复记录，管理员能区分无数据和失败。

### 验收场景

- [X] T020 [P] [US1] 编写四个计划接口的契约用例，覆盖管理员与无权、时间和版本校验、开关、下一次时间、分页详情、未知轮次和脱敏。验证 lastSuccessAt 为空、成功空批、后续失败及旧轮次回看。`prdmanage-backend/src/test/java/com/prdmanage/module/issue/OaScheduleContractTest.java`
- [X] T021 [P] [US1] 编写专库集成场景，驱动两个上海业务日、重复领取、缺日期禁止全量、停用与超时、人工修正保护、配置并发、手工占用、撤权、漏轮、投递失败、重启及同号跨表恢复。`prdmanage-backend/src/test/java/com/prdmanage/module/issue/OaScheduleIntegrationTest.java`
- [X] T022 [P] [US1] 扩展回环 OA 样本，准备五类不同日期的前、当、后共 15 条，支持无数据、延迟、单类错误、重复同号、跨类型同号和人工补正对账。`specs/004-automate-oa-performance/e2e/oa-fixture.cjs`

### 模型、服务、接口与配置页

- [X] T023 [US1] 定义计划、轮次、五类配置快照和子项数据对象，建立增量迁移，包含初始行、索引、外键及一致性约束。同步修订对象模型与数据库设计并验证空库与升级。`prdmanage-backend/src/main/resources/db/migration/V33__oa_daily_schedule.sql`、`design/model.md`、`design/数据库设计.md`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleTypes.java`
- [X] T024 [P] [US1] 实现计划读写、行锁、并发更新及下次执行游标，输出脱敏变更审计。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleMapper.java`。按 [data-model.md](data-model.md) 实现 [t_oa_schedule.id](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.enabled](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.daily_time](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.next_due_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.version](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.authorized_by](data-model.md#1-每日计划和执行记录)、[t_oa_schedule.updated_at](data-model.md#1-每日计划和执行记录)
- [X] T025 [P] [US1] 实现业务日领取、轮次汇总持久化、倒序分页、待恢复轮次及类型关联查询。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleRoundMapper.java`。按 [data-model.md](data-model.md) 实现 [t_oa_schedule_round.id](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.business_date](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.planned_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.schedule_version](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.authorized_by](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.state](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.started_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.finished_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_round.reason_code](data-model.md#1-每日计划和执行记录)
- [X] T026 [P] [US1] 实现子项快照、类型与批次绑定、条件终结和中断查询，覆盖投递快照清理及批次统计回填。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleItemMapper.java`。按 [data-model.md](data-model.md) 实现 [t_oa_schedule_item.round_id](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.workflow_type](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.config_version](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.enabled_snapshot](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.start_date](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.date_kind](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.state](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.reason_code](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.started_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.finished_at](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.issue_run_id](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.support_run_id](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.created_count](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.updated_count](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.unchanged_count](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.failed_count](data-model.md#1-每日计划和执行记录)、[t_oa_schedule_item.dispatch_snapshot](data-model.md#1-每日计划和执行记录)
- [X] T027 [P] [US1] 按契约定义前端计划与轮次类型，封装设置 GET、POST 和轮次列表、详情 GET。对接每项可空 lastSuccessAt。`prdmanage-frontend/src/api/oaSchedule.ts`
- [X] T028 [US1] 定义五类流程的启动适配接口，封装保存时的时分校验、管理员复验、计划锁及先处理到期再变更的事务。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/ScheduledFlowAdapter.java`
- [X] T029 [P] [US1] 为工单提供 BSCM04 适配，复用本类配置校验、槽位、工单和补放流程。批次与子项同事务绑定，提交后才投递，保留手动 reused 语义。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueScheduleAdapter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncSettingsService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunService.java`。按 [data-model.md](data-model.md) 实现 [t_oa_sync_run.config_snapshot](data-model.md#4-既有字段与接口投影)
- [X] T030 [P] [US1] 为 COM04、SER01、BSAL05、SER02 提供默认模式适配，分别校验已保存日期、配置与槽位，复用原批次并在绑定提交后启动，不扩大取数范围。`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesScheduleAdapter.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSettingsService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncRunService.java`。按 [data-model.md](data-model.md) 实现 [t_presales_oa_sync_run.config_snapshot](data-model.md#4-既有字段与接口投影)
- [X] T031 [P] [US1] 在配置页加入全局开关、上海时分、独立保存、冲突重读、下次执行和轮次详情。展示各类实际日期、计数、最近成功时间及原因，保留手工入口与尚未保存的配置。标出查询时最近成功与本轮结束的区别，无历史时给出空态。`prdmanage-frontend/src/views/system/OaSyncSettings.vue`、`prdmanage-frontend/src/views/system/OaSchedulePanel.vue`
- [X] T032 [US1] 接通两套批次创建、取消、异常及终结路径与子项对账。保留原覆盖状态及来源锁，原批次详情按类型反查触发方式和轮次。实现按类型聚合最近成功时点的批量查询。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleCompletion.java`、`prdmanage-frontend/src/api/oaSync.ts`。按 [data-model.md](data-model.md) 实现 [t_oa_sync_run.status](data-model.md#4-既有字段与接口投影)、[t_oa_sync_run.finished_at](data-model.md#4-既有字段与接口投影)、[t_presales_oa_sync_run.status](data-model.md#4-既有字段与接口投影)、[t_presales_oa_sync_run.finished_at](data-model.md#4-既有字段与接口投影)、[t_presales_oa_sync_run.workflow_type](data-model.md#4-既有字段与接口投影)
- [X] T033 [US1] 实现到点领取、五项一致快照、改时防重、有界漏轮补记、独立投递和授权失效处理。原批次恢复后核对在途项并启用周期检查。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleCoordinator.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleService.java`
- [X] T034 [US1] 接通计划和轮次四个接口，投影状态、起止、各类最近成功时间、配置日期、错误与计数，限制配置权限并清除原始报文及地址。将查询时最近成功与本轮数据分别映射。`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaScheduleService.java`。按 [data-model.md](data-model.md) 实现 [ScheduleItem.lastSuccessAt](data-model.md#4-既有字段与接口投影)
- [ ] T035 [US1] 按 SC-001 从配置页验证连续两日、全部日期边界、手动补采、停用和失败隔离，核对 BSCM04 同单、无重复写入及修正保留。记录 SC-005 配置员独立判读结果。核对手动与定时、无历史、成功空批及部分失败后的时点。`specs/004-automate-oa-performance/e2e/oa-schedule.cjs`、`specs/004-automate-oa-performance/oa-acceptance.md`

**检查点** SC-001 及 SC-005 配置员部分可独立复核。保留原批次与计划轮次的对应关系，不迁移运维工单。

## Phase 4: User Story 2 - 核对当月实时分数 (Priority: P1)

**目标** FR-005、FR-006、FR-007、FR-008、FR-009、FR-010。按[当前月契约](contracts/reviews.md)在后台更新正式版本，由月考和清单共同读取。仅更新分数和依据。

**独立验收** 关闭 OA 定时作业，使用本地事实、手动模拟入库和已有调整权限。首次打开任一入口均无需手工核算。首次进入、同步、研发更正、人工调整、跨日各测两次，每次 60 秒内看到新结果或明确待核原因。比对授权依据与独立复算，跨年四项办理到次月才按原流程开放。签批、冻结和归档零覆盖。

### 验收场景

- [X] T036 [P] [US2] 编写月表、清单、个人依据与 refresh-status 契约用例，覆盖首版前、无权、无角色、无任务、来源异常、非 ACTIVE 月份、历史与未来月份、版本冲突、当月 PATCH 拒绝及次月原权限。有权样本逐项区分 REVIEW_MONTH_OPEN 与无权限，覆盖成绩不变时的权限标记变化。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewLiveContractTest.java`
- [X] T037 [P] [US2] 编写隔离库核算回归，覆盖首次发布、跨日逾期、年度切换、人员保护、手工写入竞态、失败回滚、异步旧结果晚到、重启恢复、无变化版本稳定和多页无重复核算。在旧轮读完后制造新提交，验证唤醒合并、即时重查、过时回调与失败连续段的计数、结束及重新开始。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewRefreshIntegrationTest.java`
- [X] T038 [P] [US2] 准备 169 人、至少 170 条有效支持明细及研发、核定、人工、缺岗、保护样本。独立列出各岗位和组长去重的预期分项与依据。按四项办理矩阵准备具备前置条件的独立副本与无权对照，核验隔离启动配置。`specs/004-automate-oa-performance/e2e/live-review.sql`、`specs/004-automate-oa-performance/e2e/expected-scores.csv`

### 持久化、核算、接口和同版刷新

- [X] T039 [US2] 定义刷新状态投影，创建刷新状态和流水增量迁移及索引，同步修订对象模型和数据库设计。核对既有月表、历史版本与迁移重复执行。落地失败次数、最近失败时间及结果一致性约束。`prdmanage-backend/src/main/resources/db/migration/V34__review_refresh.sql`、`design/model.md`、`design/数据库设计.md`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshTypes.java`
- [X] T040 [P] [US2] 实现尝试领取、版本条件更新、成功时间、失败与恢复状态持久化。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_refresh.month](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.attempt_seq](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.state](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.started_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.checked_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.published_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.published_revision](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.last_success_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.reason_code](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh.retry_at](data-model.md#2-当月正式成绩与刷新状态)
- [X] T041 [P] [US2] 实现按尝试记录发布和受阻流水、合并持续失败，支持按月查询与脱敏排障。保留首条失败上下文，原子更新连续失败并按结果或上下文切段。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshLogMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_refresh_log.id](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.month](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.attempt_seq](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.trigger_kind](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.old_revision](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.new_revision](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.cutoff_date](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.rule_version](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.started_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.finished_at](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.outcome](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.reason_code](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.failure_count](data-model.md#2-当月正式成绩与刷新状态)、[t_review_refresh_log.last_failed_at](data-model.md#2-当月正式成绩与刷新状态)
- [X] T042 [P] [US2] 保持反馈 PATCH，在字段授权后、幂等读取前及写入前执行上海月界判断。联动评定、反馈、确认、批准许可与错误码，保持冻结独立。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFeedbackService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewErrors.java`
- [X] T043 [P] [US2] 定义前端 live、serverMonth、当前版本与四项许可的类型并封装状态 GET，兼容未启用和历史月。将 accessStamp 作为独立于成绩版号的授权标记。`prdmanage-frontend/src/api/monthlyReview.ts`、`prdmanage-frontend/src/api/performanceAdjustment.ts`
- [X] T044 [US2] 实现正式期间快照比较与条件发布，首次建立月初名单，自动与人工写入分别记录来源。复用原期间状态和写保护。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPeriodService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewMembershipService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewPublicationMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_period.month](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.revision](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.version](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.rule_version](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.source_watermarks](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.cutoff_date](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.state](data-model.md#2-当月正式成绩与刷新状态)、[t_review_period.update_by](data-model.md#2-当月正式成绩与刷新状态)
- [X] T045 [US2] 按截止日、规则、名单、版本和完整来源水位判变，覆盖 OA 失败、研发更正与跨日。锁内复核，排除来源变化及跨月旧候选。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewInputService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSourceLock.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshInputs.java`
- [X] T046 [US2] 提取共用发布事务，复用全员奖扣、跨月计天、组内去重和 BSCM04 去重。仅复制一次事件与办理内容，保留核定及原始依据，检查受保护人员后原子切版。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewSheetMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java`
- [X] T047 [US2] 将手工核算、调整、整组事项和冻结接入一致锁序及尝试失效。校验当日截止、期间、来源和个人版本，旧版返回冲突，失败不留部分写入。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewFreezeService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewService.java`
- [X] T048 [US2] 实现 ACTIVE 当月启动即查及每 10 秒独立检查，同月单次在途。区分未变化、成功、受阻及失败，事务外按尝试记录失败、退避重试、重启恢复与月界重选。检查与核算分离，忙时合并唤醒，收尾原子复查并立即追赶，避免丢失变更或将来源冲突计作真实失败。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRefreshJob.java`
- [X] T049 [US2] 实现只读状态接口和授权投影，将 serverMonth、live、版本、截至时间与办理许可接入月考、个人、依据及调整列表。不得由 GET 触发写入或采集。按当前用户和所选月实时计算权限标记，禁止状态缓存，覆盖历史月和无成绩场景。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessStamp.java`。按 [data-model.md](data-model.md) 实现 [ReviewRefreshStatus.accessStamp](data-model.md#4-既有字段与接口投影)
- [X] T050 [US2] 实现两个入口共用的可见页轮询、单次在途、恢复前台、跨月和销毁处理。按请求序号丢弃迟到响应，保留已有跨页变更通知。首次获取授权基线，标记变化或失权优先清空旧数据并作废在途响应。跨页通知重验，复核失败暂停展示与提交。`prdmanage-frontend/src/views/performance/review/reviewRefresh.ts`
- [X] T051 [P] [US2] 在月考列表、个人月表和计分依据同版重载，显示截至时间、最近成功、更新状态及待核原因，分别提示无任务、无权限与历史结果。`prdmanage-frontend/src/views/performance/review/MonthlyReviewView.vue`、`prdmanage-frontend/src/views/performance/review/MonthlyReviewSheet.vue`、`prdmanage-frontend/src/views/performance/review/ReviewEvidenceDrawer.vue`
- [X] T052 [P] [US2] 在反馈面板按服务端月份与许可控制四项办理，跨年重读权限并保留已填内容，展示直接提交的业务错误。`prdmanage-frontend/src/views/performance/review/ReviewFeedbackPanel.vue`
- [X] T053 [P] [US2] 接通调整清单独立首次读取及切月状态，按版翻页。仅权限未变时旧弹窗保留输入并阻止过期提交，回执重读沿用原筛选和定位。`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue`、`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentList.ts`、`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentChange.ts`
- [X] T054 [US2] 按 SC-002 从两个入口分别首次打开并完成五种场景各两次真实计时。按 SC-003 独立核对四岗及缺岗、逾期一天、核定保留及实扣回落、研发规范增删、跨年四项办理和保护。逐次登记耗时和分差。一次研发更正覆盖在途重叠，从更正提交计入等待和追赶。按隔离授权矩阵分别验证当月 409 原因码、次月四项成功与无权对照。`specs/004-automate-oa-performance/e2e/live-review.cjs`、`specs/004-automate-oa-performance/live-acceptance.md`

**检查点** SC-002 全量及 SC-003 的复算、保护与跨年部分通过。区分计算中、结果待核与更新失败。登记零分差在 US3 补齐。

## Phase 5: User Story 3 - 按职责维护七类绩效调整 (Priority: P1)

**目标** FR-011、FR-012、FR-013、FR-014、FR-015、FR-016、FR-017。按[调整职责契约](contracts/reviews.md)落实管理员与两类组长的可见范围和写入资格。技术支持、研发任务允许查改，研发规范、培训体系、客户满意度、人员管理、合理化建议允许增删改查。

**独立验收** 使用隔离已发布月表，关闭定时 OA。三种身份逐类完成 3 × (2 × 2 + 5 × 4) = 72 项。两位组长无需额外菜单、人员或原单授权即可核对本组组员，但不能取得额外整表、原单或附件。组员人员管理仅登记，新增、修改、删除和重算均不改变本人和组长成绩。

### 验收场景

- [X] T055 [P] [US3] 编写会话、context、状态、列表、人员、详情、历史、editor-context 及 changes 的正反契约，断言无权字段在响应中缺席，并覆盖原月表旁路、旧入口、历史链接和撤权。覆盖仍可看月表但失去调整权、仅目标范围收窄及失权与旧响应并发。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewAdjustmentScopeContractTest.java`
- [X] T056 [P] [US3] 编写两类扣分核定上下界、说明、恢复、无原扣或非法增删拒绝，以及组员登记及组长计分回归，覆盖新增、改次数、删除、重算、零次、数量边界、旧快照、同号异参、并发失败与实际分差。`prdmanage-backend/src/test/java/com/prdmanage/module/performance/ReviewManagementIntegrationTest.java`
- [X] T057 [P] [US3] 准备三身份七类型操作矩阵，包含两类最小权限组长、同类多组长、本人、跨组、无岗、转岗、撤权、无权原单和签批冻结样本。`specs/004-automate-oa-performance/e2e/adjustment-scope.sql`、`specs/004-automate-oa-performance/e2e/adjustment-matrix.csv`

### 身份、范围、计分和操作闭环

- [X] T058 [US3] 实现经办时在任身份与目标月初岗位组合的职责判定，管理员优先，保留普通人员原查看范围，按岗位及状态生成目标操作集。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentAccess.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessPolicy.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAssignmentMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_sheet.role_id](data-model.md#3-调整对象及计分模式)
- [X] T059 [US3] 在认证及调整 context 返回入口标记和新旧查看能力。仅对契约列明的调整路径、上下文及状态读开放职责检查，拒绝扩大其他月表、旧调整、原单及附件权限。将月度调整职责、目标范围及可见字段纳入权限标记。`prdmanage-backend/src/main/java/com/prdmanage/module/auth/AuthDtos.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/auth/AuthService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentTypes.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAccessStamp.java`
- [X] T060 [P] [US3] 将当前授权前置到人员、混合列表、总数、关键字、详情、删除定位、历史及已有导出的查询。按可见列搜索，隔离同号跨类型与多人同单。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentHistoryMapper.java`
- [X] T061 [P] [US3] 按月、员工、指标和稳定来源键保留自动项核定及恢复，校验可调对象和说明，禁止新增、删除自动项和改写任务事实，原扣变化后按规则限扣，退出计分仍可复核。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentDecision.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_adjustment_change.month](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.user_id](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.indicator](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.source_type](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.source_key](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.fixed_deduction](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.description](data-model.md#4-既有字段与接口投影)
- [X] T062 [P] [US3] 区分登记资格和计分资格，校验五类事件、核零替换、不可换人换月换类型和删除理由。对组员人员管理允许无计分行维护，保留组长计分。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentEvent.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewIndicatorRules.java`。按 [data-model.md](data-model.md) 实现 [t_review_event.sheet_id](data-model.md#3-调整对象及计分模式)、[t_review_event.event_key](data-model.md#3-调整对象及计分模式)、[t_review_event.indicator](data-model.md#4-既有字段与接口投影)、[t_review_event.kind](data-model.md#4-既有字段与接口投影)、[t_review_event.quantity](data-model.md#4-既有字段与接口投影)、[t_review_event.provider](data-model.md#4-既有字段与接口投影)、[t_review_event.evidence_ref](data-model.md#4-既有字段与接口投影)、[t_review_event.recognized_points](data-model.md#4-既有字段与接口投影)、[t_review_event.description](data-model.md#4-既有字段与接口投影)
- [X] T063 [P] [US3] 在登录、重新进入、跨月和资格变化时更新入口能力，联动菜单、路由和旧档案可见性。失权清空受限数据。联动授权标记与会话复核，成绩版号不变也要处理失权。`prdmanage-frontend/src/api/auth.ts`、`prdmanage-frontend/src/stores/session.ts`、`prdmanage-frontend/src/layouts/AppShell.vue`、`prdmanage-frontend/src/router/index.ts`
- [X] T064 [US3] 实现前后值快照及删除回执的计分方式，按历史岗位解释旧记录。组员登记不进入个人及整组计分，重算不影响其他分项。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentEvent.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentChangeMapper.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/MonthlyReviewScorer.java`。按 [data-model.md](data-model.md) 实现 [t_review_adjustment_change.event_key](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.before_value.scoringMode](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.after_value.scoringMode](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.before_value.signedPoints](data-model.md#4-既有字段与接口投影)、[t_review_adjustment_change.after_value.signedPoints](data-model.md#4-既有字段与接口投影)
- [X] T065 [US3] 在单笔命令与原月表事件写入路径复验当前职责、保护状态、类型和操作。按原请求号去重，同参重读前再授权，异参或过期拒绝，变更与发布同事务。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewEventService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewWriteGuard.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewRequestMapper.java`。按 [data-model.md](data-model.md) 实现 [t_review_write_request.actor_id](data-model.md#4-既有字段与接口投影)、[t_review_write_request.action](data-model.md#4-既有字段与接口投影)、[t_review_write_request.target_key](data-model.md#4-既有字段与接口投影)、[t_review_write_request.request_id](data-model.md#4-既有字段与接口投影)、[t_review_write_request.payload_digest](data-model.md#4-既有字段与接口投影)、[t_review_write_request.result_ref](data-model.md#4-既有字段与接口投影)
- [X] T066 [US3] 实现最小人工编辑上下文、人员动作和禁用原因，按身份投影必要依据与获准分差。裁剪历史前后值、绝对分、整月人数和来源正文，独立鉴权原单跳转。`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentController.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentQueryService.java`、`prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/ReviewAdjustmentTypes.java`
- [X] T067 [US3] 在前端接入 editor-context、scoringMode、操作集、受限字段和变更定位，区分未授权字段、空值和实际零分。`prdmanage-frontend/src/api/monthlyReview.ts`、`prdmanage-frontend/src/api/performanceAdjustment.ts`
- [X] T068 [P] [US3] 联动人员搜索、类型与操作，管理员可定位无岗人员，跨组与无权目标不可选，保留原筛选，限制旧档案与导出入口。`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue`、`prdmanage-frontend/src/views/performanceAdjustment/AdjustmentPersonSelect.vue`、`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentList.ts`
- [X] T069 [P] [US3] 两类自动项只提供核定和恢复。五类人工表单直接取最小编辑上下文，移除整张月表依赖，落实核零替换、删除确认与登记标记。`prdmanage-frontend/src/views/performanceAdjustment/ReviewManualForm.vue`、`prdmanage-frontend/src/views/performanceAdjustment/ReviewDeductionForm.vue`
- [X] T070 [P] [US3] 在详情、历史和分差面板仅渲染授权字段，对登记、删除与重算显示正确标签和差额，无原单权时不提供原单入口。`prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentDetail.vue`、`prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentHistory.vue`、`prdmanage-frontend/src/views/performanceAdjustment/ReviewAdjustmentImpact.vue`
- [X] T071 [P] [US3] 按稳定业务键、事项键或变更号重读保存结果，支持退出原筛选或删除后的回执，失权、切月和关闭清空定位，失败重试只读。权限变化时取消旧定位和在途请求，阻止迟到结果被显示。`prdmanage-frontend/src/views/performanceAdjustment/useAdjustmentChange.ts`
- [X] T072 [US3] 对齐月表事件表单与服务端职责，保持完整月表和整组操作原条件。同步更新在用脚本中菜单、原单可见性及人员管理预期。`prdmanage-frontend/src/views/performance/review/ReviewEventForm.vue`、`prdmanage-frontend/src/views/performance/review/ReviewEventFields.vue`、`specs/003-unify-performance-adjustments/e2e/adjustments-roles.cjs`、`specs/003-unify-performance-adjustments/e2e/adjustments-write.cjs`
- [ ] T073 [US3] 按 SC-004 在隔离环境执行 72 项权限矩阵与越权反例，补齐 SC-003 组员与组长分差、管理员维护组长 5→3→5 及 SC-005 两位组长独立查改和人工增改删证据。保持成绩版本不变撤权，复核前后台切换、跨页清理、延迟响应及直接提交拒绝。`specs/004-automate-oa-performance/e2e/adjustment-scope.cjs`、`specs/004-automate-oa-performance/scope-acceptance.md`

**检查点** SC-003 登记部分、SC-004 全矩阵及 SC-005 两位组长部分完成。检查本人、跨组、其他组长、撤权、过期和保护状态下的零泄露、零误写。

## Phase 6: Polish & Cross-Cutting Concerns · 联调、恢复与交付

**目标** 全部故事合并后复验正常入口、运行边界、回退能力与发布版本。先验证候选包，再按授权执行本地发布。

- [X] T074 [P] 按现状对照三份契约、模型、路由与权限矩阵，更新详细设计、操作和接口说明、版本与修订记录，记录旧客户端刷新及外部调用方同步改用 POST 的安排。`design/详细设计.md`、`specs/004-automate-oa-performance/quickstart.md`
- [X] T075 [P] 检查新增及修改列表的标题、名称、链接和文字按钮限宽换行，验证窄容器各行分页右对齐、弹窗切换与失权清理，记录脱敏截图索引。`specs/004-automate-oa-performance/e2e/layout.cjs`、`specs/004-automate-oa-performance/ui-acceptance.md`
- [X] T076 [P] 在隔离库联测慢 OA、研发改期、两人并发调整、月界切换及失败重启，核对自动与手工版本一致、无混版、无重复轮次或部分写入。记录重叠轮次各阶段耗时、失败合并和中断恢复后的计数，确认不会延长 SC-002 计时窗口。`specs/004-automate-oa-performance/e2e/concurrent-review.cjs`、`specs/004-automate-oa-performance/concurrency-acceptance.md`
- [X] T077 按部署基线递增并统一后端、前端、锁文件版本及 releaseInfo 时间和变更摘要，确认版本与旧包可区分。`prdmanage-backend/pom.xml`、`prdmanage-frontend/package.json`、`prdmanage-frontend/package-lock.json`
- [X] T078 按指南构建候选包，执行默认测试、三套专库、可推进时钟、前端构建和浏览器回归。检查 Surefire 实际执行与跳过项，按 SC-001～006 汇总计时、权限、真人及失败记录。`specs/004-automate-oa-performance/quickstart.md`、`specs/004-automate-oa-performance/acceptance.md`
- [X] T079 在隔离环境演练空库、V32 升级、重复迁移、备份恢复、关停与同窗切换。分别验证无增量恢复和有新增登记时封写对账，确认旧成绩与轮次不被重放。`specs/004-automate-oa-performance/recovery.md`
- [X] T080 按授权在本地执行 python3 deploy/publish-local.py，核对单活重启、实例、静态资源、登录页与工作区版本说明，验证三个模块及密码正常入口，记录实际可观察结果。`deploy/publish-local.py`、`specs/004-automate-oa-performance/acceptance.md`
- [X] T081 停用并核查本次测试进程和端口，只清理归属明确可丢弃的产物。核对 current、最近一个历史版本和必要备份，保留脱敏证据并按实际完成情况更新进度及修订记录。`specs/004-automate-oa-performance/acceptance.md`、`plan/plan-20261223-04-OA定时同步与当月实时考核.md`

## Dependencies & Execution Order

```text
T001–T003 → T004–T017 全系统 POST 验收 → T018–T019 后台基础
    → US1（T020–T035，首个业务增量）
    → US2（T036–T054，共用正式版本）
    → US3（T055–T073，调整授权与登记）
    → T074–T081 联合验收、恢复、发布及交付
```

- 以上为推荐合入顺序。US1 与 US2 在运行时相互独立，US2 可用合成来源提前准备。先统一 V33 和 V34 序号，T023 与 T039 共用设计文件，串行合入。已应用后的迁移不可重排。
- US3 的授权测试可基于隔离月表准备，正式合入需要 US2 的发布事务、刷新状态和版本防护。T059 延续 T006 的拦截器，T065 延续 T047 的写入保护，T067～T071 在 T043、T050～T053 的入口和状态基础上修改。避免同时改相同文件。 T059 在 T049 的标记计算上加入调整范围，T063、T071 消费 T050 的复核结果。
- 同一故事按验收用例、模型、服务、接口和联调交付。前端可按已定契约先接样本，最终以真实服务对账。使用独占数据库、端口、构建输出或真人账号的操作串行。阶段 6 汇总全部证据，不将未通过指标登记为完成。

## Parallel Opportunities · 各阶段并行示例

每行是独立的一批。下列任务号均含首尾，同一行不互相依赖。阶段 2 的场景编写与后续执行分离，其他阶段同理。

| 范围 | 完成前置 | 可并行任务 | 分工 |
| --- | --- | --- | --- |
| 准备 | 设计完成 | T001～T003 | 基线、路径矩阵、隔离检查 |
| 公共 | T001～T003 | T004～T005 | 注册映射和浏览器脚本 |
| 公共 | T006 | T007～T016 | 安全配置、客户端错误处理、七组业务迁移和在用脚本 |
| US1 | T019 | T020～T022 | 接口、调度、五类样本 |
| US1 | T023 | T024～T027 | 计划、轮次、子项和前端 API |
| US1 | T028 | T029～T031 | 工单适配、四类支持适配和配置页 |
| US2 | T019 及迁移号协调 | T036～T038 | 读写契约、并发与数据样本 |
| US2 | T039 | T040～T043 | 刷新状态、流水、办理月界和前端类型 |
| US2 | T050 | T051～T053 | 月表、反馈、调整清单 |
| US3 | T054 | T055～T057 | 授权契约、登记计分和矩阵 |
| US3 | T059 | T060～T063 | 范围 SQL、自动项、人工项和会话路由 |
| US3 | T067 | T068～T071 | 清单、表单、历史和保存回执 |
| 联调 | 三个故事合入 | T074～T076 | 文档、布局和并发脚本，执行时隔离环境 |

## Implementation Strategy

1. **先交付最小可验收范围**。完成 T001～T019，以密码修改和全部旧入口零写入作为公共检查点。再完成 T020～T035，形成仅含 US1 的首个业务增量，可在月考未开启时独立验收。
2. **逐步集成**。US2 先以固定来源验证实时正确性，US3 再验证用户职责和计分模式。接入真实调度链路时使用回环 OA 与专库，复核从批次提交到两页同版的全过程。
3. **分工与交付**。按表分配不重叠文件，合入前复核共享契约与修订记录。前端、后端和自有调用方同窗切换，不保留 PUT 兼容期。当前范围限本地工作区。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 按规格 1.0.3 建立 81 项任务，关联三项用户故事、全系统 POST、字段约束、依赖和验收。 |
| 1.0.1 | 2026-12-23 | 保持 T001～T081，补齐七项修正的实现、字段定位和回归任务，关联规格 1.0.4。 |
| 1.0.2 | 2026-12-24 | 登记四项实施进度，端到端验收依据实测单列。 |
| 1.0.3 | 2026-12-24 | 核对 1.28.0 本机发布、全部地址和联测结果。保留两项真人验收及隔离资源清理待办，详见 acceptance.md。 |
| 1.0.4 | 2026-12-24 | 收敛检查追加 T082～T090，保留原清单。 |
| 1.0.5 | 2026-12-24 | 完成 T081、T082～T088 和 T090，更新 [1.28.1 验收记录](acceptance.md)。SC-005 延期。 |
| 1.0.6 | 2026-12-24 | 第 8 阶段收敛检查追加 T091～T096。 |
| 1.0.7 | 2026-12-24 | 完成 T091～T096 修复和专项验证，详见 [1.28.2 验收记录](acceptance.md)。保留 SC-005 的延期安排。 |
| 1.0.8 | 2026-12-24 | 追加第 9 阶段的 4 项复核任务。 |
| 1.0.9 | 2026-12-24 | T097～T100 完成，详见 [1.28.3 验收记录](acceptance.md)。SC-005 仍按原安排延期。 |
| 1.0.10 | 2026-12-24 | 第十阶段追加 T101～T105。 |
| 1.0.11 | 2026-12-24 | 按第十阶段实测结果更新勾选，保留 SC-005 真人待办。 |
| 1.0.12 | 2026-12-24 | 第十一阶段追加 T106～T108。 |
| 1.0.13 | 2026-12-24 | 完成档案人员、历史得分复核及核算时序修复，保留真人验收。 |

## Phase 7: Convergence

**1.0.4 追加记录** 2026-12-24　 追加 T082～T090，记录五项高优先级缺口、三项补充工作和一项隔离材料清理待办。保留 T001～T081 原文及勾选状态。

- [X] T082 [HIGH] [F1] 让 `ReviewAccessStamp.java` 和 `ReviewAccessMapper.java` 的授权标记覆盖实际可见的原单及字段范围，不在响应中暴露原单集合。保持月表版号、权限代码和人员名单不变，仅撤销项目参与关系，验证 `reviewRefresh.ts` 下一次复核会清除旧清单、详情、历史、编辑内容和在途结果，重读后仅显示仍获授权的依据。 per FR-015、FR-016、T049、T050、T059 (partial)
- [X] T083 [HIGH] [F2] 核对 `ReviewEventService.java` 整组保存和 `ReviewAdjustmentEventContractTest.java` 旧格式兼容用例。防止省略 auditVersion 后无确认、无逐条原因地移除真实事项并将占位文本视作删除理由。保留历史记录可读和无删除请求兼容，涉及原契约变更时先确认处理口径。覆盖正常删除、缺原因、请求重放与失败无写入。 per FR-013、FR-019、T062、T065 (partial)
- [X] T084 [HIGH] [F3] 在 `MonthlyReviewService.java` 的手工核算发布前复核当月候选的上海业务日及截止日。用可控时钟覆盖日内正常、跨午夜和跨年，验证旧候选冲突回滚、无错误成功状态，重新核算使用最新截止日，已结束月份仍可按原规则核算。 per FR-005、FR-007、T045、T047 (partial)
- [X] T085 [HIGH] [F4] 将 `reviewRefresh.ts` 的同月同版最新状态传递至 `MonthlyReviewSheet.vue` 和 `ReviewEvidenceDrawer.vue`。保留分数所属版本和截止时间，展示失败或受保护原因及上次成功时间，历史依据无 live 时显示 cutoffDate。验证打开抽屉后版号不变的运行、失败、受阻和恢复，避免跨版混显。 per FR-008、US2/AC5、T050～T053 (partial)
- [X] T086 [HIGH] [F5] 在 `e2e/adjustment-scope.cjs` 和 `scope-acceptance.md` 补齐两类最小权限组长的正反对照。使用存在的组员原单和附件，验证可核定但不能直接查看原单或下载附件，覆盖 BSCM04 工单原入口。对已有导出核对权限和范围，以有原业务权限的账号验证样本可用，记录拒绝结果与无越权披露证据。 per FR-015、FR-016、US3/AC7、SC-004、T073 (partial)
- [X] T087 [MEDIUM] [F6] 在 `OaScheduleService.java`、`OaScheduleItemMapper.java` 和 `OaSchedulePanel.vue` 提供不依赖轮次明细的五类最近完整成功时间。以尚无定时轮次的配置验证无成功提示、手动空批成功、后续失败或跳过不覆盖、各类互不串用，并保持本轮结束时间独立显示。 per FR-004、SC-001、T031、T035 (partial)
- [X] T088 [MEDIUM] [F7] 在 `e2e/live-review.cjs` 和 `live-acceptance.md` 补验同一 OA 任务原扣 1 分、核定 0.5 分，重新同步后原扣依次为 1.5 分和 0 分。核对实扣依次为 0.5 分和 0 分、核定及变更依据可追溯、技术支持奖励重算，记录两入口同版结果。 per US2/AC3、FR-007、FR-012、T054 (partial)
- [ ] T089 [MEDIUM] [F8] 按已确认的延期安排保留真人验收，待参与者到位后在隔离样本中由 1 名 OA 配置员独立判读五类结果，支持组长、研发组长各自独立核定一次扣分并完成人工事项增改删，按原筛选复核员工、依据和分差。将结果分别登记至 `oa-acceptance.md` 和 `scope-acceptance.md`，与原任务共用证据，不以自动化代替。 per SC-005、T035、T073 (missing)
- [X] T090 [LOW] [F9] 按 `acceptance.md` 核对 `.local/plan004` 和 `.local/f004` 剩余材料，先单独归档并校验必要脱敏证据，再逐项记录归属、保留或清理决定。仅在获准范围内处理已确认可弃的产物，保留未归档材料、有效版本及回退备份，不重试被拒绝的批量递归删除。同步登记 T081 状态。 per T081 (partial)

## Phase 8: Convergence

**1.0.6 追加记录** 2026-12-24　追加授权复核、草稿保护、列表状态、提交结果提示和核算恢复共 6 项。SC-005 真人验收继续按 T035、T073、T089 延期登记。

- [X] T091 [HIGH] [F1] 在 `ReviewAccessStamp.java`、`ReviewAccessMapper.java` 中覆盖仅有月表查看权时 `ReviewEvidenceService.java` 实际允许查看的原单和字段，保持响应不暴露原单集合。在 `ReviewAdjustmentScopeContractTest.java` 和页面联测中保持人员、权限代码、成绩版号不变，撤销无调整权读者的项目参与关系，验证下次复核清除已打开的受限依据、作废在途响应，重读不再显示失权字段。 per FR-016、T049、T050、T082 (partial)
- [X] T092 [HIGH] [F2] 区分 `ReviewAccessMapper.java`、`ReviewAccessStamp.java` 的授权变化与普通数据更新。在部分原单可见的场景中，保持既有数据授权不变，新增另一任务并发布成绩，验证 `reviewRefresh.ts`、`useAdjustmentList.ts` 保留筛选和编辑草稿、提示版本变化并阻止过期提交。在 `e2e/adjustment-disclosure.cjs` 补验真实授权标记，撤权与发布同时发生时优先清空受限内容。 per plan §3、FR-016、FR-017、T050、T053、T082 (partial)
- [X] T093 [HIGH] [F3] 在 `useAdjustmentList.ts`、`PerformanceAdjustmentList.vue` 和会话复核逻辑中覆盖已打开的启用前历史调整清单。验证同月不重新导航时撤销历史权限或缩小人员范围，页面在复核后清空旧结果、详情和筛选中的受限人员，丢弃迟到响应，同步更新入口并仅加载仍有权查看的历史记录。保持旧档案只读。 per FR-016、T050、T063 (partial)
- [X] T094 [HIGH] [F4] 在 `MonthlyReviewView.vue`、`useAdjustmentList.ts` 和 `PerformanceAdjustmentList.vue` 按服务端当前月、展示月份、数据修订号和月表版号匹配状态。编辑或确认期间保留旧列表时单列最新进度，显示原版截至时间并提示待刷新。补验状态先到、列表先到和跨月情形，防止旧成绩标为最新或新版套用旧状态。 per FR-008、T051、T053、T085 (partial)
- [X] T095 [HIGH] [F5] 扩展 `prdmanage-frontend/src/utils/http.ts` 和 `e2e/post-only.cjs`，覆盖 POST、PATCH、DELETE 收到网关超时空响应或 HTML、成功响应缺少有效业务结果等无法判断写入结果的情形。通过正常表单验证提示先核对实际结果且请求只发送一次，保留明确业务错误和权限提示，验证查询及文件下载不受影响。 per FR-020、T005、T008 (partial)
- [X] T096 [MEDIUM] [F6] 在 `ReviewRefreshMapper.java` 领取核算时原子记录本次截至日期、规则版本和原成绩版本，供 `ReviewRefreshService.java` 恢复中断流水使用。如需改表，新增版本化迁移并同步对象模型和数据库设计。用 `ReviewRefreshIntegrationTest.java` 验证月中首次核算中断、前一天成功后次日中断及重复恢复，核对流水上下文准确且同一中断只记一次。 per plan §3、T040、T041、T076 (partial)

## Phase 9: Convergence

本阶段覆盖新版原单权限、历史详情、JSON 超时和月表状态。SC-005 延期安排沿用 T035、T073、T089。

- [X] T097 [HIGH] [F1] 让 `reviewRefresh.ts`、`MonthlyReviewView.vue` 和 `useAdjustmentList.ts` 对实际展示的版本建立授权基线，必要时同步调整 `ReviewAccessStamp.java` 和查询投影。覆盖先读第 5 版状态、再展示第 6 版新增原单、随后撤销该原单项目参与权的场景。即使第 5 版原单范围未变，也要在下次复核清除失权字段、详情和在途结果。用真实标记在两个入口验证，同时保留单纯新增任务时的草稿和过期提交保护。 per FR-016、T049、T050、T091、T092 (partial)
- [X] T098 [HIGH] [F2] 在 `PerformanceAdjustmentDetail.vue` 的独立历史详情路由复用档案权限复核，覆盖页面持续打开及恢复前台。验证启用前记录从清单或直接链接打开后，同月缩小人员范围、撤销关联业务权限或失去档案资格时，清除受限详情、附属抽屉和旧请求结果，更新入口并只重读仍有权查看的内容。保持历史只读，补充 `e2e/adjustment-disclosure.cjs` 路由测试。 per FR-016、T063、T071、T093 (partial)
- [X] T099 [HIGH] [F3] 修正 `prdmanage-frontend/src/utils/http.ts` 对 JSON 超时响应的判断。网关返回 HTTP 408 或 504 且正文仅有数字 code 和 message 时，不能直接认定业务已失败。写请求须提示先核对实际结果且不自动重发。用 `e2e/http-result.cjs` 覆盖 POST、PATCH、DELETE 两种状态，在 `e2e/post-only.cjs` 核对表单提示，保留明确的业务拒绝、权限错误和查询下载行为。 per FR-020、SC-006、T008、T095 (partial)
- [X] T100 [MEDIUM] [F4] 让 `MonthlyReviewSheet.vue` 和 `ReviewEvidenceDrawer.vue` 与 `reviewRefresh.ts` 的列表状态判断一致。轮询停在第 75 版、列表和个人月表已经取得第 76 版时，不把第 76 版误标为旧版。补验同版、轮询先到新版、仅 periodVersion 变化和跨月，确保截至日期、成功时间、失败原因及待刷新提示与对应结果一致。 per FR-008、T051、T085、T094 (partial)

## Phase 10: Convergence

**1.0.10 追加记录** 2026-12-24　复核 1.28.3，追加 T101～T105。保留此前全部任务和勾选状态。SC-005 仍由 T035、T073、T089 共用真人验收记录。

- [X] T101 [HIGH] [F1] 在 `prdmanage-frontend/src/views/performance/PerformanceView.vue` 和 `MonthlyAdjustmentDrawer.vue` 补齐启用前历史考核的调整查看复核。当前抽屉仅在挂载时取数，单笔还会自动打开详情。按历史考核人员范围、档案资格及关联业务可读性复核，范围收窄或无法确认时先清除受限汇总、列表、详情和附件预览，作废迟到响应，再按现有权限重读。用 `e2e/adjustment-disclosure.cjs` 从历史考核的工单与研发任务两处打开，覆盖单笔、多笔、持续停留和恢复前台，保持档案只读。 per FR-016、T050、T093、T098 (partial)
- [X] T102 [HIGH] [F2] 修正 `reviewRefresh.ts` 的 publicationMessage 在同月、同 revision 和同 periodVersion 时总取轮询值的行为。将列表、`MonthlyReviewSheet.vue` 和 `ReviewEvidenceDrawer.vue` 已收到的更新状态与轮询按可判定的时序核对，必要时补充服务端状态顺序信息。验证第 76 版 12:00:00 已成功、12:00:08 更新失败、12:01:00 恢复时，早到或迟到的旧状态均不能覆盖较新结果。覆盖同版运行中、受保护、失败原因、最近成功时间和两入口重读，保留原跨版、跨月和编辑保护。 per FR-008、US2/AC5、T051、T085、T100 (partial)
- [X] T103 [HIGH] [F3] 完善 `prdmanage-frontend/src/utils/http.ts` 对结果不明的网关响应的判断。HTTP 502、503 只含数字 code 和 message 时，目前直接显示网关消息。对无法确认写入结果的 5xx 提示先核对实际结果，保留服务端明确返回的业务错误、权限错误及查询下载行为。在 `e2e/http-result.cjs` 对 POST、PATCH、DELETE 逐项验证简单 JSON 与明确业务拒绝，并在 `e2e/post-only.cjs` 验证表单提示且只发送一次，保留 408、504 回归。 per FR-020、全系统提交场景 3、T008、T095、T099 (partial)
- [X] T104 [MEDIUM] [F4] 联动 `AppShell.vue`、`stores/session.ts`、`MonthlyReviewView.vue` 与路由的资格刷新。同一上海业务月内，停留在月度考核或其他工作区页面时，现有 verifyEntry 只因跨月刷新，月考授权标记变化也仅重载列表。验证仅凭组长职责获得入口的账号在资格撤销及恢复后，无需先点击旧菜单、重新登录或等待跨月即可同步入口，恢复前台也复核。保留独立档案查看权，避免旧会话请求恢复失效入口。 per FR-015、FR-016、计划第 4 节、T063 (partial)
- [X] T105 [MEDIUM] [F5] 在 `OaScheduleBrowserTest.java` 和 `e2e/oa-schedule.cjs` 增加启用实际 OA 后台调度线程的隔离场景。现有双日测试关闭调度开关并直接调用 job.tick()，未覆盖配置员退出登录后自动触发。用可推进时钟和回环 OA，保存后退出登录，连续两个上海业务日推进至设定分钟，等待后台自行领取，重新登录核对每日仅一轮、五类请求日期及执行记录，关闭计划后到点无新轮次。保留原手动重复领取测试，更新 `oa-acceptance.md`，不调用真实 OA。 per US1 独立验收、SC-001、计划第 2 节、T018、T019、T035 (partial)

## Phase 11: Convergence

**1.0.12 追加记录** 2026-12-24　复核 1.28.4，新增 T106～T108。原任务及状态保留。SC-005 真人验收仍由 T035、T073、T089 共用记录。

- [X] T106 [CRITICAL] [F1] 统一启用前历史调整清单的人员选项与档案授权范围。`prdmanage-frontend/src/views/performanceAdjustment/PerformanceAdjustmentList.vue` 的历史筛选使用通用 `PersonSelect.vue`，搜索和编号回显走 `/api/users/options`，`UserMapper.options/optionById` 未使用调整人员范围。为此入口提供服务端受限查询，复用 `PerformanceAdjustmentService.scope` 的当前与归档权限交集，覆盖所选月份、姓名或工号搜索、按编号查找、总数与分页。禁止用通用人员缓存回填无权选项，范围变化时清除旧值并作废在途查询。用受限账号验证范围内、范围外、撤权及直接请求，保留独立档案权、月度职责入口及其他模块通用人员目录的行为。 per Constitution III、FR-016、T060、T068、T093 (contradicts)
- [X] T107 [HIGH] [F2] 在 `prdmanage-frontend/src/views/performance/PerformanceView.vue`、`ScoreDetailDrawer.vue` 和 `TaskScoreDetailDrawer.vue` 复核从历史考核得分及最终得分打开的调整内容。两个得分抽屉只在挂载时读取，仍能保留调整说明、调整人和关联业务。复用历史调整复核机制，覆盖可见期间和恢复前台。考核人员、档案资格或原单可读性收窄或无法确认时，先清除受限数据和链接，取消旧请求，再按当前授权重读。保留仍可看的只读成绩。扩展 `e2e/adjustment-disclosure.cjs`，分别验证工单和研发任务得分入口、部分收窄、完全撤权、复核失败和迟到响应。 per FR-016、T050、T093、T101 (partial)
- [X] T108 [HIGH] [F3] 修复 `prdmanage-frontend/src/views/performance/review/reviewRefresh.ts` 在轮询落后于已展示版本时丢失页面间最新状态的问题。当前 observePublication 仅当轮询同版才更新 status，publicationMessage 遇到旧版轮询时各自显示本地状态。让 `MonthlyReviewView.vue`、`MonthlyReviewSheet.vue` 和 `ReviewEvidenceDrawer.vue` 立即共用同一查询月、serverMonth、revision 和 periodVersion 内最新一次尝试的状态，保持授权基线独立。用 `e2e/adjustment-disclosure.cjs` 固定轮询第 75 版，依次返回第 76 版列表尝试 20 成功、个人月表尝试 21 失败、依据尝试 22 受保护。在下一次轮询前核对三处均显示受保护及最近成功时间，迟到的尝试 21 不能覆盖。补验恢复、跨月、撤权、编辑保护及调整清单回归。 per FR-008、US2/AC5、T051、T085、T100、T102 (partial)
