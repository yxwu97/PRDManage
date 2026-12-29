# 数据模型与状态约束

**版本** 1.0.3　**日期** 2026-12-24　[实施计划](plan.md) · [同步契约](contracts/oa-schedule.md) · [月考契约](contracts/reviews.md)

以下名称为拟定逻辑模型，供实现时编写增量迁移。业务日期为上海本地 DATE，考核月存月首。时点统一 UTC DATETIME(3)，每日时分按上海墙上时间保存。主键及并发版本为非负 BIGINT，向页面传十进制字符串。计分沿用现有定点精度。

## 1. 每日计划和执行记录

| 拟增表 | 关键字段与关系 | 不变量及索引 |
| --- | --- | --- |
| `t_oa_schedule` | 单行 id=1，enabled，daily_time，next_due_at，version，authorized_by，updated_at | 初始关闭、版本 0。启用时有效时分、下次执行时点和管理员必填。秒为 0。authorized_by 引用 t_user，每次保存按版本递增 |
| `t_oa_schedule_round` | id，business_date，planned_at，schedule_version，authorized_by，state，started_at，finished_at，reason_code | business_date 唯一。固化计划时间与责任人。按日期倒序查询，state 与 planned_at 用于恢复 |
| `t_oa_schedule_item` | round_id，workflow_type，config_version，enabled_snapshot，start_date，date_kind，state，reason_code，started_at，finished_at，issue_run_id，support_run_id，created_count，updated_count，unchanged_count，failed_count | 主键为轮次和类型。每轮恰好五项。两种 run_id 各自唯一且分别外键到 t_oa_sync_run、t_presales_oa_sync_run。BSCM04 只可引用前者，其他四类只可引用同类型后者。无批次时两者均空 |

计划修改另记脱敏操作人、时间、开关和时分变化。日期类型取 APPLY 或 ARCHIVE。仅在未配置、错过或未获授权而未读取配置时允许缺失快照字段。已创建批次继续使用现有 config_snapshot，列表不泄露地址或内部参数。未取得计数用空值，成功空批为 0。轮次为 SCHEDULED，未关联计划子项的普通业务批次按原手动入口展示，补采沿用自身来源标记。

### 领取与收尾

1. 正常服务就绪时完成原未结批次恢复，再对账调度子项。每 10 秒及保存计划前检查到期情况，锁定计划行，按原版本先处理已到期的轮次。保存请求与领取谁先取得锁谁先确定适用版本，旧版本编辑返回冲突。
2. 已过设定分钟且未领取的计划日记 MISSED 和五条 SKIPPED，逐日补记历史但不发起网络调用。长停机按有界批次推进游标。当前时刻在设定分钟内才领取。当天已有轮次即跳过；更新下次时点和插入轮次同事务。停用时 next_due_at 为空。新启用或改时不追补已过时点。
3. 领取时按固定顺序读取五项已提交配置，在一致视图中保存类型、版本、日期、开关和原执行所需的受保护配置快照。提交流程仅使用本次快照，另行保存不影响本轮。批次与子项同事务绑定，事务提交后才投递到原执行器。无批次但需等待投递的子项，保存必要运行参数于受限的 `t_oa_schedule_item.dispatch_snapshot`，绑定或终止后清空，不存凭据。原单同步继续沿用同一类型的执行槽和批次互斥约束。
4. 子项从 PENDING 进入 RUNNING 后以 SUCCEEDED、PARTIAL_FAILED、FAILED 之一结束；停用、缺配置、同类忙、错过在启动前终止为 SKIPPED 并给出原因，授权失效、配置无效或投递失败记 FAILED。关联原批次的取消及错误沿用实际终态与原因。完成数和时间来自原批次，所有结束路径都要收尾，按主键条件写一次。重启对账时有绑定读真实终态，无绑定的遗留 PENDING 标为中断，不猜测成功、不重投。单类失败不改变其余类型。
5. 轮次 RUNNING 至所有子项终止。全成功记 SUCCEEDED，全跳过记 SKIPPED，全日错过记 MISSED，存在成功或部分成功且有其他未完成量或跳过记 PARTIAL，其余失败记 FAILED。轮次汇总与原同步批次的 PARTIAL_FAILED 分开。按类型及原批次号回查，禁止跨表仅凭数字匹配。

## 2. 当月正式成绩与刷新状态

| 对象 | 字段及关系 | 用途 |
| --- | --- | --- |
| 拟增 `t_review_refresh` | month 主键，attempt_seq，state，started_at，checked_at，published_at，published_revision，last_success_at，reason_code，retry_at | 每月一行，首版前可存在，不强制先有 period。单调的尝试序号防止旧失败覆盖新成功。无变化仅更新核对时间，不改发布时间 |
| 拟增 `t_review_refresh_log` | id，month，attempt_seq，trigger_kind，old_revision，new_revision，cutoff_date，rule_version，started_at，finished_at，outcome，reason_code，failure_count，last_failed_at | 月份与尝试序号唯一，索引 month、finished_at。记录实际发布、受阻及失败，连续相同失败合并计数并保留最近时间。无变化轮询不追加流水 |
| 现有 `t_review_period` | month 唯一，revision，version，rule_version，source_watermarks，cutoff_date，state | 仍为正式版本唯一指针。自动发布使用可空 `t_review_period.update_by` 和独立刷新记录。原人工请求有真实操作者 |
| 现有名单与成绩 | t_review_member → t_review_sheet → t_review_line、t_review_task、t_review_event。t_review_input、t_review_owner 和 OA 事实提供计分依据 | 成员月初快照仅初次建立，每人每月每版一张月表。人员及任务按旧规则去重，不能把可见子集作为整组人数 |

**状态分离** 刷新态 WAITING、RUNNING、CURRENT、FAILED、BLOCKED 与成绩态 PREVIEW、PENDING、READY、FROZEN 独立。已核算但缺岗位可以同时 CURRENT 与 PENDING。ACTIVE 以外、已结束月、未来月及冻结期间不调度。旧版已有成绩但无刷新记录时读原指针，最近核对时间未知，首次确认后再标 CURRENT。切换前数据不补造发布时间。

**核算顺序** 先在独立短事务领取检查序号，单活进程内同月仅有一个在途检查。只读比较日期、实际规则版、当前版本、名单一致性以及 ReviewInputService 的完整水位。无变化须再次核对版本才更新 checked_at、last_success_at。无新输入时人工保存的已发布版直接有效。初版、跨日、规则或来源变化进入正式核算。运行时读取上版有效核定和事件，不能仅靠任务摘要判断其存在。启动恢复把进程中断留下的 RUNNING 置失败再重新核对。

**并发追赶** 调度线程每 10 秒只负责唤醒，不等待核算事务。单活进程每月只保留一个工作线程和一个合并的待查信号。执行中再次唤醒置位，不排多份全员计算。每轮释放前原子检查信号并复读最新输入，发现变化则立即在原工作线程重新核对。通过互斥交接避免退出与新唤醒之间丢失信号。候选输入过期只回滚该候选并立即重读，已签批保护和真实失败仍按下述规则处理。跨月丢弃旧月自动尝试，重启以持久化版本及实际来源重新判变。

**写事务** 沿用 READ_COMMITTED。人工请求先登记请求号，自动入口不用伪造用户。按制度切换行、目标期间、受影响个人、来源保护行、刷新状态的固定顺序串行核对。不得持有刷新行再等待期间锁。读取同月上版，创建候选并复制事件一次，计算全员并比较受保护人员的分数和依据。锁下复读水位和日期，检查期间版本与尝试序号，发布、审计和刷新成功状态一起提交。任何异常回滚候选后用独立事务按序号及原发布版本记失败。手工核算、调整、冻结也要使旧尝试失效，不能覆盖更新的指针。跨日未提交候选丢弃，按新日期重新核对。若系统已进入下月，自动任务仅处理新月，原月沿用正式历史处理。

**失败及恢复** 来源暂变立即重新核对，持续失败按 10、20、30 秒上限退避，已有结果保留。签批保护冲突记 BLOCKED，同一受阻条件不持续创建候选。来源或已发布版本变化后复核。OA 同步失败仍沿用最近成功事实及现行覆盖异常提示。无可用来源时按既有规则显示，不能把采集失败假作成功空批。

**V34 失败流水** `t_review_refresh_log.failure_count` 为 BIGINT NOT NULL DEFAULT 0，非负。`t_review_refresh_log.last_failed_at` 为可空 UTC DATETIME(3)。FAILED 首次写 1 和该次失败完成时点，其他结果记 0 和 NULL。仅同月连续 FAILED 且触发方式、原发布版、截止日、规则版、原因码均相同才合并，空值按相等比较。保留首次 attempt_seq、started_at 和 finished_at，后续原子加一并更新最近失败时点。成功（含无变化）、受阻、原因或上下文改变均结束本段。领取 RUNNING 前在锁下捕获原终态，结算时锁定刷新状态，以先前终态和最新一段判定连续性。仅当前尝试可从 RUNNING 一次性结算，过期、重复回调不得更新计数。恢复遗留 RUNNING 以中断原因新开失败段。无变化成功仍不追加流水。

## 3. 调整对象及计分模式

- `t_review_assignment` 决定当前操作者有效角色。目标月份以当前发布版 `t_review_sheet.role_id` 与月初名单一致为准。仅在有考核名单的范围内选择目标；管理员可检索无岗位人员并见待核原因，不给其虚构岗位。历史按当前授权重新校验，不能凭历史上担任过组长取得访问权。
- 自动核定仍按月、员工、指标、来源类型和稳定任务键识别。inputId 只用于当前版，更新后用稳定键或 changeId 复核。同号跨类型、多人同单分别隔离。有效核定值保留，实扣取核定与当前原扣的较小值，恢复后按规则计算，退出计分保留历史。
- 人工事项沿用 `t_review_event.sheet_id` 与 `t_review_event.event_key` 组成的联合键 和 `t_review_adjustment_change` 变更链。登记资格与有无计分行拆开。MANAGEMENT 对两类 MEMBER 为 RECORD_ONLY，两个 LEAD 为 SCORED。新历史的前后值快照保留 scoringMode，旧记录按各自历史角色解释，旧版组长的 -2 不得被改写。
- 组员仅登记时仍校验 VIOLATION、正整数数量、部门、依据、说明及每项最多 500 条。禁止客户端送认定分或计分模式。无计分行、无单项绝对分、signedPoints 为空，实际分差 0。不可套用 -2、生成额外零次得分或改变研发规范基础分。组长本人仍由管理员按原规则维护。删除保留原因与旧依据。其余人工指标、零次互斥和认定范围沿用已有契约。
- `t_review_write_request` 沿用操作者、动作、目标和请求编号的去重语义，校验内容一致后仅重放授权范围内的引用。动作迁移不更换历史幂等键。调整查询使用当前版关联和必要字段投影，不永久授予全局菜单、角色或原单权限。

## 4. 既有字段与接口投影

列名对应 [V4](../../prdmanage-backend/src/main/resources/db/migration/V4__oa_issue_sync.sql)、[V13](../../prdmanage-backend/src/main/resources/db/migration/V13__presales_support_and_oa_sync.sql)、[V23](../../prdmanage-backend/src/main/resources/db/migration/V23__support_workflow_types.sql)、[V25](../../prdmanage-backend/src/main/resources/db/migration/V25__review_write_requests.sql)、[V27](../../prdmanage-backend/src/main/resources/db/migration/V27__review_evidence_and_scores.sql) 和 [V32](../../prdmanage-backend/src/main/resources/db/migration/V32__review_adjustment_changes.sql)。本节复用原列，点号后的 JSON 属性与接口字段均不新增物理列。

### 同步来源

| 字段 | 类型及使用规则 |
| --- | --- |
| `t_oa_sync_run.config_snapshot` | V4，JSON 非空，BSCM04 工单批次的配置，沿用原快照结构，不对列表公开 |
| `t_presales_oa_sync_run.config_snapshot` | V13、V23，JSON 非空，保留本类型原运行参数，不能与工单批次互换 |
| `t_oa_sync_run.status`、`t_presales_oa_sync_run.status` | VARCHAR(24) 非空，沿用原批次状态，最近成功查询只取 SUCCEEDED |
| `t_oa_sync_run.finished_at`、`t_presales_oa_sync_run.finished_at` | DATETIME(3) 可空，只取有完成时间的成功批次 |
| `t_presales_oa_sync_run.workflow_type` | VARCHAR(8) 非空，限 COM04、SER01、BSAL05、SER02，按类型分别聚合 |
| `ScheduleItem.lastSuccessAt` | 只读可空 UTC 时间。BSCM04 取工单批次，其余按上列类型取支持批次，各自对符合条件的 finished_at 取 MAX。查询时含手动与定时，成功空批有效，无匹配为 null。一次分组读取五类，独立于本轮 runId 与月考刷新时间 |

### 自动核定与历史

| 字段 | 类型及使用规则 |
| --- | --- |
| `t_review_adjustment_change.month`、`t_review_adjustment_change.user_id` | DATE 月首、BIGINT，均非空，联合关联该月名单 |
| `t_review_adjustment_change.indicator` | VARCHAR(32) 非空。SUPPORT、RD 用自动操作，STANDARD、TRAINING、CUSTOMER、MANAGEMENT、PROPOSAL 用人工操作 |
| `t_review_adjustment_change.source_type`、`t_review_adjustment_change.source_key` | VARCHAR(16)、VARCHAR(160)，自动项均必填，人工项均为空。研发使用 RD_TASK，支持使用五个流程代码之一，配稳定来源键并按人月指标隔离 |
| `t_review_adjustment_change.fixed_deduction` | DECIMAL(8,2)，仅 SET 必填，提交时原扣为正且核定在 0 至原扣之间。RESTORE 等其他操作为空，后续实扣沿用第 3 节 |
| `t_review_adjustment_change.description` | VARCHAR(500) 非空，去除首尾空白后为 1～500 字，删除写原因 |
| `t_review_adjustment_change.event_key` | VARCHAR(128)，人工操作必填，自动操作为空。与人月、指标和目标版本一起定位事件变更 |
| `t_review_adjustment_change.before_value.scoringMode`、`t_review_adjustment_change.after_value.scoringMode` | 既有可空 JSON 中的新属性。人员管理按变更所属月岗位写 RECORD_ONLY 或 SCORED，按第 3 节解释旧历史。新增前、删除后没有事项时保留缺席标记，回执使用存在一侧的模式 |
| `t_review_adjustment_change.before_value.signedPoints`、`t_review_adjustment_change.after_value.signedPoints` | 既有 JSON 的有符号分值。存在的仅登记事项写 null，计分事项依原规则写数值。缺席侧不伪造分值，分差和绝对分按授权分别返回 |

### 人工事项

| 字段 | 类型及使用规则 |
| --- | --- |
| `t_review_event.indicator`、`t_review_event.kind` | 均为 VARCHAR(32) 非空，按五类人工指标与原事项种类配对。组员人员管理仅接受 VIOLATION 登记 |
| `t_review_event.quantity` | INT 非空，库内非负，正常事项须正整数，原核零占位单独处理。各项按第 3 节限制记录数 |
| `t_review_event.provider`、`t_review_event.evidence_ref` | 库列分别为可空 VARCHAR(200)、VARCHAR(512)。清单新增或改动该字段时必填，分别限 100、200 字，原样保留历史长值。既有整组入口沿用原校验 |
| `t_review_event.recognized_points` | DECIMAL(8,2) 可空。表扬、提案分别按 2～5、0～5 逐项认定，次数为 1，最多两位小数。其他类型不送认定分 |
| `t_review_event.description` | V32 可空 VARCHAR(500)，清单用本次非空说明，保留历史空值。删除理由写变更历史 |

### 幂等与资格复核

| 字段 | 类型及使用规则 |
| --- | --- |
| `t_review_write_request.actor_id`、`t_review_write_request.action`、`t_review_write_request.target_key`、`t_review_write_request.request_id` | BIGINT、VARCHAR(32)、VARCHAR(128)、VARCHAR(96)，均非空且四列联合唯一。请求号匹配 `[A-Za-z0-9_.:-]{1,96}`，操作与目标由服务端确定 |
| `t_review_write_request.payload_digest` | CHAR(64) 非空，沿用现有内容摘要比较，同号异参拒绝 |
| `t_review_write_request.result_ref` | JSON 可空，成功后仅保存稳定结果引用，重放前复核当前权限 |
| `ReviewRefreshStatus.accessStamp` | 只读非空不透明字符串，表示当前用户对所选月份的有效权限范围。随权限变化独立变化，不能作为访问凭证。计算和失效规则见[月考契约](contracts/reviews.md) |

## 5. 迁移与恢复

预留 V33 新增计划、轮次及子项，V34 新增刷新状态和流水，实施前复查最大版本。只增表、索引、外键和默认关闭的单行计划。事件计分模式存现有变更快照，无需为组员补分项或修改既有计分模板。适用 MySQL 8.0 的唯一约束、状态检查及 DAO 校验同时验证。同步修订 design/model.md、design/数据库设计.md 和 design/详细设计.md。迁移和回退演练见 [验证指南](quickstart.md)。

## 1.28.1 补充约定

`Settings.lastSuccesses` 是五项只读投影。workflowType 对应既有流程类型，lastSuccessAt 取该类型最近 SUCCEEDED 批次完成时间，无记录为空。accessStamp 另含所选月实际可见的原单类型与业务键摘要，响应不返回原单集合。均不新增表列。

## 1.28.2 核算尝试

V35 在 t_review_refresh 上新增可空的 attempt_cutoff、attempt_rule、attempt_old_revision，随领取事务写入。当次截止日限定在业务月内，规则为实际核算版本，原成绩版本为正数或首次发布的空值。仅 V34 遗留且缺日期或规则的运行记录沿用原恢复逻辑，无法追溯当时未记录的字段。恢复只结算一次，原流水和成绩保持不变。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 定义调度、刷新、调整和发布并发约束及迁移回退。 |
| 1.0.1 | 2026-12-23 | 补齐既有批次、调整和请求字段定义，约定失败计数、合并条件、权限投影与并发追赶。 |
| 1.0.2 | 2026-12-24 | 登记计划查询投影与授权复核来源。 |
| 1.0.3 | 2026-12-24 | 记录 V35 尝试上下文及升级兼容。 |
