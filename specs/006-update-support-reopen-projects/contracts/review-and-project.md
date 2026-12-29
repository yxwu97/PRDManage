# 006 月考与研发项目契约

**版本** 1.0.1　**日期** 2026-12-29　[计划](../plan.md) · [模型](../data-model.md) · [同步契约](support.md)

沿用现有 Result、字段命名和错误体。路径省略 `/api`，月份 YYYY-MM，日期 YYYY-MM-DD。ID、修订号和并发版本按十进制字符串传输。以下为拟实现的增量行为。

## 月考读取与核算（FR-003、FR-004、FR-005、FR-006、FR-007、FR-014、FR-015）

| 接口 | 验收约定 |
| --- | --- |
| GET /performance/reviews?month={month} | 返回已发布的月度版本、规则标识、截止日及授权范围内的清单。区分规则 ruleVersion、发布版 revision 和并发版本 periodVersion |
| GET /performance/reviews/{month}/refresh-status | 沿用 previousRevision 轮询。日期生效到可见新版或明确待核原因不超过 60 秒，读取不主动触发核算，不把正在计算当作验收完成 |
| GET /performance/reviews/{month}/users/{userId}?revision={revision} | 读取同版个人月表，SUPPORT 展示完成、未完成、完成率和奖扣。1E 保留基础规则 1 的待核策略，2E 继承 2 的有效任务与人工默认策略 |
| GET /performance/reviews/{month}/users/{userId}/lines/SUPPORT | 传 revision 和对应 periodVersion、分页条件。按原证据权限显示来源流程、单号、预计日、完成日或截止日、延期天数、原因、原扣及实扣。无预计日不渲染虚构延期区间 |
| GET /performance/reviews/{month}/adjustments、/detail、/history | 仍按绩效调整人员范围授权。现版无延期不提供正额扣分编辑入口。旧核定按历史版本追溯，不向失权人员泄露原单 |
| POST /performance/reviews/{month}/calculate、/adjustments/changes、/freeze | 复用原操作权限、版本、请求去重与校验，不新增查询副作用。旧版核定提交遇到重算时提示刷新，禁止覆盖新版。冻结核对已发布规则及来源水位，变更未发布时按原保护策略拒绝 |

以上子路径均相对同一月份或其调整清单。技术支持页面的只读不取消授权人员对扣分结果的核定权。详情、证据和调整切换版本后重新获取对应上下文，禁止将不同版数据拼在一起。自动核算无需给普通用户 CALCULATE。

- 切换前已发布成绩保留原规则，目标规则在预览、核算与提交复核间保持一致。未发生来源、规则、截止日或有效业务输入变化时不重复发布。日期与旧推算值相同也要正确标识新依据。
- SER01、SER02 分别验证 15 日预计、17 日完成或仍处理，原扣均 1 分。清空后延期 0 天、原扣实扣均 0，计量不变。新预计日再次改变时由同一发布事务重算。 同月同被考核人、分项、流程及单号最近核定 0.5 分，按原扣 1 → 0 → 1 变更时实扣 0.5 → 0 → 0.5。最新决定为 RESTORE 则末次实扣 1 分。核定额超过新原扣时取新原扣，不生成重复调整。
- 仅预计日非法或冲突时，展示异常原因并注明是否沿用了最近可信 OA 日。有值则据此计分，无值按来源冲突处理。明确清空后不得恢复旧日期。
- 34 张按期完成加 1 张空日处理中，完成率 34/35，单量奖 1 分，无逾期奖 5 分。35 张均空日、完成 20 张，完成率 20/35，单量奖 1 分，无逾期奖 0 分。均假设其他纳入和核算条件满足。
- 先检查规则切换对已签字或已批准人员的影响，提交前锁内复核。即使分数相同，受保护人员规则版本改变也阻止整月新版本发布。refresh-status 沿用保护状态，显示“规则变更涉及已签字或批准的成绩，本月保留原版”，不得暴露范围外人员。冻结、归档及历史月保持原版。无日期本身不增加签批限制。

## 研发项目（FR-011、FR-012、FR-013、FR-014）

入口 `/rd-projects` 和 `/rd-projects/{id}`。清单和详情对有权且未归档的已完成项目开放编辑，详情提供独立的“恢复开发”确认，说明原完成日将留在历史。操作后更新详情与任务入口，取消无写入。

| 请求 | 输入、授权及成功结果 |
| --- | --- |
| GET /rd-projects、GET /rd-projects/{id} | 原查看权与范围。返回已有 status、archived、startDate、actualEndDate、version。拟新增 canReopen，按编辑权、状态与祖先链计算，不返回越权上级资料 |
| POST /rd-projects/{id} | RD_PROJECT:EDIT 且对象可见。沿用完整 ProjectWrite，含 version、name、projectType、developmentType、projectSize 及适用的 managerId、plannedEndDate、description。不得换编号、父级或用资料保存切换状态。只改资料返回 CLOSED 和原起止日期 |
| POST /rd-projects/{id}/transitions | 原编辑权。新增 `{"action":"REOPEN","version":"7"}`。仅未归档 CLOSED 且无已完成上级可执行。返回同一项目、IN_PROGRESS、原 startDate、actualEndDate 为 null、version 为 "8"。保留成员和所有旧任务 |
| POST /rd-projects/{projectId}/tasks | 使用新状态与 RD_TASK:CREATE、任务原有必填条件。无此权者可以依权限编辑项目，不能创建任务 |
| POST /rd-projects/{id}/transitions | 后续 CLOSE 沿用原校验。子项目已关闭且任务全部完成或取消后，actualEndDate 记录本次完成日，旧完成记录保留 |

动作名称与既有 START、HOLD、RESUME、ARCHIVE、RESTORE 区分。并发重开仅一人成功。归档或继承归档返回 409 OBJECT_ARCHIVED，过期版本返回 409 VERSION_CONFLICT，错误状态返回 409 INVALID_TRANSITION，已完成上级及未完依赖返回 409 DEPENDENCY_EXISTS。编号或父级非法沿用 422 VALIDATION_FAILED。无权或不可见先走原鉴权，不返回受限信息。拒绝时项目及关联不变。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 定义按版本对账、签批保护与显式重开契约。 |
| 1.0.1 | 2026-12-29 | 补充恢复与撤销核定样本、异常回退及规则切换阻断反馈。 |
