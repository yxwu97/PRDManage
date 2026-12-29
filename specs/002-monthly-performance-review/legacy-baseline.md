# 旧考核对账基线

以 PerformanceIntegrationTest 的上海业务日 2026-11-15 为准，核对 10 月和 11 月。按月、维度、人员、授权范围、项目、筛选及版本对照，包含空月份、在职与停用筛选。

| 人群 | 入口 | 对账字段 |
| --- | --- | --- |
| 全权及部门受限 | /api/performance、/tasks、/people、/analysis 和 PerformanceExportAdapter | 申请、结转、总数、完成、逾期完成、未完成、逾期未完成、基准分、调整分、最终分、同比和导出行。研发仅后五个数量 |
| 有绩效查看权，原单权限不同 | /users/{id}/issues、score-detail、task-score-detail、adjustments 和 PerformanceTaskSelection | 来源键、计划及实际日期、可见明细、分月扣分、调整编号脱敏。研发下钻还需 RD_TASK 查看权 |
| 调整查看、编辑和无权用户 | /api/performance-adjustments 列表、详情、业务选项、人员月份、向导、历史、查找、增改删与评论附件 | 人员范围、调整键、附件引用、下载权限、写入前后条数。切换后阻断旧写，保留授权历史读取 |

跨月样本 CROSS_MONTH 在 10 月扣 0.5、11 月扣 1.0，11 月 3 日完成。REOPENED 两月分别扣 2.5 和 7.0。限定原单和调整明细访问时复核同范围合计，不扩大下钻权。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立隔离验证基线。 |
