# 功能 006 旧场景回归与独立开关记录

**版本** 1.0.0　**日期** 2026-12-29

## 证据范围

T096 以 1.30.0 的 [T086 记录](../acceptance.md) 和 `.local/plan004/006/` 留存日志为基线。下文将该目录记为 A，本轮独立复测日志 `.local/plan004/reg006/` 记为 B。原发布默认套件 A/publish.log 共 708 项，实际通过 384，按条件跳过 324。专项、分阶段和默认套件存在交集，不能累计为一轮通过数。未留存首轮完整日志的项目标明原验收记录，只有末次小范围日志的项目不据此推断整包结果。

## 旧场景与断言

| 原行为或回归风险 | 对应现有测试与预期 | 执行证据 |
| --- | --- | --- |
| 四类支持可手工新建，未填流程或伪造来源可绕过限制 | `SupportScopeIntegrationTest.enforcesWorkflowAcrossPagingExportsAndAtomicBatch` 检查创建拒绝、跨类型查询与导出范围、混合提交原子性。预置无来源旧单继续允许有权维护 | 默认跳过。见下方售前专库及 [只读矩阵](readonly-results.md) |
| 同步单原可人工改值、确认来源、改客户 | `PresalesOaSyncIntegrationTest.preservesPriorManualValuesOnReplayAndRejectsNewChangesAndAcknowledgement` 保留历史值，拒绝新提交与来源确认，校验来源快照。工单 `OaSyncRunIntegrationTest.sourceUsesIssueVisibilityAndCustomerCorrectionVersion` 验证可见范围与客户写保护 | 默认跳过。售前与工单专库另跑，浏览器以管理员和原维护人各验五类 |
| 流程切换、批量写和附件编辑可改 OA 单 | `everyOaWorkflowRejectsTransitionsMixedBatchesAndAttachmentEdits` 拒绝各入口。`managesManualSupportImagesAttachmentsCollaborationAndExports` 保留手工单图文、附件和导出正例 | 售前专库。[只读矩阵](readonly-results.md) 30 组人工增改删零成功，非开放路由为 404 或 405，有路由但来源受保护为 409 |
| 售前、售后旧人工日期、申请日加七天仍被采用 | `legacyDatesRemainPhysicalOnlyAndCannotBeSetOrCleared`、`legacySourceShowsUnverifiedBasisUntilTheFirstRefresh`、`PresalesExpectedDateAndHistoricalStatusTest.manualExpectedDateRemainsSupportedOnlyForLegacyTaskAndConstructionRecords` 验证旧日期隔离和其他类型正例。月考空日期无逾期扣分，有值按来源重新计算 | 售前专库，A/publish.log 历史支持 7/7。[月考回环](review-results.md) 含旧单、空值、改期和恢复。驾驶舱 A/cockpit-green.log 6/6，工单 A/cockpit-issue-green.log 14/14 |
| 首次同步、定时、同号、清空与重放仍需成功，失败不能覆盖可信日期，终态审计失败后无需轮询即可重试 | `scheduledImportUsesServiceDatesOnFirstArrival`、`alternatingServiceDatesKeepDifferentDaysForTheSameNumber`、`replaysBothServiceDatesIncludingClearsInvalidValuesAndOldForms`、`failedBatchCannotChangeTheTrustedDateOrItsNextBaseline`、`terminalAuditFailureRetriesWithoutPollingOrDoublePromotion` | 售前专库。T028 Edge 批次 12–31，重复同步版本不变，补采 `ReviewOaBackfillIntegrationTest` 26/26 |
| 历史关闭原本可写入 OA 支持单，预览后来源可能变化 | `historicalStatusExcludesOaAndRespectsOlderClosureOnDateChanges`、`rechecksSourceAfterLockingOldSelectedAndAllPreviews` 重验选中和全量，旧关闭保留。`closesAllFourRowsUsingArchivePriorityAndCompatibleAudit` 验普通记录 | 售前专库及 A/publish.log 历史支持 7/7，[运维与历史](operations-results.md) |
| 运维和原工单双向人工编辑，重复触发同步或读取结果导致写入 | `OaSyncRunIntegrationTest.operationsUsesOriginalWorkOrderOnlyAndRejectsMixedUpdates`、`terminalPersistenceRetriesWithoutAnyResultReadAndKeepsTheSlot` 检查同主键、原工单与运维编辑均拒绝、同步后共同变化、旧终态重试。普通工单 `manuallyWritesAndClearsWorkOrderFieldsAndSolutionImages` 保留 | 工单专库及 [运维与历史](operations-results.md) 跨入口复用同批次，GET 不另起同步。浏览器同步两轮共新增五单，未重复创建 |
| 工单负责人、产品关联和生命周期原来由接口手改后再同步 | `manuallyAssignedOwnersStayConfirmedOnLaterImports`、`keepsProductPendingUntilAnEffectiveManualLinkExists` 通过隔离种子重建旧分派或旧绑定，验证后续冲突与待认领。新指派、产品修改必须拒绝 | 工单专库，结合 `IssueObjectLinksTest` 3/3 和 [只读矩阵](readonly-results.md) 核对原记录未变 |
| 旧版运维预计日、人工结案或回放可能覆盖历史 | `upgradesV3ExpectedDateOnceAndPreservesLaterManualOrFrozenValues`、`skipsExpectedDateWithoutEngineerAndFillsOnlyEligibleDatesAfterOaAssignment`、`protectsManualLifecycleDuringOlderLocalReplayAndMatchingV4LiveUpgrade` 先拒绝手改，再以旧样本验证既有日期、手工状态保留和映射升级 | 工单专库。运维日期逻辑与售前、售后新规则分开验收 |
| 旧绩效向导曾展示手工预计日并误计逾期 | `PerformanceAdjustmentIntegrationTest.pagesRelatedCandidatesAndDisplaysBothAdjustmentScopes` 对比 10 个有来源样本与 1 个无来源样本，检查向导、清单及原工单和项目正例 | 本轮 T090 首测逾期池 11，修复后为 10，与向导服务测试合计 26/26，详见 [验收记录](../acceptance.md) |
| 历史工单关闭和补日期可能误写 OA 记录 | `rejectsHistoricalCloseAndPreservesPreviouslyClosedOaFields`、`rejectsOaDateBackfillAndRetainsFlagsFromOldVersions`、`oldSelectionsCannotCloseAnIssueImportedAfterPreview`，保留普通工单归档优先级与日期回退 | 工单专库，A/publish.log 历史状态 9/9、日期 15/15、对象关联 3/3 |
| 项目级联、合并、对象关联可间接改写 OA | `RdCascadeDeleteTest.oaLinksStopTheEntireProjectDeletionBeforeUnlinkingAnything` 和 `OaMergeGuardTest.locksAndChecksSourceProjectsBeforeAnyMoveEvenForAnAdmin` 在写前阻断，普通引用相应解除 | A/publish.log 6/6 和 1/1，A/extra-merge/test.log 3/3。A/presales/test.log 的 25 项为日期、对象关联、删除与合并子集 |
| 关闭项目原先一律禁改，重开可能影响归档、编号及级联 | `RdProjectReopenTest` 覆盖完成态原位编辑、重开审计、归档与父级限制、过期版本及无权拒绝、再次关闭须满足完整条件 | A/rd-green.log 和 A/publish.log 均为该类 4/4，A/iso-rd_history/test.log 5/5，原件导入另列 |

工单组合上轮共 121 项，14 项驾驶舱单独通过，另 4 项初测失败在 A/oa/test.log 重跑 4/4。T055 留存工单 12/12、支持 9/9。上述工单整包覆盖引用 T055、T072 与 T086，并非本轮复跑整个工单专库。

本轮售前整包 `.local/plan004/fix006/presales/test.log` 核对 36/36 无跳过，含 `PresalesOaSyncIntegrationTest` 17、`SupportScopeIntegrationTest` 1、日期与历史 7、解析 6、筛选 5。该小计对应本轮测试类清单，不能与上轮 67 项组合直接比较。

## 绩效专库默认跳过的 13 项

A/performance/test.log 启用 `PRD_PERFORMANCE_IT` 后共 381 项，其中 368 项通过，剩余 13 项分属下列 6 个类。此次在 B 复制源树，以独立 Maven 目录离线执行 `mvn -o -B -ntp -Dtest=<类名> test`。使用 JDK 21、MySQL 8.0.44、Redis、V37。基准库 23987/26987，浏览器样本库 23988/26988，服务 28088，Edge 从 25188 使用本地 1.30.0 构建。仅在测试副本调整固定端口及相关校验，外部 OA 使用回环替身，未接入工作区运行库。

| 类名 | 专用开关 | 原跳过数 | 本轮实测与 B 下的日志 |
| --- | --- | --- | --- |
| ReviewBenchmarkIntegrationTest | PRD_PERFORMANCE_IT、PRD_REVIEW_BENCHMARK | 2 | 2/2。基准对比及混合调整查询、保存，无 OA 调用。bench.log |
| ReviewAdjustmentClockTest | PRD_ADJUSTMENT_CLOCK_IT | 1 | 1/1。上海跨年重置为 2027-01，分页筛选、旧响应不覆盖新月、历史只读和窄屏分页通过。adjclock3.log |
| ReviewAdjustmentConcurrencyTest | PRD_ADJUSTMENT_RACE_IT | 7 | 7/7。重复请求、核算与反馈竞争、来源变更、回滚、重试权限、按人签批保护、冻结互斥均通过。adjrace2.log |
| ReviewConcurrentScheduleTest | PRD_LIVE_RACE_IT | 1 | 1/1。运维回环等待时两个写入分别 200/409，十二月第 3 版、一月第 1 版，OA 仅触发一次，5.31 秒。concurrent.log |
| ReviewLiveClockTest | PRD_LIVE_CLOCK_IT，PRD_LIVE_FIRST=reviews | 1 | 1/1。首发、调整、OA、研发、跨日可见依次 20882、9395、20199、19712、19704 毫秒。跨年后十二月有权签批 200，一月 409，无权均 403，迟到回放保留已签结果。live.log |
| ReviewRoleClockIntegrationTest | PRD_ROLE_CLOCK_IT、PRD_REVIEW_REFRESH_ENABLED | 1 | 16/16，含启用、跨月、首次分配、转组、升降组长、移除、批量和交叠写入各两种页面状态。roleall.log |

以 002 和 003 合成数据启用 2026-11，经备份还原校验后运行。003 首次跨年测试等待已替换的“当月尚未生成月表”，改用现行“等待首版成绩”后，窄屏检查又因组长和组员同号匹配两行失败。仅对 B 的 `adjustments-list.cjs` 同步文案并限定当前组员，保留日期、总数、版本与布局断言。并发首轮因 993006 未配当月角色，整月为 PENDING，未进入七项测试。恢复初始样本后给该虚拟员工补配当月角色，重新经月度服务生成 READY 版再跑。上述失败留存在 adjclock.log、adjclock2.log、adjrace.log，原仓库 003 脚本未改。

004 每组还原新增 170 笔来源事实的独立快照。005 在同一初始快照上执行 monthly-roles.sql，独立设置预计日规则从 2027-02 生效，使 2026-12 旧用例按原规则验证 170 笔逾期。角色时钟回归只说明旧规则行为，当前新规则 2E 的日期与扣分结果见 [月考回环](review-results.md)。

**性能提示**　基准中月表 10 条分页 P95 为 61.930 毫秒，旧研发列表 27.889 毫秒，超过 120% 的观察阈值。20 条和详情未触发。混合清单样本 11966 项，10 条查询 5.456 秒，保存 18.374 秒。计时来自本机隔离测试，阈值提示不使测试失败，不能由用例通过推断性能无回退。

**角色参数记录**　005 的单个默认跳过类在开关开启后展开成 16 组。每组覆盖 169 人、至少 170 项有效输入，已打开或稍后打开页面，成绩可见耗时 2073–10692 毫秒。原始计时见 B/.local/plan004/005/timing.csv。本表六个类共实际执行 28 项，全部通过。另以 `PRD_ROLE_CASE=boundary` 运行 1/1，跨到一月后十二月的角色变更仍待核，支持、研发两处职责范围均符合预期，见 B/boundary.log。

专项结束后复核 23987、23988、26987、26988、25188、28088、28987 均无监听。已清理 B 中的专库、临时凭据、脚本与编译副本，留存测试日志与计时记录。

## 原始研发导入仍受阻

2026-12-29 复核 `data/研发项目/研发项目.xlsx`、同目录 `研发项目-FILE` 均不存在，当前用户下载目录未找到同名资料。A/iso-rd_import/original.log 共 5 项，1 通过、2 失败、2 错误。A/iso-rd_import/test.log 使用同表头合成数据重跑限制与混传、只读项目与错误导出、管理员权限、历史文件复制及回滚 4/4，仅代表这四条路径。

`RdProjectImportIntegrationTest.importsSampleWithStableAttachmentIdentitiesAndOriginals` 未验证。取得经授权的原工作簿与原附件后，在专库重新运行整个测试类，核对 32 页 616 行、32 个项目、64 个包、6 个缩略文档升级后共 12 个文档及 18 个版本，重复导入不重复创建并能下载原件。合成样本未计为该用例通过。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 记录 T096 旧行为与断言、专库和独立时钟并发实测、基准提示及原件缺失。 |
