# OA 每日计划与执行记录

**版本** 1.0.2　**日期** 2026-12-24　[FR-001～004](../spec.md) · [数据模型](../data-model.md)

## 操作入口

系统管理的 `/system/oa-sync` 顶部增加一处每日计划，保留工单和技术支持四类配置。计划有单独保存按钮，按上海时间 HH:mm 展示精确到分钟的时刻、下一次执行、最近状态及五类详情。关闭仍可手动同步。五类配置的启用开关与起始日期独立保存，尚未提交的表单值不进入当轮。显示施工申请按申请日期，其余按归档日期，均严格晚于指定日。

## 新增契约

所有地址前缀 `/api/oa-sync`，限 SYSTEM_ADMIN，沿用 Result(code,message,data) 和请求标识。日期 YYYY-MM-DD，时点用带 Z 的 UTC 时间，前端转换到上海。请求与响应的编号和 version 为十进制字符串。

| 方法和路径 | 输入 | 成功时 data |
| --- | --- | --- |
| GET /schedule | 无 | enabled、dailyTime、timeZone、nextDueAt、version、updatedAt、lastSuccesses、latestRound，未运行时后者为空 |
| POST /schedule | enabled 布尔值、dailyTime、version | 保存后与读取相同，version 加一，保存不立即触发手工同步 |
| GET /schedule/rounds | pageNum 默认 1，pageSize 默认 10，按现有分页规格限制 | items、total、pageNum、pageSize，按业务日倒序 |
| GET /schedule/rounds/{roundId} | 指定轮次 | 轮次及五项 items，顺序与技术支持页签一致 |

启用样例

```json
{"enabled":true,"dailyTime":"07:30","version":"0"}
```

关闭允许 dailyTime 为空或保留有效值，nextDueAt 为空。启用时缺时分、24:00、带秒、格式错误或非法版本返回 422，不改变原设置。旧版本返回 409，提示重读后重新确认。未登录 401，非管理员 403，未知轮次 404。计划保存须通过精确的版本条件，重复提交旧版不会新开一轮。

## 结果与执行语义

- 轮次包含 roundId、businessDate、plannedAt、startedAt、finishedAt、trigger=SCHEDULED、scheduleVersion、state、reasonCode。子项含 workflowType、dateKind、startDate、configVersion、runId、startedAt、finishedAt、lastSuccessAt、state、createdCount、updatedCount、unchangedCount、failedCount、reasonCode、可读原因。无配置、停用、忙、执行中、错过、无数据、部分失败、失败均可区分。未启动的子项没有 runId。详情只返回业务必要字段。
- `items[].lastSuccessAt` 为查询时该流程最近一次完整成功批次的结束时点，UTC 带 Z 或 null。含手动、定时成功空批。筛选和来源见[批次字段](../data-model.md#4-既有字段与接口投影)。无成功记录显示“暂无成功记录”。查看历史轮次时也标为“最近成功（查询时）”，不得替换本轮结束时间、计数或状态。
- COM04、SER01、BSAL05、SER02 分别按 workflowType 使用 `/presales/settings` 与 `/presales/runs` 的既有处理规则。BSCM04 使用 `/settings` 和 `/runs`，保留工单优先级、工单身份及补放。两个 settings 的读为 GET，写为 POST。日程运行直接调用原业务入口内部能力，不携带浏览器令牌调用本机。不得自动改成 FULL、用上次成功日覆盖 startDate 或从绩效月份倒推同步日期。
- 原批次详情增加 trigger 与可空 roundId，按流程类型和批次号定位。手动任务并发沿用 reused 回执；定时任务遇到在途同类则记录 SKIPPED/BUSY，不接管手动批次。人工补采不改日程轮次。超时和部分失败保留原批次处理数及失败记录。按原条件导出失败明细，不把内部异常、OA 地址或原始响应回显到计划列表。
- 保存启用计划的管理员被停用或失去管理员身份时，不发起新的同步。记录 AUTH_REVOKED，提示有权管理员重新保存，未获授权时不得改用其他身份。页面登出本身不撤销计划。
- 同一天再次设定时间不得重复执行。错过整分钟不自动补跑，若服务在设定分钟内恢复且尚未领取，可正常领取一次。执行跨越午夜时以领取日归档，次日同类仍运行则记忙。子项终态与漏轮恢复见数据模型。

## 1.28.1 补充约定

`lastSuccesses` 按 COM04、SER01、BSAL05、BSCM04、SER02 返回五个条目。每项含 workflowType 和 lastSuccessAt，尚无成功批次时为 null。与轮次详情采用同一规则，手动空批成功也计入。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 约定每日计划、执行记录、五类日期、权限及异常语义。 |
| 1.0.1 | 2026-12-23 | 定义分类型查询时最近成功时间、空值与本轮时间的区别。 |
| 1.0.2 | 2026-12-24 | 补充未产生定时轮次时的五类成功时点。 |
