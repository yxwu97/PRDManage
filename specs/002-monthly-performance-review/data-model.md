# 月度考核数据模型

下列为拟新增的逻辑表及约束。实施时按目标分支最新迁移号排期，保持原工单、支持单和研发任务的业务状态不变。统一使用项目主键、审计人、UTC 毫秒时间和乐观版本。月份按上海业务月首日保存，外部表示 YYYY-MM。日期用 DATE，分值用 DECIMAL，人员与来源标识保留快照，历史记录不级联删除。

## 角色、模板和期间

| 表 | 字段与键 | 约束与关系 |
| --- | --- | --- |
| t_review_role | id、code、name、department_id、template_code | 仅四个唯一编码和名称，部门关联研发部，独立于授权关系。受保护，不允许普通角色同名混淆 |
| t_review_assignment | id、user_id、effective_month、role_id、version、changed_by、changed_at | 唯一 (user_id,effective_month)。role_id 为空表示撤销。月初取不晚于当月的最后一条，先取最后事件再判断撤销，禁止跳过撤销向前找 |
| t_review_period | month、state、cutoff_date、rule_version、source_watermarks、revision、version | 月份唯一。记录五类同步批次、覆盖状态、研发任务截止点和规则版本 |
| t_review_member | month、user_id、role_id、department_id、display_name、scope_kind、assignment_id | 月份和人员唯一，首次建月按生效记录固化。缺角色待核，不生成默认身份。按月、角色、人员建索引供组长查组员 |

四套岗位模板按规则版本管理，取[权重矩阵](../../prompt/prompt-20261222-03-研发中心月度绩效考核需求清单.md)。月表各项保存当时的基础分、上限、显示顺序、文字与提供部门。模板变更不能回写已结月份。预先为首个启用月准备名单，缺乏月初证据时不得用当前角色回填。管理员在月内变更只写次月事件，同月多次改动以最后成功提交为准，审计保留每次前后值。锁定人员并检查版本，批量按人员编号排序加锁，全量校验后一次提交。

## 任务、事件和分数

| 表 | 主字段 | 关系与约束 |
| --- | --- | --- |
| t_review_oa_fact | id、workflow_type、danh、source_id、run_id、observed_at、node_name、applied_on、plan_on、completed_at、completion_field、digest、quality | 唯一 (workflow_type,danh,run_id)，按类型、单号、观察时间和主键索引。保存必要原始字段值及解析结果，变更追加。相同有效证据复用上次版本，批次覆盖另记 |
| t_review_input | id、month、revision、source_type、source_key、fact_id、source_version、state、planned_on、completed_on、overdue_days、reason、label | 每月版本每来源任务一条。来源类型为五种 OA 或 RD_TASK。OA 键用原始单号，研发任务用稳定 ID。保留 INCLUDED、EXCLUDED、PENDING 分类及原因 |
| t_review_owner | input_id、user_id | 输入主键与责任人联合唯一，索引反向支持人员查任务。重复责任人归并，未解析人员另记原因 |
| t_review_sheet | id、month、user_id、role_id、revision、state、total、rating、feedback、self_confirmation、approval、version | 唯一 (month,user_id,revision)，关联当月人员。待核总分为空。评定和三项反馈信息独立可空 |
| t_review_task | sheet_id、indicator、input_id、scope_reason | 唯一 (sheet_id,input_id)，分别表示本人或组员纳入，同一组长看到的合办单只有一条。统计及下钻共用 |
| t_review_event | sheet_id、event_key、indicator、kind、quantity、recognized_points、provider、evidence_ref、status、version | 单表内业务事件键唯一，数量非负整数，单次表扬与提案按契约限值校验。已核零次与未报分开 |
| t_review_line | sheet_id、indicator、ordinal、category、title、target、actual、method、weight、rule_text、provider、base、bonus、deduction、score、status | 单表指标唯一。组员 6 行，组长 7 行。按序展示，提案无权重。计算见[核算契约](contracts/scoring.md) |

所有表按项目规范使用主键。事实、输入、事件与月表通过内部 ID 关联。新版本复用或复制已核事件及独立反馈字段，输入变化不自动产生签字或批准，已确认结果被影响时禁止静默覆盖。敏感正文不进入日志。禁止以来源名称、人员姓名或业务入口数量代替唯一键。

## 写入与同步校验

| 表 | 字段 | 约束 |
| --- | --- | --- |
| t_review_write_request | actor_id、action、target_key、request_id、payload_digest、state、result_ref、created_at | 前四列联合唯一且必填。目标使用稳定业务键，摘要取规范化请求。事务内占位 PROCESSING，成功改为 SUCCEEDED 并保存结果版本引用，失败与写入同回滚。并发重复串行核对，重试先验权，同键异文 409，禁止保存反馈原文 |
| t_review_coverage | workflow_type、run_id、cutoff_date、state、baseline_ref、difference_ref、checked_at | 类型、批次、截止日联合唯一，状态 UNKNOWN、INCOMPLETE、COMPLETE。保存对照清单及差异证据引用，完整状态必须有核对时刻和可信基线。月度 source_watermarks 固定各类型所用的覆盖记录 |
| t_review_observation | workflow_type、run_id、danh、fact_id | 类型、批次、来源单号联合唯一，fact_id 必须指向同类型同单的事实。未变更时仍写本批观察，复用既有事实。仅考核字段变化时追加事实。重复批次不重复插入 |

事实的 run_id 表示该版本首次入库批次，观察的 run_id 表示本次见到它的批次。使用类型区分不同同步模块的批次号。增量未返回的单不能伪造为新观察。仅在完成全量对照后发布覆盖结果，旧批次重放不得倒退水位。单行缺计划日的排除规则见[取数契约](contracts/scoring.md)。

## 核算生命周期

1. 月份未建立时显示未准备，未来月为空。首次核算冻结月初角色集合。截取同一读取时点的本地 OA 事实、研发任务、责任人、已认定事项，禁止核算中调用远端 OA。
2. 按月锁与请求幂等键构建候选版本。旧版本继续可读。源批次失败、在途覆盖不足、人员不明等影响范围内的月表标为 PENDING，列出原因。缺计划日属于排除，不能与整批缺数据混同。
3. 版本和来源水位复核成功后一次切换可见版本。输入完整为 READY，资料不全的表只显示待核和可核对事项。失败保留前版，显式提示版本及失败原因。重复请求返回同一结果。并发修改报告冲突。
4. 月份结束、最新 revision 全部 READY、五类来源已核齐且无未决差异时，按[冻结契约](contracts/web.md)在月锁内复核版本，原子设置期间与该版本月表为 FROZEN。拒绝直接重算、事件变更及普通反馈写入，保留审批和反馈原值。失败时状态不变。晚到证据按业务完成日定位受影响月份，未冻结的重新核对，已冻结的登记差异待处理，不移至下一月重复计分。冻结是结果保护，不自动批准。历史更正流程另行确定。

## 启用和恢复

- t_review_cutover 保存唯一配置、启用月 M、归档批次、状态、规则版本和核对摘要。DISABLED → PREPARING → ACTIVE。未配置 M 时仅允许隔离环境演练。准备阶段停写相关输入和旧调整，完整备份库、私有文件、配置与旧应用。
- t_review_legacy_fact 按批次、月份、维度、人员、来源键保存旧事实、责任关系、可见范围依据、调整、附件引用和必要显示字段。t_review_legacy_result 按批次、月份、维度、人员、可见范围标识保存旧基准分、调整分、最终分与明细校验值。范围标识不替代实时授权。完整覆盖旧模块可查询月份，不仅归档最近 12 个月。
- 分段归档可续跑。切换前冻结旧写入，复核来源增量、不同权限对照和附件可读性，任一不符停止。通过后以事务切换归档批次和启用标记。恢复时停写、保留切换后新增证据，同批恢复数据库、附件、配置与应用，在隔离副本核对增量和归档后再开放，禁止仅回退应用或删除新表。

## 实施字段索引

下表将各组实体定义中的业务字段与任务引用对齐。共用主键、版本与审计约束见篇首。input.id 供 owner.input_id 和 task.input_id 关联。切换配置与两张归档表的字段按“启用和恢复”的描述顺序列出，cutover.id 为单例键，activation_month 未配置时禁用切换，state 沿用该节三态。legacy_fact 前五列和 legacy_result 前五列分别构成包含批次号的业务唯一键。归档内容包括调整与附件引用，不能替代实时验权。

| 实体 | 字段 | 约束所在章节 |
| --- | --- | --- |
| <a id="fields-role"></a>`t_review_role` | `t_review_role.id`、`t_review_role.code`、`t_review_role.name`、`t_review_role.department_id`、`t_review_role.template_code` | 角色、模板和期间 |
| <a id="fields-assignment"></a>`t_review_assignment` | `t_review_assignment.id`、`t_review_assignment.user_id`、`t_review_assignment.effective_month`、`t_review_assignment.role_id`、`t_review_assignment.version`、`t_review_assignment.changed_by`、`t_review_assignment.changed_at` | 角色、模板和期间 |
| <a id="fields-period"></a>`t_review_period` | `t_review_period.month`、`t_review_period.state`、`t_review_period.cutoff_date`、`t_review_period.rule_version`、`t_review_period.source_watermarks`、`t_review_period.revision`、`t_review_period.version` | 角色、模板和期间 |
| <a id="fields-member"></a>`t_review_member` | `t_review_member.month`、`t_review_member.user_id`、`t_review_member.role_id`、`t_review_member.department_id`、`t_review_member.display_name`、`t_review_member.scope_kind`、`t_review_member.assignment_id` | 角色、模板和期间 |
| <a id="fields-oa-fact"></a>`t_review_oa_fact` | `t_review_oa_fact.id`、`t_review_oa_fact.workflow_type`、`t_review_oa_fact.danh`、`t_review_oa_fact.source_id`、`t_review_oa_fact.run_id`、`t_review_oa_fact.observed_at`、`t_review_oa_fact.node_name`、`t_review_oa_fact.applied_on`、`t_review_oa_fact.plan_on`、`t_review_oa_fact.completed_at`、`t_review_oa_fact.completion_field`、`t_review_oa_fact.digest`、`t_review_oa_fact.quality` | 任务、事件和分数 |
| <a id="fields-input"></a>`t_review_input` | `t_review_input.id`、`t_review_input.month`、`t_review_input.revision`、`t_review_input.source_type`、`t_review_input.source_key`、`t_review_input.fact_id`、`t_review_input.source_version`、`t_review_input.state`、`t_review_input.planned_on`、`t_review_input.completed_on`、`t_review_input.overdue_days`、`t_review_input.reason`、`t_review_input.label` | 任务、事件和分数 |
| <a id="fields-owner"></a>`t_review_owner` | `t_review_owner.input_id`、`t_review_owner.user_id` | 任务、事件和分数 |
| <a id="fields-sheet"></a>`t_review_sheet` | `t_review_sheet.id`、`t_review_sheet.month`、`t_review_sheet.user_id`、`t_review_sheet.role_id`、`t_review_sheet.revision`、`t_review_sheet.state`、`t_review_sheet.total`、`t_review_sheet.rating`、`t_review_sheet.feedback`、`t_review_sheet.self_confirmation`、`t_review_sheet.approval`、`t_review_sheet.version` | 任务、事件和分数 |
| <a id="fields-task"></a>`t_review_task` | `t_review_task.sheet_id`、`t_review_task.indicator`、`t_review_task.input_id`、`t_review_task.scope_reason` | 任务、事件和分数 |
| <a id="fields-event"></a>`t_review_event` | `t_review_event.sheet_id`、`t_review_event.event_key`、`t_review_event.indicator`、`t_review_event.kind`、`t_review_event.quantity`、`t_review_event.recognized_points`、`t_review_event.provider`、`t_review_event.evidence_ref`、`t_review_event.status`、`t_review_event.version` | 任务、事件和分数 |
| <a id="fields-line"></a>`t_review_line` | `t_review_line.sheet_id`、`t_review_line.indicator`、`t_review_line.ordinal`、`t_review_line.category`、`t_review_line.title`、`t_review_line.target`、`t_review_line.actual`、`t_review_line.method`、`t_review_line.weight`、`t_review_line.rule_text`、`t_review_line.provider`、`t_review_line.base`、`t_review_line.bonus`、`t_review_line.deduction`、`t_review_line.score`、`t_review_line.status` | 任务、事件和分数 |
| <a id="fields-cutover"></a>`t_review_cutover` | `t_review_cutover.id`、`t_review_cutover.activation_month`、`t_review_cutover.archive_batch`、`t_review_cutover.state`、`t_review_cutover.rule_version`、`t_review_cutover.check_summary` | 启用和恢复 |
| <a id="fields-legacy-fact"></a>`t_review_legacy_fact` | `t_review_legacy_fact.archive_batch`、`t_review_legacy_fact.month`、`t_review_legacy_fact.dimension`、`t_review_legacy_fact.user_id`、`t_review_legacy_fact.source_key`、`t_review_legacy_fact.facts`、`t_review_legacy_fact.ownership`、`t_review_legacy_fact.scope_basis`、`t_review_legacy_fact.adjustments`、`t_review_legacy_fact.attachment_refs`、`t_review_legacy_fact.display_fields` | 启用和恢复 |
| <a id="fields-legacy-result"></a>`t_review_legacy_result` | `t_review_legacy_result.archive_batch`、`t_review_legacy_result.month`、`t_review_legacy_result.dimension`、`t_review_legacy_result.user_id`、`t_review_legacy_result.scope_key`、`t_review_legacy_result.base_score`、`t_review_legacy_result.adjustment_score`、`t_review_legacy_result.final_score`、`t_review_legacy_result.detail_checksum` | 启用和恢复 |
| <a id="fields-write-request"></a>`t_review_write_request` | `t_review_write_request.actor_id`、`t_review_write_request.action`、`t_review_write_request.target_key`、`t_review_write_request.request_id`、`t_review_write_request.payload_digest`、`t_review_write_request.state`、`t_review_write_request.result_ref`、`t_review_write_request.created_at` | 写入与同步校验 |
| <a id="fields-coverage"></a>`t_review_coverage` | `t_review_coverage.workflow_type`、`t_review_coverage.run_id`、`t_review_coverage.cutoff_date`、`t_review_coverage.state`、`t_review_coverage.baseline_ref`、`t_review_coverage.difference_ref`、`t_review_coverage.checked_at` | 写入与同步校验 |
| <a id="fields-observation"></a>`t_review_observation` | `t_review_observation.workflow_type`、`t_review_observation.run_id`、`t_review_observation.danh`、`t_review_observation.fact_id` | 写入与同步校验 |

## 人员快照

月初名单包括所有已分配四类绩效角色的人员，以及研发部在职且未分配角色的非系统管理员。未分配者标待核，不按账号登录状态推定离职，不允许有待核人员时冻结整月。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 定义绩效角色、月度证据、结果版本和历史归档恢复约束。 |
| 1.0.1 | 2026-12-22 | 明确输入主键、切换及归档字段名，增加任务可定位的实体字段索引。 |
| 1.0.2 | 2026-12-22 | 补充写入去重、来源覆盖和批次观察关系，明确月度冻结及档案校验。 |
| 1.0.3 | 2026-12-22 | 补充人员快照纳入条件。 |
| 1.0.4 | 2026-12-23 | 记录提交锁、冻结差异和名单证据。 |
| 1.0.5 | 2026-12-23 | 补充 V31 的版本维度。 |

## 月度考核来源与月初证据（1.26.1）

V29 增加 t_review_source_guard（唯一 id=1），来源提交与核算、冻结的最终复核锁定同一行直至提交。t_review_rd_difference 以 month、task_id 去重，记录冻结后研发计划日、完成状态或责任人变化的首次发现时间 observed_at。t_review_oa_fact.source_title 保存可选同版原文标题，t_review_input.business_no 保存业务编号，原始来源键及对象权限不变。

V30 增加 t_review_roster_history，主键为 user_id、effective_month，记录观测部门、姓名、任职状态、入离职日期、管理员标记、可信标记和 UTC 观测时间。t_review_member 增加 roster_verified，department_id 可空，已固化人员不变。

## 月表规则版本（1.26.2）

V31 新增 t_review_sheet.rule_version（VARCHAR(64) NOT NULL DEFAULT 1）。迁移前各版均为规则 1。写入每张个人月表时显式记录当前核算使用的规则版本，发布成功后在同一事务同步 t_review_period.rule_version，既有月表保持原版本。已签或批准月表的保护检查包括规则版本。新版本失败时整批回滚。
