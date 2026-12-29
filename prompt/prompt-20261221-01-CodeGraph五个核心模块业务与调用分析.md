# PRDManage 五个核心模块的业务流程与调用分析

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-21 | 基于 main 分支 e479312、前后端 1.25.1 及迁移至 V22 的源码，记录五个模块的调用关系、表单模拟结果与回归建议。 |

## 1. 先看结论

**两个可选关联字段阻断了独立授权角色的正常录入。** 有任务创建权限、能读项目，但不能查看工单的用户，可能连无来源工单的任务也无法保存。有工单创建权限但不能查看研发项目的用户，可能连不挂研发项目的工单也无法新建。两个方向均已用页面原始加载函数和模拟接口复现，详见第 7 节。

另一个容易影响管理判断的现象是，同一个人、同一个月的绩效得分会随查看者可见的业务范围变化。仓库测试对同一份数据分别断言了 32 分和 33 分。对账时需要保留查看者、数据范围、考核月、统计截止日和查询时间。

分析基于 [对象模型](../design/model.md)、[详细设计](../design/详细设计.md)、[数据库设计](../design/数据库设计.md) 和当前源码。使用只读方式查询 CodeGraph 的 nodes、edges、files 三张表，对 619 个索引文件逐个重新计算 SHA-256，全部匹配。图谱含 26,335 个节点、58,611 条边、15,939 条 calls 边。统计覆盖整个索引，包含测试。以下调用仅以生产源码为依据。未访问业务数据库、OA 或实际部署，也未执行仓库集成测试。

### 1.1 核心依赖图

实线表示代码调用或业务数据写入，虚线表示读取、约束或数据范围。图中省略了 HTTP 路由和部分辅助类。

~~~mermaid
flowchart LR
    OA[OA 工单批次] --> AP[OaIssueSyncApplier]
    AP --> IS[IssueService]
    AP --> SRC[(OA 来源快照)]
    PS[OA 售前批次] --> PA[OaPresalesSyncApplier] --> PRE[PresalesService]
    IS --> I[(工单与责任人)]
    TR[IssueTransitions] --> I
    BULK[批量与历史更新] --> I
    IS --> LINK[RdIssueTaskLinks]
    LINK -.检查衍生任务.-> T[(任务与责任人)]
    RD[RdTaskService] --> T
    RD --> LOCK[RdTaskLocks]
    LOCK -.检查来源项目.-> I
    RD --> FILTER[RdTaskFilter]
    EXP[任务导出] --> FILTER
    FILTER --> SEL[PerformanceTaskSelection]
    SEL --> TM[PerformanceTaskMapper]
    PERF[PerformanceService] --> TM
    PERF --> IM[PerformanceMapper]
    TM -.读取.-> T
    IM -.读取.-> I
    ADJ[(绩效调整)] -.按维度汇总.-> PERF
    SCOPE[RbacObjectScopePolicy] -.对象范围.-> RD
    SCOPE -.对象范围.-> IS
    SCOPE -.业务范围.-> PERF
~~~

**工单与任务之间的关键约束在数据库关系上。** 改挂工单时从工单反查任务，保存任务时从任务检查工单。绩效通过 SQL 读取两侧责任人与日期。任务下钻又引用绩效的筛选规则。这些关系不等于 Spring Bean 之间存在循环注入。

### 1.2 CodeGraph 复核方法

下表是按源文件统计的跨文件调用候选，只计算后端 main 下 module 到 module 的 calls 边。包含数据类型访问器和静态解析候选，不能直接换算成运行次数、模块数或实际依赖类数。

| 源文件 | 调用边 | 不重复目标文件 | 已复核的关键目标 |
| --- | ---: | ---: | --- |
| IssueService | 166 | 17 | IssueMapper、RdProjectLocks、RdIssueTaskLinks、OaIssueSourceMapper |
| RdTaskService | 148 | 16 | RdTaskLocks、RdTaskPredecessors、RdTaskMapper、RdCascadeDeleteService |
| OaIssueSyncApplier | 127 | 13 | OaIssueMerge、OaIssueLifecycle、IssueService、OaIssueSourceMapper |
| PerformanceService | 93 | 9 | PerformanceMapper、PerformanceTaskMapper、PerformanceScorer、ObjectScopePolicy |
| OaPresalesSyncApplier | 57 | 13 | OaPresalesMerge、PresalesService、OaPresalesSourceMapper |
| RbacObjectScopePolicy | 6 | 2 | PermissionService、ObjectKey。大部分工作是拼接 SQL 谓词 |

可在本地 .codegraph/codegraph.db 上只读执行下列查询。替换文件名即可追踪其他类。反查调用方时将文件名过滤字段 a.file_path 改为 b.file_path。

~~~sql
SELECT a.file_path AS caller_file, a.name AS caller, e.line,
       b.file_path AS target_file, b.name AS callee
FROM edges e JOIN nodes a ON a.id=e.source JOIN nodes b ON b.id=e.target
WHERE e.kind='calls' AND a.file_path<>b.file_path
  AND a.file_path LIKE '%/src/main/%/module/%'
  AND b.file_path LIKE '%/src/main/%/module/%'
  AND a.file_path LIKE '%/RdTaskService.java'
ORDER BY e.line, b.file_path, b.name;
~~~

已排除的两个误连例子： [RdGanttService.read](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdGanttService.java#L39) 的 filter.query 实际属于 RdTaskFilter，图谱将它连到了 IssueFilter。[RoleExportAdapters](../prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/RoleExportAdapters.java#L21) 的两个 service.export 分别来自 RoleService、PermissionService，图谱都连到了 PerformanceService。HTTP、拦截器、异步回调、SQL 关联及运行时注入还需看源码。

## 2. 研发任务

### 2.1 创建、修改与删除

| 入口 | 调用与事务 | 业务约束 |
| --- | --- | --- |
| [TaskForm](../prdmanage-frontend/src/views/rd/TaskForm.vue#L128) → [taskApi.create](../prdmanage-frontend/src/api/rd.ts#L290) → POST /api/rd-projects/{projectId}/tasks | [RdProjectWorkController.createTask](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectWorkController.java#L163) → [RdTaskService.create / insert](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java#L115) | 先校验项目可读、计划日期和说明，申请编号后进入写事务，锁定项目、包和来源工单，写任务、参与人、附件及审计。 |
| PUT /api/tasks/{id} | [RdTaskService.update / edit](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java#L138) → [RdTaskLocks.current](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskLocks.java#L47) | 写前校验可读性和版本，事务内复查项目、包、来源及版本。非取消任务挂有截止日的包时必须有计划完成日，且不晚于包截止日。 |
| PATCH /api/tasks/{id}/sort-order | [updateSortOrder](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java#L169) | 锁项目后重新检查可读性和版本，顺序不变不写库。 |
| DELETE /api/tasks/{id} 或 POST /api/tasks/batch-delete | [delete](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java#L183) → [RdCascadeDeleteService](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdCascadeDeleteService.java#L50) | 去重、锁项目、复核版本与归档状态。清理文档、评论、提及、消息和任务关系，解绑文件，删除任务并修正剩余任务的前置引用及版本。 |

[项目锁](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdProjectLocks.java#L46) 先保护项目树，再按 ID 排序锁定相关路径。[任务锁](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskLocks.java#L59) 对新旧任务包及来源工单去重排序。[参与人](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskRelations.java#L49) 按人员和职责去重，新增关系必须对应启用的项目成员。空列表与省略参与人字段含义不同，前者清除，后者保留。

[前置依赖](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskPredecessors.java#L23) 在项目写锁内读取同项目的依赖图，校验存在性、自引用和环路。ID 逗号串经过去重，空关系用 0 表示，上限 500 字符。编辑未改变引用时复用原值。**启动动作没有检查前置任务是否完成**。目前设计要求同项目和无环，未发现强制串行开工的要求。若业务希望强制排程，需先明确已取消前置项、并行任务与历史数据的处理。

### 2.2 状态流转和日期

[TaskDetail](../prdmanage-frontend/src/views/rd/TaskDetail.vue#L62) → POST /api/tasks/{id}/transitions → [RdTaskService.changeStatus / nextStatus](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskService.java#L204)。

~~~mermaid
stateDiagram-v2
    [*] --> NOT_STARTED
    NOT_STARTED --> IN_PROGRESS: START
    IN_PROGRESS --> ON_HOLD: HOLD
    ON_HOLD --> IN_PROGRESS: RESUME
    IN_PROGRESS --> COMPLETED: COMPLETE
    NOT_STARTED --> CANCELLED: CANCEL
    IN_PROGRESS --> CANCELLED: CANCEL
    ON_HOLD --> CANCELLED: CANCEL
~~~

- START 和 COMPLETE 都要求项目处于研发中。启动至少需要一名启用责任人，完成需要非空产出。系统分别写业务日为实际开始日和实际完成日。
- [历史日期补录](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskHistoricalDateService.java#L51) 仅供管理员执行。对已完成、缺实际完成日且有计划完成日的任务，以计划日补实际日并追加说明、审计。勾选模式遇到版本冲突整体报错，全量模式跳过变化项。
- [进度统计](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskSql.java#L5) 把取消纳入完成类，完成时间还可能回退到 COMPLETE 审计时间。[绩效规则](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceEvaluationRules.java#L133) 排除取消及缺实际完成日的完成态任务。因此项目进度、完成日期筛选与绩效池存在可解释的差异。历史补录还可能改变往月任务数量。

## 3. 问题工单

[IssueController](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueController.java#L73) 提供多种写入入口。只审查正常流转会遗漏编辑、批量、历史和 OA 带来的状态与日期变化。

| 路径 | 实现 | 结果 |
| --- | --- | --- |
| 人工创建 | [IssueService.create](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java#L96) | 清理富文本，验证字典及关联对象，分配编号，编号重复时有限重试，绑定图片和附件，写审计。 |
| 单笔动作 | [IssueActions](../prdmanage-frontend/src/views/issue/IssueActions.vue#L32) → [IssueTransitions.change](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueTransitions.java#L40) → [IssueMapper.move](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueMapper.java#L264) | 未分派 → 分派 → 处理中 → 解决 → 已解决 → 关闭。已解决可退回处理中。分派要求人员，解决要求方案，退回要求原因。更新版本，写流转与审计。 |
| 编辑 | [IssueService.update](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java#L170) → [IssueLifecycleEdits](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueLifecycleEdits.java#L21) | 终态走受限编辑分支。人工从终态回到非终态时清空实际完成日期。改成未分派时清除责任人并记录人工确认。管理员重开有关 OA 已关闭工单时清理历史保护标志。 |
| 批量标志 | [IssueBulkStatusService.change](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueBulkStatusService.java#L41) | 按 ID 排序加锁，跳过已关闭及目标已解决且当前已解决的记录。对需更新项核对版本，按今天、要求日或指定日写实际日期。缺要求日时整体拒绝，避免部分写入。 |
| 历史维护 | [历史关闭](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueHistoricalStatusService.java#L108) 与 [历史日期补录](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueHistoricalDateService.java#L142) | 管理员批量操作。分别标记 historicalClosed 和 historicalDatesFilled，影响下次 OA 合并。 |
| OA 写入 | [IssueService.updateFromOa / updateFrozenFromOa](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java#L143) | 更新业务或受保护字段并写 OA_UPDATE 审计。追查 OA 状态变化还需查批次、来源快照及操作审计，不能只看人工流转表。 |

**跨模块约束。** [任务关联来源](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskLocks.java#L71) 要求来源工单挂在同一研发项目。[变更工单项目](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java#L216) 时先锁新旧项目并复核工单，再通过 [RdIssueTaskLinks](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdIssueTaskLinks.java#L16) 按 source_issue_id 检查衍生任务。查询没有按状态排除已取消任务，因此取消任务后仍有可能无法改挂工单。排查时应先核对仍存在的任务关联。

**日期对账。** 单笔 RESOLVE 写 resolved_on，CLOSE 写 closed_on，两个动作均不自动补 actual_completion_date。编辑、批量和 OA 可以写实际完成日。若实际完成日一直为空，绩效仍按未完成处理，存在预计日时可能继续扣分。这与 [对象模型](../design/model.md#L287) 和日期计分规则相符。建议在解决、关闭及月末核对时提示缺失日期，避免直接用关闭日替换实际日。

## 4. OA 同步

[前端 OA API](../prdmanage-frontend/src/api/oaSync.ts#L53) 对应两条批次入口。工单 BSCM04 使用 [POST /api/oa-sync/runs](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunController.java#L47)，售前 SER01 使用 [POST /api/oa-sync/presales/runs](../prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncController.java#L65)。两者受 [系统管理员规则](../prdmanage-backend/src/main/java/com/prdmanage/config/SecurityConfiguration.java#L58) 约束。业务详情中的 OA 来源查看、差异确认和客户纠正另走业务接口。[差异确认](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceService.java#L40) 校验内容摘要，客户纠正校验工单版本。

### 4.1 批次与单据是两层事务边界

~~~mermaid
flowchart TD
    A[开始同步] --> B{同类批次正在运行}
    B -->|是| C[返回已有批次 ID]
    B -->|否| D[保存配置快照与 QUEUED 记录]
    D --> E[FETCHING 拉取 OA]
    E --> F[按 DANH 分组]
    F --> G[APPLYING 逐单执行]
    G --> H{单据结果}
    H -->|成功| I[提交业务记录 来源及计数]
    H -->|失败| J[回滚该单 独立保存失败原因]
    I --> K{工单还有未返回的旧映射}
    J --> K
    K -->|有| L[REPLAYING 使用本地原始行]
    K -->|无或售前| M[核对计数和批次错误]
    L --> M
    M --> N[成功 部分失败或失败]
~~~

1. [工单调度](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunService.java#L48) 和 [售前调度](../prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncRunService.java#L54) 各有单线程执行器和进程内活动批次。同类重复启动复用原批次，新起始日期不会改变运行中的配置。两类同步可以同时执行。
2. 工单 [分组](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueBatch.java#L33) 对有效单号去首尾空白并聚合同号行，缺号或超长按失败处理。原始行数、分组数、最终处理项数可能不同。
3. [逐单应用](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSyncApplier.java#L123) 预读来源和对象、预留所需编号，进入独立事务后加锁比对。版本冲突、并发写入及特定编号冲突等可重试，最多尝试三次。取消异常单独传递。单项失败另记失败明细，失败明细也无法落库时停止本批。
4. [未变化判定](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSyncApplier.java#L357) 同时要求映射版本为当前版本、摘要相同、单号一致。重复项仍可能触发差异标记。其余分新增、可编辑刷新和终态受限更新，分别调用 IssueService.createFromOa、updateFromOa 和 updateFrozenFromOa。终态仍可按规则更新生命周期。
5. [工单回放](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunService.java#L139) 在实时处理后进行。本批没有返回、mapping_version 小于 6 的来源用 raw_rows 重算，[保留原 synced_at](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSourceMapper.java#L164)。本批有效单号在尝试写入前加入排除集合，所以**实时处理失败的已返回单号不会在本批用旧快照重试**。应先检查失败明细，再核对后续同步与映射版本。
6. [售前应用](../prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesSyncApplier.java#L103) 也分新增、刷新和受保护记录，独立维护 t_presales_oa_source 与批次表。[售前生命周期](../prdmanage-backend/src/main/java/com/prdmanage/module/presales/OaPresalesLifecycle.java#L33) 对合法归档日使用该日作为实际完成日，未归档且处理人匹配时可转处理中。未发现工单 v6 式的批后回放阶段。
7. [批次收尾](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaSyncRunMapper.java#L93) 核对总数与新增、更新、未变、失败四项之和。无批次错误且数量一致时，零失败为成功，全失败为失败，其余为部分失败。pending_count 是待核实数量，不能再次加到已处理数量。取消不会撤销已提交单据，重启将未结束的批次标记失败。

### 4.2 工单日期与人工维护

[OaIssueLifecycle](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueLifecycle.java#L36) 和 [同步保护分支](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueSyncApplier.java#L324) 共同决定结果。下表适用于没有历史保护且输入有效的普通场景。

| OA 输入 | 业务状态 | 实际完成日期 | 关闭日期 |
| --- | --- | --- | --- |
| 合法 GUIDRQ，即使 LIUCZT 显示未归档 | CLOSED | SHIJWCRQ → YUJWCRQ → YUJJCRQ，均缺失则空 | GUIDRQ |
| GUIDRQ 缺失且 LIUCZT 为已归档 | CLOSED | 同上 | 实际 → 预计 → 要求 → OA 申请日 → 工单申请日 |
| 未归档且 SHIJWCRQ 有效 | RESOLVED | SHIJWCRQ | 保留历史关闭日 |
| 未归档、无完成日且有有效工程师 | IN_PROGRESS | 清空 | 保留历史关闭日 |

非法归档日与缺失归档日有不同处理。非法值触发保留和冲突分支。历史强关且没有有效归档日时优先保护人工关闭。低版本回放或同摘要升级、无完结信号时还会检查人工关闭、人工解决及人工确认未分派。历史日期补录另受 historicalDatesFilled 保护。

[系统说明合并](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/OaIssueLifecycle.java#L121) 使用旧行快照。人工改写旧行、存在多处匹配或超过长度上限时保留并标冲突。若首次同步前已经有与系统生成文字完全相同的一行，代码会将它认作系统基线。后续日期变更或重开时可能替换或移除这一行。现有 [幂等测试](../prdmanage-backend/src/test/java/com/prdmanage/module/issue/IssueExpectedDateAndOaLifecycleTest.java#L156) 接受复用同文行，若业务需要区分来源，应单独验证这一小概率场景。

## 5. 绩效考核

### 5.1 两套月表的取数与计分

[PerformanceController](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceController.java#L31) → [PerformanceService](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceService.java#L29) → [工单聚合 SQL](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceMapper.java#L23) 或 [任务聚合 SQL](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskMapper.java#L21) → [PerformanceScorer](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceScorer.java#L20)。单次服务查询使用只读、可重复读事务。页面分别请求月表、明细和导出时没有共享同一份数据库快照。

- 先取有有效 RD_ENGINEER 角色的人员，含直接角色及所属部门角色，默认仅启用且在职。再按 PERFORMANCE 限定人员，按 ISSUE 或 RD_TASK 限定业务对象。使用当前 OWNER，每名责任人各计一次。跨人加总可能大于去重对象数。
- 截止日为考核月末与当前业务日的较早者。尚未开始的月份没有业务量，月表仍可能有基础分。趋势分析单独判断尚未开始的终月。
- 计算条件集中在 [PerformanceEvaluationRules](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceEvaluationRules.java#L109)。两套算法的跨月起点有意不同，见 [对象模型](../design/model.md#L414) 和 [研发任务规则](../design/model.md#L445)。

| 规则 | 需求与 BUG | 研发任务 |
| --- | --- | --- |
| 进入考核池 | 申请日不晚于截止日，当月申请或实际完成日为空或不早于月初 | 按上海时间判断创建日不晚于截止日，排除取消及完成但无实际日的任务。已完成且实际日早于月初也排除 |
| 完成 | 实际完成日有值且不晚于截止日 | 完成态并有有效实际完成日且不晚于截止日，其他在池状态按未完成 |
| 数量 | 申请、延续、总数、完成、逾期完成、未完成、逾期未完成 | 总数、完成、逾期完成、未完成、逾期未完成 |
| 逾期天数 | 终点减 max(预计完成日, 月初)，最小为零 | 终点减 max(计划完成日, 月初前一天)，最小为零 |
| 考核分 | 30 − 0.5 × 累积逾期天数 + 准时奖励 + 申请量奖励，最低 0 | 30 − 0.5 × 累积逾期天数，最低 0 |
| 调整来源 | ISSUE、PRESALES_SUPPORT、OTHER | RD_PROJECT |

终点取已完成对象的实际日或未完成对象的统计截止日。缺预计或计划日时该项扣分为零。工单当月完成数大于零且累计逾期天数为零，加 5 分。申请超过 30 件后每满 5 件加 1 分，最多 5 分。两个维度分别加调整、限制在 0 至 60 分，综合趋势相加。

**例子。** 假定两个对象均符合考核资格，11 月 30 日到期，12 月 2 日完成。12 月工单的日期差为 1 天，扣 0.5 分。研发任务按 12 月 1、2 两天扣 1 分。这里只计算逾期扣分，其他奖励和调整另算。

### 5.2 下钻、调整与趋势

- [月表点击](../prdmanage-frontend/src/views/performance/PerformanceView.vue#L166) 携带 assessmentMonth、assessmentMetric、ownerId → [RdTaskFilter.listQuery](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskFilter.java#L118) → [PerformanceTaskSelection.scope](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskSelection.java#L31) → [PerformanceTaskMapper.selection](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceTaskMapper.java#L84)。月表、扣分明细与筛选共用 evaluated。考核下钻取消默认排除归档项目的条件，手动叠加其他筛选仍会缩小结果。
- [任务导出](../prdmanage-backend/src/main/java/com/prdmanage/module/rd/RdTaskExportAdapter.java#L45) 也走 listQuery，额外受 [导出权限](../prdmanage-backend/src/main/java/com/prdmanage/module/export/ExportService.java#L59) 约束。工单七项下钻由 PerformanceService.issues 处理，传入人员、月份和指标。
- [绩效调整写入](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/adjustment/PerformanceAdjustmentService.java#L78) 校验人员范围、业务关联与版本，记录操作审计。[V21](../prdmanage-backend/src/main/resources/db/migration/V21__performance_adjustment_unique_key.sql#L2) 用月份、模块、人员、business_key 唯一约束，OTHER 的空业务 ID 映射成 0。调整向导全月总额涵盖四类，任一单维度月表只含对应类别。
- [得分明细](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceService.java#L102) 分开处理调整汇总、调整明细和关联业务可读性。看得到总额不代表能打开每条业务记录。
- [趋势和同比](../prdmanage-backend/src/main/java/com/prdmanage/module/performance/PerformanceAnalysisService.java#L85) 对 12 个月趋势和近 6 个月同比的月份取并集。两者同时请求时最多 18 个不同月份，TOTAL 维度每月分别执行两次聚合，最多 **36 次聚合调用**，另有权限、人员等查询。这是静态上界，尚未测得慢查询。建议用代表性数据记录 SQL 数量、耗时和执行计划后再决定是否批量计算。

### 5.3 为什么同人同月可能有两个分数

[PerformanceIntegrationTest](../prdmanage-backend/src/test/java/com/prdmanage/module/performance/PerformanceIntegrationTest.java#L504) 对 2025-05 的同一工程师有以下断言，本次仅阅读测试源码。

| 查看者 | 可计入的研发任务逾期 | 研发项目调整 | 最终得分 |
| --- | ---: | ---: | ---: |
| 管理员 | 2 天，扣 1 分 | +3 | 30 − 1 + 3 = 32 |
| 无任务查看权的测试角色 | 任务范围为空，扣 0 分 | +3，调整明细不可见 | 30 + 3 = 33 |

这与 [现有权限验收](../plan/plan-20261209-05-绩效考核优化.md#L100) 一起说明月表是按当前访问范围计算的视图。若用于正式核定，应固定核对账号或可见范围，并记录查询时间。人员角色、部门、当前责任人、任务取消、实际日期补录和调整都会影响历史重算。未发现月结冻结快照参与上述查询。

## 6. 数据权限

1. [Vue 路由守卫](../prdmanage-frontend/src/router/index.ts#L128) 根据目标页面的模块和动作决定能否进入页面。菜单可见、进入页面和每次 API 请求各有判断。
2. [SecurityConfiguration](../prdmanage-backend/src/main/java/com/prdmanage/config/SecurityConfiguration.java#L45) 处理认证和管理员专属路径。[ModulePermissionInterceptor](../prdmanage-backend/src/main/java/com/prdmanage/module/access/ModulePermissionInterceptor.java#L36) 按匹配路由和 HTTP 方法确定业务动作。项目下的 tasks 归 RD_TASK，批量删除归 DELETE，状态流转、批量状态及历史日期归 EDIT。导出由 ExportService 专门校验。
3. [PermissionMapper](../prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/PermissionMapper.java#L56) 汇总个人和直接所属部门的启用角色。操作授权合并，数据范围从授予 VIEW 的角色中按 [优先级](../prdmanage-backend/src/main/java/com/prdmanage/module/system/permission/PermissionCatalog.java#L14) 选择一个，顺序为 ALL > DEPT_AND_SUB > DEPT_ONLY > PARTICIPATED > SELF。绩效及调整模块不提供 PARTICIPATED。
4. [RbacObjectScopePolicy](../prdmanage-backend/src/main/java/com/prdmanage/module/access/RbacObjectScopePolicy.java#L24) 将范围转成 SQL。列表注入谓词，单对象通过 mayRead 和 [ObjectAccessService.resolve](../prdmanage-backend/src/main/java/com/prdmanage/module/access/ObjectAccessService.java#L55) 校验并调用业务适配器。操作未授权通常为 403，对象不可见通常按 404 返回。系统管理员可跳过范围过滤，业务状态和版本校验仍然生效。

| 对象 | SELF | PARTICIPATED | 部门范围 |
| --- | --- | --- | --- |
| 工单、售前 | 提出人或责任人 | 提出、分派、解决、关闭经办人或任意参与人 | 提出人或责任人在可见部门 |
| 研发任务 | 责任人 | 任务参与人、所属项目负责人或项目成员 | 任务责任人或项目负责人在可见部门 |
| 研发项目 | 负责人 | 负责人或项目成员 | 负责人或成员在可见部门 |
| 绩效 / 调整 | 被考核 / 调整人员本人 | 不适用 | 对应人员在可见部门 |

**多角色的可见集合未必单调扩大。** 例如用户只以协助人身份参与外部门任务，任务责任人、项目负责人都属于外部门。PARTICIPATED 可命中，但新增 DEPT_ONLY 后按既定优先级选后者，这条任务可能不再可见。符合 [现有择宽规则](../design/详细设计.md#L166)，排查时要核对最终生效范围，不能把各角色返回的对象直接取并集。

## 7. 发现、影响与验证顺序

下列优先级是本次分析建议。A 表示执行了原函数模拟，B 表示源码或已有测试明确支持的行为，C 表示需要现场数据或运行条件验证的风险。

### 7.1 建议先修复的两个前端问题

| 编号 | 条件与证据 | 影响 | 建议与验收 |
| --- | --- | --- | --- |
| F1 · 高 · A | 允许创建研发任务、可读目标项目，但没有 ISSUE 查看权。[TaskForm.loadOptions](../prdmanage-frontend/src/views/rd/TaskForm.vue#L72) 将成员、任务包、来源工单、前置任务放入同一个 Promise.all。工单列表 403 后进入 optionError，[保存按钮](../prdmanage-frontend/src/views/rd/TaskForm.vue#L207) 被禁用。 | 来源工单可不填，但其他候选也无法回填，无来源任务无法通过正常按钮保存。 | 根据已有模块权限按需请求可选来源，保留必要候选的失败反馈。验证无工单权限可保存无来源任务，有工单权限仍能关联。编辑历史关系时不应因候选不可见而清空原值。 |
| F2 · 高 · A | 允许创建工单，但没有 RD_PROJECT 查看权。[IssueForm.load](../prdmanage-frontend/src/views/issue/IssueForm.vue#L82) 在新建和非终态编辑时强制拉取项目列表。请求失败后设置 loadError，[LoadFeedback](../prdmanage-frontend/src/components/common/LoadFeedback.vue#L16) 不渲染表单。 | 即使不关联研发项目也无法正常新建工单。后端 [createLocked](../prdmanage-backend/src/main/java/com/prdmanage/module/issue/IssueService.java#L129) 只在指定项目时校验项目。 | 单独处理可选项目选择器。验证无项目权限时可录入独立工单，有权限时能正常选择，字典加载失败仍应提示。 |

**模拟方法。** 在 Node 26 中从原文件截取 [allPages](../prdmanage-frontend/src/api/rd.ts#L223)、TaskForm.loadOptions、IssueForm.load，在独立上下文中提供 ref 形态的状态和模拟列表服务。成功时返回一条记录，失败时拒绝对应 Promise。任务侧取模板中保存按钮的禁用表达式求值，工单侧检查 loadError 并对照 LoadFeedback 的显示条件。未启动 Vue 页面或真实 HTTP 服务。

| 场景 | 模拟结果 |
| --- | --- |
| 任务表单全部成功 | 成员候选 1 条，保存未被该条件阻断 |
| 仅工单列表返回模拟 403 | 成员候选 0 条，保存被禁用 |
| 工单新建全部成功 | loadError 为空 |
| 仅研发项目列表返回模拟 403 | loadError 有值，按组件条件显示失败和重试 |

### 7.2 建议保留的回归用例

| 顺序 | 情形 | 检查点 |
| --- | --- | --- |
| 1 · B | 同人同月，管理员与业务范围受限账号分别查分 | 按第 5.3 节复核范围、分数和明细提示。对比月表、下钻与导出时使用相同账号与筛选。 |
| 2 · B | 单笔解决并关闭，实际完成日为空 | 同查 status、resolved_on、closed_on、actual_completion_date 与月表。补录实际日后重新对账。 |
| 3 · B | 同一来源工单同时发生任务创建与工单改挂 | 应保持任务与来源项目一致，冲突操作应拒绝或回滚。再验证取消任务仍有来源引用的场景。 |
| 4 · B | OA 同号多行、同摘要重复同步、低版本漏回、实时失败、人工强关、取消再启动 | 分别核对业务版本、计数、raw_rows、synced_at、保护标志及失败明细。实时失败不可误报成本地重算成功。 |
| 5 · B | 改派责任人、取消任务、补录历史日期、级联删除 | 对比前后历史月、多人汇总、相关任务版本与审计。若需要结算后分数固定，应先明确结算和追溯规则。 |
| 6 · B | PARTICIPATED 与 DEPT_ONLY 同时授权 | 对比跨部门协助任务的清单、详情、甘特图及导出，按生效范围判断。 |
| 7 · C | 大项目编辑任务、大范围趋势查询 | allPages 每页 100 条并逐页请求，任务表单同时取多类完整候选。分别测前端请求数和趋势 SQL 耗时，避免将上界当作线上瓶颈。 |
| 8 · C | 后续若改成多实例或重叠启停 | 当前 [部署说明](../deploy/README.md#L43) 明确单实例，active 只在进程内互斥，recover 对本表所有未结束批次收尾。扩容前需验证批次归属与恢复机制。 |

可复用的仓库测试包括 [任务顺序与依赖](../prdmanage-backend/src/test/java/com/prdmanage/module/rd/RdTaskOrderAndPredecessorTest.java)、[任务级联删除](../prdmanage-backend/src/test/java/com/prdmanage/module/rd/RdCascadeDeleteTest.java)、[工单生命周期](../prdmanage-backend/src/test/java/com/prdmanage/module/issue/IssueLifecycleEditsTest.java)、[工单同步](../prdmanage-backend/src/test/java/com/prdmanage/module/issue/OaSyncRunIntegrationTest.java)、[售前同步](../prdmanage-backend/src/test/java/com/prdmanage/module/presales/PresalesOaSyncIntegrationTest.java)、[绩效集成](../prdmanage-backend/src/test/java/com/prdmanage/module/performance/PerformanceIntegrationTest.java) 及 [权限集成](../prdmanage-backend/src/test/java/com/prdmanage/module/access/RbacAuthorizationIntegrationTest.java)。数据库、Redis、真实 OA、并发和浏览器联调均未在本次执行。
