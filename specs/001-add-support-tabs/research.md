# Phase 0 调研与决策

基线为 main 的 e479312，依据[规格](spec.md)、[原始需求](../../prompt/prompt-20261222-02-技术支持五页签.md)及[详细设计](../../design/详细设计.md)。以下代码名相对于前端 src 或后端 com.prdmanage.module。结论来自静态核对，外部联调留到实施验收。

## 研究前宪法检查

I 至 V 均通过。范围限定五页签，首个独立成果为售前兼容入口。沿用分层、旧链接、服务端授权与统计口径。新增字段采用增量迁移并配套恢复演练。以菜单、旧下钻、导出及拒绝场景验收。没有需要豁免的原则。

## 1. 如何区分菜单和原有链接

- 决策：AppShell.vue 菜单单独带 tab=COM04。router/index.ts 保持 /presales-supports 无参数进入 SER01。PresalesList.vue 提取公共壳，复用 BusinessResults 和两套业务操作。
- 理由：AppShell 按完整地址重建视图，仅在组件内保存状态会丢失。沿用 useListState、useListReturn，按登录人和本次清单访问分组，再按类型保存。
- 备选：统一修改默认路由会让原售前统计跳到工作任务。复制五套完整页面会导致筛选、权限和返回行为分化。

## 2. 如何共用工单

- 决策：以 t_issue_oa_source.issue_id 的存在作为当前 BSCM04 判据。OaSyncSettingsService 当前只同步这一类型。运维上下文在 IssueFilter 和导出查询中追加同一来源条件，写入前核对原工单和版本。
- 理由：V4 来源表按工单唯一。已完成核实的工单仍有来源，待维护状态不能判断类型。若未来工单支持多流程，必须先增加显式来源类型判据。
- 备选：复制到售前表、迁移或起第二个同步任务均与用户最终决定冲突。仅在前端过滤会导致总数、分页及导出错误。

## 3. 如何让同号单据共存

- 决策：扩展原支持聚合，按 workflow_type 隔离业务编号与 OA 单号，保持全局 id 和手工编号序列。旧记录统一 SER01。
- 理由：V13 同时存在 uq_presales_support_no 与 uq_presales_oa_danh，OaPresalesSyncApplier.number 还按单号查占用。只调整来源唯一键仍会冲突。同步修改 PresalesMapper.idByNumber、重复键识别及所有按编号定位逻辑。
- 备选：给单号添加前缀会改变用户核对的编号且可能超过 64 字符。另建三套表会重复参与人、附件、流转及授权逻辑。

## 4. 同步如何独立运行

- 决策：保留 OaWorkflowClient 的受控端点和回包检查，按类型选字段、日期和合并策略。配置、活动批次、失败记录、重放、确认摘要均有明确流程归属。保留 SER01 原 11 字段摘要，新增原始补充字段单独展示。
- 理由：V13 配置限定 id=1，OaPresalesSyncRunService 只有一个 active，OaPresalesBatch 固定字段。新类型的节点时间与实际完成日期含义不同。附件 Sheet1 第 2 行说明日期严格大于，不能统一按归档日。
- 备选：仅替换 wftype 会吞掉异型字段。直接给旧摘要添加字段会把未变更的售前记录标为差异。
- 已确认。新增支持流程缺少申请人时正常导入，显示“来源未提供”。proposer_missing 为真时，技术占位人不参与提出人权限推导、筛选和人员统计。有权编辑者可补正，提交有效人员后清除标记。

## 5. 如何保持既有统计及发布兼容

- 决策：逐项检查所有读取 t_presales_support 的位置。原售前业务查询默认 SER01，通用对象访问仍按真实 id 和授权判断。保留本分支现行 PUT 更新及 POST 流转接口。实施前比对目标分支现有方法和迁移尾号。
- 理由：AnalyticsMapper、PresalesCockpitReader、WorkbenchPresalesReader、WorkbenchPeriodReader、CockpitSql、PersonProfileMapper、PerformanceMapper、PerformanceAdjustmentMapper、PerformanceAdjustmentWizardMapper、IntegrationProjectMapper、RdProjectMapper 均可能读取售前记录。仅限制清单不足以保证统计一致。
- 备选：全局替换所有表引用会破坏通用关联、合并、附件和权限检查。仅改前端统计会使导出与原指标不一致。

以上决策覆盖路由、授权、数据归属、同步和集成依赖。新流程字段解释采用[映射方案](contracts/oa.md)中的保守默认值，缺失和矛盾信息须显式标记。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 记录五页签的现状、方案比较及兼容决策。 |
| 1.0.1 | 2026-12-22 | 确认申请人缺失与人工补正边界。 |
