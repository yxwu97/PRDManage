# 006 技术调研与决策

**版本** 1.0.1　**日期** 2026-12-29　[计划](plan.md) · [规格](spec.md)

基线为工作区 1.29.1、Flyway V36。按规格 1.0.5 核对源码和已有验证脚本，未访问真实 OA。下文路径以 `prdmanage-backend/src/main/java/com/prdmanage/module/`、`prdmanage-frontend/src/` 为起点。字段证据见[需求记录](../../prompt/prompt-20261229-01-技术支持预计完成日期与研发项目重开.md)。

## 1. 预计日期在哪一层判定

- **决定**　手动及定时统一经 presales/OaPresalesBatch 分组，新增两个白名单字段和共享的日期判定。OaPresalesMerge、OaPresalesSyncApplier 和 OaPresalesSourceMapper 在单据事务中共用判定结果，传给 performance/review/ReviewOaFactMapper。仅两类预计日期取消人工优先。沿用现有 Java 日期类型、上海业务日和原始行，不引入新解析库。 非法或冲突日期保留异常标识，沿用未清空的可信日期，否则按来源冲突处理。
- **依据**　现有 SER01 的 FIELDS 与 SER02_FIELDS 都丢弃 YUJWCRQ。缺键和显式空值在原摘要中可能相同。SER01 跳过 applyExtras，常规 Field.sync 会保留人工差异，frozen 分支沿用旧预计日。四处都需覆盖，连同仅日期变更、重复及终态验证。来源、业务、月考证据任何一处失败都要回滚该单。
- **备选**　只改详情不能修正导出或核算。要求完成日与预计日语义不同。ReviewOaBackfillService.restoreMissing 只补缺失观察，可用快照没有该字段时需重新同步，不能根据旧计划日还原。

## 2. 如何识别可信旧值并保护历史

- **决定**　迁移仅隔离有来源的两类单据上的旧业务日期，明确保留原值。为月考事实增加日期来源状态，旧记录默认未知。新事实摘要纳入该状态、有效日期及异常。按首次运行新版的上海业务月记录切换点，保留原规则 1、2 的行为差异，分别扩展为 1E、2E。详见[模型](data-model.md)。 无来源手工单旧日保留物理值，读模型屏蔽并限制写入。ReviewSheetMapper 的保护指纹包含规则编号，升级前预检，最终锁内复核。
- **依据**　V15 及历史人工操作留下的业务值不能证明来自 OA。ReviewOaEvidence 以 SHENQRQ 加七天写 plan_on，ReviewOaFactMapper 按摘要复用事实，即使新旧日历值相同也必须识别新来源。ReviewPeriodService、ReviewRefreshService、ReviewQueryService、ReviewRevisionMapper 和月表页面存在针对规则 1 或 2 的判断。切换必须进入刷新比较，同时保留原有完整性、人工事项默认计分和签批保护。
- **备选**　直接改旧事实会改变历史证据。复用最早月考启用月会追溯历史。统一升级为原规则 2 会顺带改变规则 1 的其他分项。

## 3. 如何处理仅缺日期的任务

- **决定**　ReviewTaskSelection 先验证节点、归属、完成证据及月份。合格空日任务保留 INCLUDED 和原因，计量与判断延期分开。MonthlyReviewScorer 按有效单量给单量奖，按可判定任务的实扣判断无逾期奖。保留原按人核定、组内去重、扣分下限和发布事务。 由 ReviewAdjustmentChangeMapper.decisions 查询同月同人同指标同来源最近决定。日期清空期间不关联核定，再次逾期沿用最近有效决定并以新原扣为上限，尊重 RESTORE。
- **依据**　旧 classify 会在缺计划日时排除整单。旧 adjustedTasks 仅凭总数大于零且实扣为零就奖励，全部为空时多奖 5 分。ReviewAdjustmentQueryMapper 仅列正延期条目。变更日期后必须检查原核定能否继续生效。
- **备选**　替换为截止日会虚构按期证据。独立更新调整表会产生与月表不同版的分数。

## 4. 如何保证查看与批量操作一致

- **决定**　沿用 ModulePermissionInterceptor 与 ObjectAccessService，在事务锁内依据真实来源拒绝人工写。列表批量投影 hasOaSource。预览、计数、全选先排除来源单，指定 ID 仍需复查。项目删除或合并若必须改写 OA 关联，整体拒绝，提示先核对来源。
- **依据**　原工单和运维为同一 t_issue。旧四类支持记录可能是手工创建。IssueMapper、PresalesMapper、IssueHistoricalDateMapper 的历史候选和指定行锁定是不同路径。RdProjectMapper.unlinkIssues/unlinkPresales、IntegrationProjectMergeMapper.moveRows/moveSourceProjects 会间接修改关联。
- **备选**　仅隐藏按钮可被旧表单绕过。以流程名判定会误伤旧手工记录。过滤后继续删项目可能造成引用丢失或约束失败。独立评论若不改变单据或其关联，维持现行规则。

## 5. 如何复用运维同步

- **决定**　SupportWorkspace 已嵌入 IssueList operations，单独开放工单模式的 OaSyncDialog 同步与最新结果，复用同一任务及互斥。BSCM04 的 get/latest 只取快照。终态落库失败由完成回调和后台恢复重试，未完成恢复前不重复启动。
- **依据**　issue/OaSyncRunService.get/latest 目前会调用 flushFinished，可能写批次及覆盖记录。OaIssueLifecycle 按归档证据判断关闭。查看和执行必须分离。
- **备选**　复制同步处理或将 BSCM04 送入售前批次均会分裂结果。历史状态更新按最终选项 A 移除，保留历史痕迹。

## 6. 如何重开研发项目

- **决定**　只放宽 RdProjectService.update 对 CLOSED 的资料编辑限制。沿用 ProjectTransition，增加 REOPEN 动作。在 RdProjectLocks.acquire 已锁定的祖先链检查归档和上级状态，调用 RdProjectMapper.status，原完成日期记入 OperationAudit.changeSummary。
- **依据**　全局 requireUsable 还保护移动、任务和成员。现有 RESUME 只处理 ON_HOLD，直接沿用还会保留 actual_end_date。ProjectList、ProjectDetail、ProjectForm、ProjectActions 分别限制入口。
- **备选**　放开通用锁校验会允许完成期维护任务。以 RESTORE 代替重开会破坏归档边界。新增项目副本会丢失历史归属。

以上决策覆盖本阶段的技术问题。既有 Spring 事务、JdbcClient、Vue、Flyway 和测试工具可满足需求，无新增平台依赖。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 核对五类来源、月考证据、权限、同步及研发项目状态实现和替代方案。 |
| 1.0.1 | 2026-12-29 | 归档已确认的日期和核定决策，补充签批预检依据。 |
