# 绩效调整数据模型

本文件为拟实施设计。以现有 V24～V31 为基础，字段名称为拟议契约，尚未创建迁移。参见[计分及发布契约](contracts/scoring.md)和[服务契约](contracts/web.md)。

## 1. 主体及关系

| 主体 | 现有载体与标识 | 业务含义 |
| --- | --- | --- |
| 制度与考核期间 | `t_review_cutover` 的状态和启用月 M，`t_review_period` 的 month、revision、version、cutoff_date、rule_version、source_watermarks、state | 月首日表示月份，revision 指向该月最新已发布结果，version 在冻结时也会变。revision 为 0 不视为已核算 |
| 应考人与个人月表 | `t_review_member(month,user_id)`、`t_review_sheet(month,user_id,revision)` | 名单使用月初记录。月表保存岗位、规则、状态、总分、签字、批准和个人 version。显示月初姓名及有权查看的工号 |
| 来源事实 | `t_review_input(month,revision,source_type,source_key)`、`t_review_owner`、`t_review_oa_fact` | 共享业务编号、标题、流程、计划日、完成日、负责人和来源状态。禁止直接写入个人修正 |
| 任务归属 | `t_review_task(sheet_id,input_id)` | 一个被考核人的一条去重依据，含 indicator、scope_reason。仅有效且原始逾期天数大于 0 才进入自动扣分清单 |
| 人工事项 | `t_review_event(sheet_id,event_key)` | 同一事项跨版沿用 event_key。指标、种类、次数、认定分、提供部门、依据和核实状态来自已有记录 |
| 分项 | `t_review_line(sheet_id,indicator)` | 该版基础分、奖励、扣分、实际得分、完成值和状态。属于计算结果，禁止直接手填 |
| 操作与审计 | `t_review_write_request`、`t_operation_log` 和下述变更记录 | 请求去重保存最小结果引用。操作日志只记必要定位信息。业务差异在受权历史中查看 |

**写权限与计分范围** 操作时取已生效的组长资格，复用 `ReviewAssignmentMapper.roleAt`。目标岗位取所选月发布的个人月表。系统管理员可以维护适用人员，支持组长仅支持组员，研发组长仅研发组员。不可把组长个人的计分范围当作维护范围。权限不写入来源记录或月表快照，按[授权契约](contracts/web.md#人员写入范围)实时重验。

**身份约束** 自动项业务键为（月、被考核人、指标、source_type、source_key）。OA 用准确流程码和来源单号 DANH，工单 BSCM04 仅计一次。研发用 RD_TASK 和任务内部 ID 的规范十进制字符串。不同流程同号、同单不同员工、同人跨月均不同。组长的 user_id 是被考核组长。多人归属只用于确定每人是否纳入。输入、事实、月表的自增 ID 均不能充当跨版业务键。

人工项业务键为（月、被考核人、指标、event_key）。跨版不使用 sheet_id 追踪事件。每人每月同一 event_key 不能跨指标复用，保留 ZERO: 前缀，删除后新增使用新键。提案限制同人同月仅一笔有效记录。未调整自动项和默认人工分不预生成变更行。

### 既有字段对照

下表按 [V24](../../prdmanage-backend/src/main/resources/db/migration/V24__review_period_and_cutover.sql)、[V26](../../prdmanage-backend/src/main/resources/db/migration/V26__review_roles_and_members.sql) 和 [V27](../../prdmanage-backend/src/main/resources/db/migration/V27__review_evidence_and_scores.sql) 核对存储约束。除标明可空外均非空。业务校验由服务执行，历史结构保持不变。月首日表示业务月，标识与并发版本在接口上使用十进制字符串。

| 既有字段 | 存储及业务约束 |
| --- | --- |
| `t_review_cutover.state` | VARCHAR(16)，DISABLED、PREPARING、ACTIVE。只有 ACTIVE 使用新旧月份分流 |
| `t_review_cutover.activation_month` | DATE，可空，有值时为月首。PREPARING 和 ACTIVE 必填 |
| `t_review_period.month`、`t_review_period.cutoff_date` | DATE，期间唯一，截止日位于该月内 |
| `t_review_period.revision`、`t_review_period.version` | BIGINT，非负，分别为发布版本与期间并发版本 |
| `t_review_period.rule_version`、`t_review_period.source_watermarks`、`t_review_period.state` | 依次为非空白 VARCHAR(64)、JSON 对象、VARCHAR(16)（PREVIEW、PENDING、READY、FROZEN） |
| `t_review_member.month`、`t_review_member.user_id` | DATE、BIGINT，联合标识月初应考人 |
| `t_review_sheet.month`、`t_review_sheet.user_id`、`t_review_sheet.revision`、`t_review_sheet.version` | DATE、BIGINT、BIGINT、BIGINT，前三列联合唯一，个人并发版本初值为 0 |
| `t_review_sheet.state`、`t_review_sheet.total` | VARCHAR(16)（READY、PENDING、FROZEN），DECIMAL(8,2) 可空且非负，待核不能用 0 补齐 |
| `t_review_sheet.self_confirmation`、`t_review_sheet.approval` | TEXT，可空。任一非空即保护已确认人员 |
| `t_review_input.month`、`t_review_input.revision`、`t_review_input.source_type`、`t_review_input.source_key` | DATE、BIGINT、VARCHAR(16)、VARCHAR(160)，四列联合唯一，来源类型和键精确匹配 |
| `t_review_input.state`、`t_review_input.overdue_days` | VARCHAR(16)（INCLUDED、EXCLUDED、PENDING），INT 非负。自动扣分行要求 INCLUDED 且天数大于 0 |
| `t_review_task.sheet_id`、`t_review_task.input_id`、`t_review_task.indicator`、`t_review_task.scope_reason` | 前两列为 BIGINT 联合主键并分别关联月表及输入，后两列均为 VARCHAR(32)，保留指标和入选原因 |
| `t_review_event.sheet_id`、`t_review_event.event_key` | BIGINT、VARCHAR(128)，联合主键。保留原事件键及 ZERO: 前缀约定 |
| `t_review_event.indicator`、`t_review_event.kind`、`t_review_event.status` | VARCHAR(32)、VARCHAR(32)、VARCHAR(16)。按[人工规则](contracts/scoring.md#3-人工事项和汇总)限定组合，真实事项 VERIFIED，明确零次 ZERO |
| `t_review_event.quantity`、`t_review_event.recognized_points` | INT 非负，真实事项须正数，ZERO 为 0。DECIMAL(8,2) 可空，仅书面表扬和提案按规定范围逐笔认定 |
| `t_review_event.provider`、`t_review_event.evidence_ref` | VARCHAR(200)、VARCHAR(512)，存储可空，真实事项均必填。新表单长度及存量长值兼容见[写入命令](contracts/web.md#写入命令) |
| `t_review_line.sheet_id`、`t_review_line.indicator` | BIGINT、VARCHAR(32)，联合主键 |
| `t_review_line.base`、`t_review_line.bonus`、`t_review_line.deduction`、`t_review_line.score` | DECIMAL(8,2)，均可空。依次为基础分、奖励、实扣和得分。加权项得分在 0 至基础分两倍之间，提案为 0 至 5 分 |
| `t_review_line.status` | VARCHAR(32)，核算写入 READY 或 PENDING，待核得分为空 |

## 2. 拟增结构

### 2.1 逐项变更历史 t_review_adjustment_change

只追加。每个成功的业务变更按受影响条目留一条历史，用该版差异记录作为修正或人工事项的操作依据。单次整组事件修改可含多行。原始明细留在各自版本，无需复制整月。

| 字段组 | 拟议列及类型 | 约束和用途 |
| --- | --- | --- |
| 标识 | `t_review_adjustment_change.id` BIGINT，`t_review_adjustment_change.month` DATE，`t_review_adjustment_change.user_id` BIGINT，`t_review_adjustment_change.indicator` VARCHAR(32) | 主键自增。引用当月应考人。月份为月首，指标限七种 |
| 业务对象 | `t_review_adjustment_change.source_type` VARCHAR(16)，`t_review_adjustment_change.source_key` VARCHAR(160)，`t_review_adjustment_change.event_key` VARCHAR(128) | 自动项要求来源两列有值且事件键空。人工项要求事件键有值且来源两列空。使用与原键相同的二进制比较规则，禁止截断 |
| 动作 | `t_review_adjustment_change.operation` VARCHAR(24)，`t_review_adjustment_change.origin` VARCHAR(16)，`t_review_adjustment_change.actor_id` BIGINT，`t_review_adjustment_change.changed_at` DATETIME(3)，`t_review_adjustment_change.request_id` VARCHAR(96) | SET、RESTORE、ADD、EDIT、REMOVE、ZERO、CLEAR_ZERO。来源为 LIST 或 SHEET。请求号来自已验权的操作，时间为 UTC |
| 生效版本 | `t_review_adjustment_change.from_revision` BIGINT，`t_review_adjustment_change.to_revision` BIGINT，`t_review_adjustment_change.cutoff_date` DATE，`t_review_adjustment_change.rule_version` VARCHAR(64) | 同月相邻版本。可凭月、员工及两版号查回前后月表。历史显示采用留存截止日与规则，不能套今天的日期 |
| 业务差异 | `t_review_adjustment_change.fixed_deduction` DECIMAL(8,2)，`t_review_adjustment_change.description` VARCHAR(500)，`t_review_adjustment_change.before_value` JSON，`t_review_adjustment_change.after_value` JSON | SET 必填非负核定值，RESTORE 和人工项为空。保留有关的原扣、核定、实际扣分、奖励、分项、总分或人工事件前后字段。新增前和删除后可为空。无总分时留空，不代填 0 |
| 批内归属 | 每行按该次实际变更键定位，关联 actor_id、request_id、to_revision、origin | 整组提交的分项和总分差按发布版本展示一次，不能按变更行叠加。说明和依据按业务访问权限保护，不进入普通日志 |

自动项变更唯一键建议为 `(month,user_id,indicator,source_type,source_key,to_revision)`，人工项为 `(month,user_id,indicator,event_key,to_revision)`。配合互斥非空校验，防止可空列破坏唯一性。按月及 to_revision 建索引用于加载当月最近历史，按员工与时间分页查看。人工 ZERO 与 CLEAR_ZERO 使用保留的事件键。操作人、业务键和旧版本由服务端取得，不能任意指定。

变更说明按[整组审计约定](contracts/web.md#整组变更与审计)保存。删除时 description 记录本次删除原因，before_value 留存原事件及原说明，after_value 为空。旧请求缺原因时明确标识缺失，禁止推断人为理由。跨规则或来源刷新时由快照保留前后实际截止日、规则及同一新输入下未应用事件差异的分项和总分，表列截止日和规则指新版本。整组差额按版本展示一次。请求回执保存版本和定位引用，明细和分差按当下授权重读。

### 2.2 版本内归属与显示

- `t_review_task` 追加可空 `t_review_task.adjustment_change_id` BIGINT 和 `t_review_task.effective_deduction` DECIMAL(8,2)。前者引用本条最近 SET 或 RESTORE。后者在新版本有效任务上保存本版实际扣分，检查非负。原始扣分由本版逾期天数乘 0.5 唯一确定。旧行无引用且实际扣分为空时按原值读，数值 0 必须保留。异常行不参与计算。
- `t_review_event` 追加可空 `t_review_event.adjustment_change_id` BIGINT 和 `t_review_event.description` VARCHAR(500)。既有 `t_review_event.version` 为 BIGINT 非空，初值 0。仅 `ReviewSheetMapper.create` 负责跨版复制，每个候选版只复制一次，保留事件键、说明、指针和事件版本。`ReviewEventMapper` 只在候选版对差异行增改删。增改事件关联新历史。删除仅去掉候选版事件，历史保留 before_value。旧事件缺说明或操作者时明确显示“历史未记录”，不猜测创建人。
- 每次核算批量取截至前一已发布版的最近自动变更，按精确业务键合并本次修正。最近是 RESTORE 时不再使用旧 SET。对本版有归属的任务保留对应引用，按本版原值重新限制实扣。来源消失、改派或不再逾期时不在当期扣分行显示，保留原人历史，不把修正转给新负责人。若同月同人同任务重新满足条件，按此键最近有效决定处理。跨月从原始扣分开始。
- 变更、计分和引用同一事务提交。先准备差异与候选版结果，产生变更记录后绑定候选任务或事件。重算产生新结果但无人为变更时沿用原引用，不制造人工操作。恢复行显示未修正和恢复轨迹。历史查询以每一版固化的事实及引用为准。对没有保存旧截止日的迁移前记录仅展示可验证值。
- 自动项最终扣分采用非负十进制，精度按现有计分字段最多两位小数。提交时不得超过当前原扣分，重算时以原扣分为上限。人工事件复用既有限制，详见[计分契约](contracts/scoring.md)。服务端复核引用与月、用户、指标及稳定键一致。指针建索引并关联历史主键，历史不跟随删除。

## 3. 生命周期

| 条目或期间 | 变更 | 结果 |
| --- | --- | --- |
| 自动原扣分 | 首次核定或再编辑 | 固定本人本月最终扣分，0 为免扣，仍可检索 |
| 已核定 | 恢复、原扣下降或不再入选 | 恢复跟随原值，下降按上限计算，不再入选时停止本期计分 |
| 无人工记录 | 按月核算 | 规则 2 计默认分，规则 1 沿用严格口径。均不伪造 ZERO |
| ZERO | 确认后登记真实事件 | 同版撤销 ZERO 并登记事件，不允许并存 |
| 已有人工记录 | 编辑、删除或月表整组保存 | 只改差异，不丢失同指标其他事件。删除最后一笔回到无记录状态。明确核实零次仍由月表单独办理 |
| 期间可写 | 个人未签批且有适用岗位 | 经人员和原单范围校验后允许调整，其他员工待核不阻断目标员工 |
| 已签字、已批准、已冻结或启用前归档 | 任何受保护写入 | 拒绝，不改历史。普通反馈改了个人版本也须刷新 |

## 4. 迁移与恢复

下一个空闲 Flyway 号当前为 V32。先建变更历史，再给关联任务和事件追加可空字段及索引。既有 V24～V31 文件、历史业务单、旧调整表和旧版分数保持原样。迁移前后按月、版本、岗位对比人数、记录数、分项合计、总分空值、签批与冻结状态。补齐[对象模型](../../design/model.md)和[数据库设计](../../design/数据库设计.md)的正式版本记录与约束。

在独立空库和 V31 副本各试一次。MySQL 结构变更可能部分完成，失败时先对照已执行 DDL 与迁移记录，未经核对不得修改迁移历史。新增调整写入后旧包不理解实际扣分。回退时停写、保存增量证据，在独立目录还原同批库、应用、配置和文件，核对新增业务的保留或重放安排后再切换。详见[验收指南](quickstart.md)。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 确定逐人逐单修正、事件沿用、业务历史及迁移边界。 |
| 1.0.1 | 2026-12-23 | 按现有迁移逐项定义字段，明确事件复制、差异快照与删除追溯。 |
