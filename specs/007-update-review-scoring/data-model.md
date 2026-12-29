# 007 月度考核数据模型

**版本** 1.0.1　**日期** 2026-12-29

[规格](spec.md) · [技术决策](research.md) · [项目对象模型](../../design/model.md) · [数据库设计](../../design/数据库设计.md)

## 月份和版本

业务日取上海时区，月份存首日，对外使用 YYYY-MM，审计时间点按 UTC 处理。核算规则版本、月表版次和乐观锁版本分别承担不同职责。

| 记录 | 关键字段及关系 | 约束 |
| --- | --- | --- |
| t_review_cutover | scoring_from_month、version | [V38](../../prdmanage-backend/src/main/resources/db/migration/V38__review_scoring_month.sql) 仅增加可空月首日和约束。正常 Web 启动首次登记时锁定、校验、递增版本并记录 ENABLE_SCORING_V3。已登记月份与配置不符时拒绝变更。 |
| t_review_period | month、revision、version、rule_version、state、cutoff_date、source_watermarks | revision 指向本月已发布批次，version 控制期间并发。规则 3 适用于已授权生效月起的核算。查询按快照解释原规则 1、2、1E、2E 或 3。 |
| t_review_role、t_review_assignment、t_review_member | 角色字典、按 effective_month 生效的人员分配、按 month 和 user_id 记录的当月 role_id、in_roster | 以本期有效名单选人，未明确岗位者保留待核。复核历史时用历史发布的角色。 |
| t_review_sheet | id、month、revision、user_id、role_id、rule_version、version、state、total、self_confirmation、approval | 一人一月一版一表，version 单独核对个人写入。保留旧版月表及其关联明细。 |
| t_review_line | sheet_id、indicator、base、weight、bonus、deduction、actual、score、status、rule_text | 按表和指标定位。保存奖扣、最终得分及说明。组长的两项任务奖扣来自本人，最终分取平均。 |

### 个人总分与待核

规则 3 核算时，`t_review_sheet.total` 是可空的个人总分。ReviewRevisionMapper.scoreLines 先核实名单，再逐项汇总。岗位未明确、本人名单待核或任一适用分项无结果时，个人表为 PENDING，total 为 NULL，不能以零或已算项小计替代。已计算出的分项仍可按权限展示。组长参与人某项个人分为空时，该项平均待核，不将该人按零分计入或排除。

就绪时，个人表为 READY，按下表累计实得。实际零分为数值 0。无人工事项、有效任务缺计划日或仅有 OA 待核提示均不会单独导致个人总分为空。`t_review_period.state` 描述整月状态，其他人员未就绪不会清空已就绪者的个人总分。既有冻结结果沿用原快照。

## 岗位权重与分项

| 绩效角色 | SUPPORT | RD | STANDARD | TRAINING | MANAGEMENT | CUSTOMER | PROPOSAL |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| SUPPORT_MEMBER 支持组员 | 50 | 20 | 15 | 5 | 不适用 | 10 | 额外 |
| SUPPORT_LEAD 支持组长 | 50 | 20 | 10 | 5 | 5 | 10 | 额外 |
| RD_MEMBER 研发组员 | 20 | 50 | 15 | 5 | 不适用 | 10 | 额外 |
| RD_LEAD 研发组长 | 20 | 50 | 10 | 5 | 5 | 10 | 额外 |

各岗位基础合计 100。总分累加适用指标最终分与提案实得，不另取整、不设百分上限。组员旧人员管理记录保留查询和审计，不生成新管理分。

## 任务来源和归属

OA 由 t_review_oa_fact 关联 t_review_observation，取成功同步的有效观察。五类均将 00结束 视作完成，其他明确未分配节点排除。研发数据取本系统 t_rd_task 和负责人关系。

| 来源 | 处理中 | 完成（另含 OA 的 00结束） | 计划字段 | 完成字段 |
| --- | --- | --- | --- | --- |
| COM04 | 02任务确认与处理 | 03检查确认 | JIHUAWCRQ | TJRQ02 |
| BSAL05 | 06软件处理 | 07软件归档、08到货验收 | JIHRJDZRQ | TIJSJ |
| BSCM04 | 04问题处理 | 05归档确认 | YUJWCRQ | SHIJWCRQ |
| SER01 | 05D工程师处理，含图书 | 06任务关闭 | YUJWCRQ | TJRQ05D |
| SER02 | 05工程师现场处理 | 08任务关闭审批 | YUJWCRQ | TJRQ05 |
| RD_TASK | NOT_STARTED、IN_PROGRESS、ON_HOLD | COMPLETED | planned_end_date | actual_end_date |

- t_review_input 按 month、revision 保存 source_type、source_key、fact_id、planned_on、completed_on、state、reason、overdue_days。t_review_owner 表达多责任人。t_review_task 通过 sheet_id 和 input_id 绑定到个人指标，保留 scope_reason、effective_deduction、adjustment_change_id。
- 每人每项按来源类型及来源键去重，多人共担各算完整一单。仅计本月截至统计日完成及仍未完成的有效任务。缺计划日时，完成量有效，延期天数为零。售前、售后按可信预计日期及 expected_state 判定，不套用申请日加七天或旧人工日期。
- 缺关键节点、完成证据或责任人存在冲突等按来源判定待核并说明原因。OA 待核只提示，不混入有效量或阻断正式成绩。研发任务待核、名单异常及签批限制沿用原有检查。

### 预计日期采信

`t_review_oa_fact.expected_state` 为可空的 VARCHAR(16)。[V37](../../prdmanage-backend/src/main/resources/db/migration/V37__support_expected_dates.sql) 仅允许 SER01、SER02 使用下列五个非空值。依据 [OaExpectedDate](../../prdmanage-backend/src/main/java/com/prdmanage/common/OaExpectedDate.java) 解析同一单据的 YUJWCRQ，上一可信值只取仍有效的 OA 日期。以下按规则 3 解释，其他节点、责任人及完成时间条件仍须满足。

| 状态 | 来源情况 | 本次采用的计划日期 |
| --- | --- | --- |
| VALUE | 明确提供有效日期，多行日期一致 | 本次 OA 日期。 |
| CLEARED | 明确提供空值或空白，未同时提供日期 | 清空日期，后续缺字段不得恢复清空前的值。 |
| MISSING | 未提供字段且无可信旧值 | 缺计划日。 |
| CARRIED | 未提供字段且仍有可信旧值 | 沿用上一可信 OA 日期。 |
| INVALID | 格式、类型、日历日期无效，多值冲突或同时提供日期与清空信号 | 有可信值时沿用并提示异常。无可信值时来源待核，不作为有效任务计量或扣分。 |
| SQL NULL | 旧事实未记录采信状态，或属于其他流程 | 两类服务流程不采信旧推算或人工日期，按缺计划日处理。其他流程仍用各自字段。 |

对其余条件有效的完成任务，缺计划日只计 N，不计 M，不扣延期分。采用可信日期时计 N 和 M，并按该日期判断延期。来源待核不计 N、M 或 D。历史版本读取原依据，不据此改写。

## 个人与组长的计算顺序

1. 每单逾期区间从计划日次日与月首中的较晚者起，至本月完成日或未完成任务统计日止，两端均计，空区间计零。按自然日每天 0.5 分，暂停照扣。原扣等于天数乘 0.5。按人核定的实扣在零至原扣之间，可恢复。调整一位责任人不连带另一位。
2. 按个人及指标汇总 N（有效完成量）、M（其中有有效计划日的完成量）、D（含未完成单的实扣合计）。用十进制累计，满足 0 ≤ M ≤ N。未完成单不贡献 N 或 M。
3. `tier(x) = min(5, floor(max(0, x - 30) / 5))`。50 分项奖励为 `tier(N) + (D == 0 ? tier(M) : 0)`。20 分项奖励为零。个人分为 `floor(min(2 × 基础分, max(0, 基础分 + 奖励 - D)))`。免除全部扣分后重新判断第二档资格。
4. 两个任务指标分别计算。组长参与人集合为本人及当版所有同类组员，含无任务者，不按小组拆分，排除其他组长。对已取整个人分求算术平均后向下取整。只有本人时取本人个人分。组长最终分不回流到平均输入。例，49、52、56、50 得 51。平均依据按同版参与人和个人分还原，受[查看权限](contracts/reviews.md)控制。仅在该指标来源完整可见且绩效范围为全部时返回平均明细，其他情况见[权限矩阵](plan.md#组长依据的查看与验收)。人工项只看本人。

## 人工事项

t_review_event 的 sheet_id 与 event_key 联合标识当版事项。跨版沿用业务键，保留 kind、quantity、recognized_points、provider、evidence_ref、description、status 和 adjustment_change_id。一次保存单项最多 500 条。真实事项 VERIFIED 与明确零次 ZERO 互斥。无事项按基础分或提案零分处理，无须先确认零次。

| 指标 | kind 与分值 | 校验 |
| --- | --- | --- |
| STANDARD | VIOLATION 每次 −3 | 自首次起扣 |
| TRAINING | PLANNED 0、EXTRA +2、MISSED −5 | 按次数 |
| MANAGEMENT | VIOLATION 每次 −2 | 仅组长适用 |
| CUSTOMER | GENERAL −1、SERIOUS −2、MAJOR −5、PRAISE +2 至 +5 | 内外投诉同标，终端客户书面表扬逐项认定并写明原因，附件可选 |
| PROPOSAL | PROPOSAL 单笔 0 至 5 | 保留逐笔原分及合计，月实得最多 5，编辑或撤销后重新封顶 |

固定分值事项次数为正整数，不传认定分。表扬与提案单笔次数为 1，认定分最多两位小数。普通人工项按基础加奖减扣，限制在零至两倍基础分，不取整。例，2.5 分表扬对应 12.5 分，三笔提案 2、2、3 原始合计 7，实得 5。

## 发布与保护

- 自动刷新与手动核算共用核算服务。核验来源水位、截止日、名单和版本，输入变化时重取或拒绝旧请求。t_review_source_guard 协调来源写入，t_review_refresh 和对应日志记录刷新结果。相同有效快照的自动检查避免无效升版。
- 核定与人工写入由 t_review_write_request 去重，t_review_adjustment_change 留存前后值、原因和版次。个人和关联组长在同一事务发布，失败整体回滚。撤销保留旧记录。
- 名单或数据冲突按原规则产生待核，满足条件后可就绪。已签字或批准者的成绩、依据及组长参与贡献受保护，即使均分不变也检查。切换规则碰到受保护结果时暂停，自动刷新报告 RULE_PROTECTED。冻结后禁止写入。更早月份仅列影响，本次不发起历史核算。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 记录月度快照、来源归属、分项精度、平均参与人、人工事项及保护条件。 |
| 1.0.1 | 2026-12-29 | 明确售前售后预计日期五种采信状态及空值处理、个人总分空值和平均明细可见条件。 |
