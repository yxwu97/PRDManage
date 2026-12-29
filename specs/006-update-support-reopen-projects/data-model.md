# 006 数据模型与状态约束

**版本** 1.0.2　**日期** 2026-12-29　[计划](plan.md) · [技术决策](research.md) · [接口](contracts/support.md)

下列新增项为设计。现有数据库基线 V36。日期为上海业务日，事件时间存 UTC。对外 ID、记录版本、月表修订号均为十进制字符串，规则编号是独立字符串。

## 一、身份和权限

| 对象 | 主键与关系 | 约束 |
| --- | --- | --- |
| 四类技术支持 | t_presales_support.id ↔ t_presales_oa_source.support_id。来源唯一键 (t_presales_oa_source.workflow_type, t_presales_oa_source.danh)，业务唯一键 (t_presales_support.workflow_type, t_presales_support.support_no) | COM04、SER01、BSAL05、SER02 跨流程同号互不覆盖。来源单号和业务编号分别保留 |
| 工单与运维 | t_issue.id ↔ t_issue_oa_source.issue_id，来源 t_issue_oa_source.danh 唯一，复用 t_issue.version | 关联来源即 BSCM04，两个菜单共用 ID、版本、范围及操作历史 |
| 来源与人员 | t_presales_oa_source.raw_rows、t_presales_oa_source.content_hash、t_presales_oa_source.mapping_values、t_presales_support_participant.role 中的 OWNER、t_presales_support.proposer_missing | 查真实来源判只读。未提供申请人不产生人员权限。无来源存量除第二节两类预计日期外保留原权限，禁止转成 OA 单 |

清单和详情均投影布尔值 hasOaSource。工单对应 IssueTypes.Summary.hasOaSource、IssueTypes.Detail.hasOaSource，其他四类对应 PresalesTypes.Summary.hasOaSource、PresalesTypes.Detail.hasOaSource。详情展开清单时同名字段只输出一次。先校验模块、数据范围及对象可见性，再锁定原单、复查来源和版本。关联写按原事务锁序处理，不先改关系再拒绝。业务主键、流程和关联来源不接受客户端替换。保留已有评论、附件和状态历史。身份异常的来源关联拒绝人工写并记录异常。

## 二、预计完成日期与迁移

建议下一版 Flyway V37，实施前复核序号。不给既有脚本改校验和。拟增三列，列注释与数据库查看元数据同步更新。

| 表 | 拟增字段（全名及类型） | 用途与不变量 |
| --- | --- | --- |
| t_presales_support | t_presales_support.legacy_expected_completion_date DATE NULL | 仅升级时保存两类来源单原有非空业务日期，仅供受控追溯，不参与当前读模型 |
| t_review_oa_fact | t_review_oa_fact.expected_state VARCHAR(16) NULL | 两类新事实记录日期依据。旧事实与其他流程为 NULL。禁止按旧 plan_on 是否等于申请日加七天猜来源 |
| t_review_cutover | t_review_cutover.expected_from_month DATE NULL | 允许空或每月 1 日。首次正常 Web 启动在调度与请求开放前，锁定 t_review_cutover.id=1 仅空值写入当月首日，记录审计并更新 t_review_cutover.version。迁移、测试工具和重启不重设，不切换 t_review_cutover.state、不改原 t_review_cutover.activation_month |

停写且已备份后迁移。按来源外键和两侧相同的 SER01/SER02 逐行核对，异常关联先报告。将旧非空 t_presales_support.expected_completion_date 原样留入历史列并清空业务列，更新被改记录的 t_presales_support.version 与 t_presales_support.update_time，核对迁移计数、旧值及原有操作历史。旧白名单没有该字段，旧 t_presales_oa_source.mapping_values 中的 mapping_values.expectedDate 不作可信依据。无来源手工记录的物理旧值、另外三类、要求完成日、申请日、节点、已发布月表及历史事实不改。保留原 V15 索引，按筛选执行计划评估范围查询。 对无来源 SER01、SER02 只在历史追溯中保留物理原值，当前查询投影为空。预计日范围、逾期、计数、导出、统计和月考使用同一有效日期。普通保存省略该字段时保留旧值，显式人工填改或清空则拒绝。

### 同一单据的合并

按流程和 OA.DANH 聚合，字段名大小写归一后判断 OA.YUJWCRQ，先检查同键或多行矛盾。保留字段是否存在，空串去空白。遵循[同步契约](contracts/support.md)的日期格式。

| 本次证据 | 业务列和 mapping_values.expectedDate | 新事实 t_review_oa_fact.expected_state 与 t_review_oa_fact.plan_on |
| --- | --- | --- |
| 唯一合法日期，允许重复 | 直接采纳，与历史人工值无关 | VALUE，真实日期 |
| 键明确出现且所给值均为 null 或空白 | 清空，保留变更前日期 | CLEARED，空 |
| 缺键 | 延续上次可信 OA 日期，无则空 | 已有日期为 CARRIED 并存该日，否则 MISSING 且为空 |
| 非法日、不同日期或有值与显式空并存 | 保留最近仍有效的 OA 日期并提示异常 | INVALID。有有效日则 plan_on 为该日，保留其他条件下的正常计分。无有效日则为空，按来源冲突处理 |
| 失败、未覆盖、未返回该单 | 不写空值，不凭缺席删除 | 不为该单伪造观察 |

沿用来源映射记录可信基线和最后一次判定，缺键不得重新启用历史人工值。日期写入覆盖 SER01 旧分支和既有历史关闭单，保留其他冻结字段规则。内容摘要区分键缺失、明确空和值，事实摘要包含状态及有效日。每张单据的事务内提交业务值、来源、参与人、变更前后值及观察。相同内容重试不重复递增业务版本，单次修改至多加一。保留申请人缺失标志和已有映射属性。 只有 VALUE 能建立新基线。CARRIED 和带日期的 INVALID 延续可信值，CLEARED 令此前的基线失效。INVALID 本身不能覆盖节点、负责人或完成证据的独立异常。补采若无法区分是否有可沿用基线，要求重同步。

## 三、月考事实与历史重放

1. t_review_observation.workflow_type、t_review_observation.run_id、t_review_observation.danh 共同确定观察，t_review_observation.fact_id 指向不可变的 t_review_oa_fact，依据 t_review_oa_fact.digest 判断复用。按截止日最后成功批次选取，同一事实可被后续观察复用，乱序旧批不得覆盖。仅对 SER01、SER02 启用新解释。旧事实 t_review_oa_fact.expected_state 为空时新口径忽略 t_review_oa_fact.plan_on 并取空，历史口径仍读原版。对新事实，INVALID 且 plan_on 有值时仅预计日异常不使任务转为来源冲突，继续用该日期判断延期。INVALID 无值时保留来源冲突，不作为正常缺日期任务。有效补采只按可核验快照重建缺失观察，无法还原时要求重新同步。
2. ReviewPeriodService 先按既有配置得到基础规则 1 或 2。考核月达到 expected_from_month 时新核算分别选 1E 或 2E，继承对应基础规则的来源完整性和人工事项策略。已存扩展版不降级。未正式启用不启动正式核算。历史展示、签批及冻结校验按已发布 t_review_period.rule_version、t_review_sheet.rule_version、t_review_period.revision、t_review_sheet.revision 和快照取数，不改历史摘要。
3. SER01 工作节点 05D 含图书别名，完成节点 06 或 00，完成日取 SER01.TJRQ05D。SER02 工作节点 05，完成节点 08 或 00，完成日取 SER02.TJRQ05。t_review_oa_fact.node_name 沿用完整节点名匹配，t_review_oa_fact.completed_at 保留完成证据时间。先判断未分配、冲突、缺完成证据、上月已完成及归属不明。其余流程保持原逻辑。
4. 对符合条件的两类空日期单，t_review_input.state 保存 INCLUDED、t_review_input.planned_on 为空、t_review_input.completed_on 依实际、t_review_input.overdue_days 为 0，t_review_input.reason 标示“OA 未提供预计完成日期，不判延期”。t_review_task.effective_deduction 为 0，t_review_task.adjustment_change_id 为空。无延期的版本不删除历史决定，也不自动生成恢复原扣操作。再次逾期时从截至原发布版的决定历史中按月、被考核人、分项、来源流程与单号查询最近决定，不限于前一版的关联。SET 恢复原决定引用，实扣取最新原扣与核定额的较小值。RESTORE 或无决定时按最新原扣，不回退到更早 SET。组长和组员分别取本人决定。
5. 每人按原归属、组长按组去重，键为流程和来源单号。N 为全部有效技术支持单数，C 为当月完成数，D 为可判延期数。完成率为 C/N，N 为零时显示无样本。单量奖为 min(5, floor(max(0,N−30)/5))。D 大于零且可判项实扣合计为零时无逾期奖为 5，否则为 0。有日期按完成日或截止日减预计日，负天数归零，每天原扣 0.5。保留现有实扣、权重和上下限，完成率不另加分。
6. 预览、自动比较、核算、最终验证使用同一目标规则与 t_review_period.cutoff_date。复用 t_review_source_guard、t_review_period.version 校验和签批指纹。在同一事务发布 t_review_period、t_review_sheet、输入、分项、扣分依据。触及受保护成绩时撤销整次变更并提供原因，保持上个已发布版。日期异常和正常无日期分别解释。 升级前和最终锁内分别检查。签字或批准人员的规则编号参与保护指纹，金额相同也不能忽略变更。命中时整月停止本次发布，按权限显示阻断原因，保留已发布版本和旧规则，不自动撤签。

## 四、项目状态

t_rd_project.id、t_rd_project.project_no、t_rd_project.parent_id 和 t_rd_task.project_id 维持原关系。复用 t_rd_project.status、t_rd_project.version、t_rd_project.start_date、t_rd_project.actual_end_date、t_rd_project.archived_at 及祖先有效归档判断。

| 动作 | 条件及结果 |
| --- | --- |
| 更新资料 | 有编辑权、可见、版本一致、未直接或继承归档。允许 CLOSED 维护常规字段，不隐式重开，不改起止事实、编号及层级 |
| REOPEN | CLOSED → IN_PROGRESS。祖先链无已完成上级，原开始日不变，当前实际结束日清空 |
| 录入任务 | 按项目状态、任务权限和既有校验，旧任务状态不随项目改变 |
| CLOSE | 沿用子项目已关闭、任务完成或取消约束，成功时实际结束日为本次上海业务日 |

在树保护锁内按 ID 顺序取得自身和祖先锁，复核版本，每次成功写只增一版。t_operation_log.change_summary 留存对象、动作、前后状态、起止日期和版本，重开前保留历史完成日。归档、恢复、移动、成员、批量导入、任务状态机不放宽。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 定义来源只读、日期迁移、月考规则版本与研发项目状态。 |
| 1.0.1 | 2026-12-29 | 补齐任务引用的来源、月考与项目字段全名，明确详情展开时同名标记只输出一次。 |
| 1.0.2 | 2026-12-29 | 明确异常日期与可信基线、手工单历史值投影、同月核定恢复和签批指纹检查。 |
