# 技术支持数据模型

本文件是增量设计。当前数据库仍为 V22。字段命名为实施建议，原有业务字段和审计历史继续保留。

## 记录与关系

| 实体 | 标识和关键字段 | 约束及生命周期 |
| --- | --- | --- |
| 支持记录 t_presales_support | id、workflow_type、support_no、title、status、version、proposed_by、proposer_missing、proposed_on、关联、三类完成日期及正文 | 类型仅 COM04、SER01、BSAL05、SER02，创建后不可改。编号按类型唯一，保留原二进制排序。标题 1–200 字，编号 1–64 字 |
| 参与人、流转、附件 | 既有 t_presales_support_participant、transition、attachment 均以 support_id 关联 | 一对多。保留 OWNER、REVIEWER、ASSISTANT，附件仍按用途认领，禁止跨记录借用 |
| 支持来源 t_presales_oa_source | support_id、workflow_type、danh、原始行、摘要、上次应用值、映射版本、待维护原因 | 每条支持最多一个来源。类型与主记录一致，按 (workflow_type,danh) 唯一。手工记录无来源，不能按同号自动绑定 |
| 同步配置 t_presales_oa_sync_config | id、workflow_type、enabled、endpoint_url、start_date、timeout_seconds、version | 一个类型一份，保留 id=1 的 SER01，解除单例限制，新增三份默认停用。保存校验端点白名单和 5–600 秒超时 |
| 批次与失败 | t_presales_oa_sync_run 增加 workflow_type，保留 id、配置快照、操作者、状态及计数。t_presales_oa_sync_failure.run_id 指向批次 | 同类型最多一个活动批次。快照不可串用，失败归属由父批次确定。旧快照缺类型时只解释为 SER01 |
| 工单及工单来源 | t_issue.id 与 t_issue_oa_source.issue_id 对应 | 来源存在且通过工单权限的原记录构成运维清单。编号、版本、状态、附件、历史均由工单维护，支持表不保存副本 |
| 清单状态 | 当前用户、本次访问、tab、查询草稿、已应用条件、排序、页码、每页条数、返回地址 | 仅保存在客户端，退出登录清除。勾选、打开的抽屉和未完成请求不跨类型恢复 |

## 约束与事务

- 四种支持类型统一使用原全局主键。支持表增加 (id,workflow_type) 唯一键，来源用对应复合外键约束同类型，保留原 support_id 唯一性。新增类型字段非空并限制枚举。保留手工编号生成和原 SER01 编号，按类型检查撞号。
- 清单优先评估 (workflow_type,update_time,id) 及 (workflow_type,status,update_time,id) 索引。来源查询走类型与单号唯一键，工单存在性检查走来源主键，批次按类型、状态和 id 查询。用实际查询计划核验，避免为每个筛选复制索引。
- 单条流转沿用 PresalesTransitions。未分派 → 分派 → 处理中，处理中 → 解决 → 已解决，已解决 → 退回 → 处理中，或已解决 → 关闭 → 已关闭。分派校验人员，解决校验方案，退回校验原因。编辑改状态、历史修正、批量标志和 OA 归档分别沿用对应校验，旧售前历史修正限 SER01。
- 读写先查操作权限和数据范围，再核验类型、版本。按 id 稳定排序加锁，批量先校验全部目标再写。过期或越界整批失败，合法但不适用的状态按原规则跳过。事务内更新版本、流转、关联与审计。运维操作由原工单服务执行。
- 同步按单提交，业务、来源、关联和成功计数同事务，失败另记。人工变更与上次应用值比较，冲突保留人工值；相同摘要重放不新增单据或流转。并发唯一冲突重新读取同类型来源，不能占用另一类型或手工单。
- 业务日按 Asia/Shanghai，事件按 UTC。对外 ID、版本为十进制字符串。审计保留类型、目标、操作者、动作与结果，不输出敏感正文或凭据。

## 升级和恢复

1. 在目标分支确认最新 Flyway 号，使用下一空号，不改 V13/V15。暂停同步及写入，记录各表行数、编号、未完批次和统计样本，备份数据库、私有文件及版本配置。
2. 先加列并将全部历史支持、来源、配置和批次回填 SER01，含无来源手工记录。不重算旧摘要，不重写原始单号。核对孤儿、类型不一致和重复后再调整唯一键、外键与非空约束。新增配置继承受控端点和日期初值，启用前单独核对。
3. 空库与 V22 副本均执行迁移并验证。原 SER01 数量、id、编号、附件、历史和统计应完全一致。工单及其 OA 来源无迁移写入。核对原待处理批次恢复及重放。
4. MySQL 结构变更失败须停止切换。新类型写入后旧程序可能混读且无法恢复旧全局唯一键。冻结写入，保存增量证据，恢复同批数据库、私有文件、配置和原应用，在隔离环境核对增量补录与恢复结果后再开放，禁止直接降级程序或删除新类型。
5. 实施变更同批更新[对象模型](../../design/model.md)、[数据库设计](../../design/数据库设计.md)、[详细设计](../../design/详细设计.md)和 schema-descriptions.json，递增文档版本并追加修订。

## 任务字段索引

下列名称对应上文“记录与关系”和“约束与事务”，用于从任务定位同一组约束。清单状态使用逻辑字段名。索引不新增业务字段或改变验收口径。

| 实体字段 | 对应约束 |
| --- | --- |
| <a id="fields-1"></a>`t_presales_support.id`、`t_presales_support.workflow_type`、`t_presales_support.support_no`、`t_presales_support.title`、`t_presales_support.status`、`t_presales_support.version`、`t_presales_support.proposed_by`、`t_presales_support.proposer_missing`、`t_presales_support.proposed_on` | 支持记录的标识、类型、编号、标题、生命周期、并发和提出信息 |
| <a id="fields-2"></a>`t_presales_support.required_completion_date`、`t_presales_support.expected_completion_date`、`t_presales_support.actual_completion_date`、`t_presales_support.update_time` | 要求、预计、实际完成日期分别保存，更新时间用于稳定排序；日期解释见 [OA 契约](contracts/oa.md) |
| <a id="fields-3"></a>`t_presales_support_participant.support_id`、`t_presales_support_participant.role` | 参与人归属和角色，见记录与关系 |
| <a id="fields-4"></a>`t_presales_support_transition.support_id` | 状态历史按原记录归属 |
| <a id="fields-5"></a>`t_presales_support_attachment.support_id`、`t_presales_support_attachment.purpose` | 附件按原归属和用途认领 |
| <a id="fields-6"></a>`t_presales_oa_source.support_id`、`t_presales_oa_source.workflow_type`、`t_presales_oa_source.danh` | 来源与支持的复合归属及单号唯一性 |
| <a id="fields-7"></a>`t_presales_oa_source.raw_rows`、`t_presales_oa_source.content_hash`、`t_presales_oa_source.applied_values`、`t_presales_oa_source.mapping_version`、`t_presales_oa_source.mapping_values`、`t_presales_oa_source.pending_customer`、`t_presales_oa_source.pending_conflict`、`t_presales_oa_source.reviewed_hash` | 来源行、摘要、合并基线、待维护原因和核实结果，见约束与事务 |
| <a id="fields-8"></a>`t_presales_oa_sync_config.id`、`t_presales_oa_sync_config.workflow_type`、`t_presales_oa_sync_config.enabled`、`t_presales_oa_sync_config.endpoint_url`、`t_presales_oa_sync_config.start_date`、`t_presales_oa_sync_config.timeout_seconds`、`t_presales_oa_sync_config.version` | 按类型配置、启用状态、地址、起始日、超时和并发控制 |
| <a id="fields-9"></a>`t_presales_oa_sync_run.id`、`t_presales_oa_sync_run.workflow_type`、`t_presales_oa_sync_run.config_snapshot`、`t_presales_oa_sync_run.started_by`、`t_presales_oa_sync_run.status`、`t_presales_oa_sync_run.stage` | 批次归属、快照、发起人、运行状态与阶段 |
| <a id="fields-10"></a>`t_presales_oa_sync_run.raw_row_count`、`t_presales_oa_sync_run.total_count`、`t_presales_oa_sync_run.created_count`、`t_presales_oa_sync_run.updated_count`、`t_presales_oa_sync_run.unchanged_count`、`t_presales_oa_sync_run.failed_count`、`t_presales_oa_sync_run.pending_count` | 按批次统计输入、业务单量和处理结果 |
| <a id="fields-11"></a>`t_presales_oa_sync_failure.run_id` | 按父批次定位失败明细 |
| <a id="fields-12"></a>`t_issue.id`、`t_issue.version`、`t_issue.status` | 两个入口共用同一工单标识、版本与状态 |
| <a id="fields-13"></a>`t_issue_oa_source.issue_id` | 按原工单主键判定来源 |
| <a id="fields-14"></a>`清单状态.当前用户`、`清单状态.本次访问`、`清单状态.tab`、`清单状态.查询草稿`、`清单状态.已应用条件`、`清单状态.排序`、`清单状态.页码`、`清单状态.每页条数`、`清单状态.返回地址` | 清单状态的隔离与恢复范围，见记录与关系 |

## 提出人补正

新增支持流程缺少申请人时正常导入，显示“来源未提供”。proposer_missing 为真时，技术占位人不参与提出人权限推导、筛选和人员统计。有权编辑者可补正，提交有效人员后清除标记。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 定义支持类型、工单引用、同步约束和恢复流程。 |
| 1.0.1 | 2026-12-22 | 为任务清单补充可定位的实体字段索引。 |
| 1.0.2 | 2026-12-22 | 登记申请人缺失标记、权限排除和补正。 |
