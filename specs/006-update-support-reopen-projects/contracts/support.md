# 006 OA 与技术支持接口约定

**版本** 1.0.2　**日期** 2026-12-29　[计划](../plan.md) · [数据模型](../data-model.md)

沿用 JSON Result 包装及登录认证，正常响应含 code、message、data，失败含 errorCode、requestId。下列应用路径省略 `/api`。ID 与并发版本为十进制字符串。新字段、拒绝码和入口调整为拟实现契约。

## 同步及查看结果（FR-001、FR-008、FR-009、FR-014）

| 入口 | 契约 |
| --- | --- |
| 系统 → OA 同步配置 | 沿用五类已有日期、配置、时区和定时计划。只连接已授权地址。定时和手动共享解析器及各类型互斥 |
| POST /oa-sync/presales/runs?workflowType=SER01 或 SER02 | 保留 mode、startDate 原约束。GET 同前缀 /runs/latest 或 /runs/{runId} 携带同一 workflowType，不跨类型查询 |
| GET /oa-sync/settings、POST /oa-sync/runs | BSCM04 使用工单配置，默认无请求体，指定日期沿用 startDate。两个菜单共享同一运行实例，不能分派至 presales |
| GET /oa-sync/runs/latest、GET /oa-sync/runs/{runId} | 仅工单批次。返回原 Snapshot，含 runId、status、stage、处理计数、失败数、batchError 和起止时间。无历史时 data 为空，失败时显示安全摘要。GET 不触发新任务或补写终态、覆盖记录 |
| POST /oa-sync/review-backfill | 系统管理员兼 CALCULATE。requestId、workflowType、runId 沿用原校验和幂等。仅补最近完整成功且可还原的缺失观察，已认证缺口、批次不符或缺证据沿用拒绝及重同步提示。已有观察不覆盖，不通过该入口修改业务日期 |

启动成功 HTTP 202，data.runId 和 data.reused 表明新建或复用。BSCM04 执行及查询复核系统管理员和 ISSUE:VIEW。技术支持工作区另需 PRESALES_SUPPORT:VIEW。未满足条件不显示管理按钮，直接越权请求拒绝，普通用户保留已有查看范围。后台结束落库失败由原执行方重试与恢复，恢复前保持互斥，不依赖查看结果。

OA 协议沿用 POST、wftype、date 及 code/data，新增读取行字段 `yujwcrq`，大小写兼容。例为同一流程的一行节选，其他原必需字段仍按既有校验提供。

```json
{"DANH":"S-006","SHENQRQ":"2026-12-01","yujwcrq":"2026-12-15","NODENAME":"06任务关闭","TJRQ05D":"2026-12-17 10:00:00"}
```

预计日期按 YYYY-MM-DD 校验真实自然日，空白、null 与缺键分开。只有明确空才清除。无效或矛盾值在来源差异中可见，沿用尚未失效的上次可信 OA 日期展示和计分。无可信日按来源冲突处理。明确清空后不再回退到清空前的日期。SER02 的完成字段仍为 TJRQ05。日期只变、同号跨流程、重复回放都按[合并表](../data-model.md)执行。来源面板按原权限显示 rawRows、字段名、差异与时间，不向普通列表复制原始行。

SER01、SER02 的 rawRows 反映最近逐单接收内容。expectedDate 与 expectedState 仅在 SUCCEEDED 终态事务生效。部分失败、取消或重启中断不改变日期及沿用依据。服务保留逐单结果和失败审计，终态事务失败由后台重试。旧来源没有日期依据时，GET 来源返回 expectedState=UNVERIFIED、expectedDate=null，界面提示尚无可信 OA 预计完成日期。成功同步后区分 VALUE、CLEARED、MISSING、CARRIED、INVALID，其他流程不增加该提示。

## 读取与导出（FR-002、FR-005、FR-010、FR-015）

| 工作区 | 读取 | 权限及输出 |
| --- | --- | --- |
| 工作任务、售前、施工、售后 | GET /presales-supports、/{id}、/{id}/oa-source，按 workflowType 限定 | 保留 PRESALES_SUPPORT 权限与范围。原 expectedCompletionDate 可空，SER01/SER02 增加可选 expectedFrom、expectedTo，单边或双边闭区间。非法日、起止倒置按原字段校验拒绝。限定日期时排除空值 |
| 运维支持 | GET /technical-support/operations、/{id}、/{id}/oa-source | 同时具备两模块查看权及工单数据范围，限定真实 OA 工单。原 GET /issues 与 /issues/{id} 保留工单范围，同一 ID 和版本 |
| 导出 | POST /presales-supports/exports、/technical-support/operations/exports 及现有通用导出 | 分别核对对应 EXPORT 和数据范围。沿用 XLSX，日期空单元格，筛选、计数、授权范围、列值与清单一致 |

保留 pageNum、pageSize、items、total。清单行新增布尔 hasOaSource，详情沿用该字段，运维行恒真。来源未知时不先显示写按钮。列表、抽屉、详情、筛选、逾期与导出共用同一预计日期，缺值显示空或“—”。要求完成日和实际日各自显示。标题、名称和链接限宽换行，分页右下对齐。 无来源的 SER01、SER02 存量单沿用普通资料编辑，当前预计日投影为空，不参与筛选、逾期及导出日期计算。保存普通资料须省略 expectedCompletionDate，人工填改或显式清空该字段返回 422 VALIDATION_FAILED，原值只供追溯。

## 人工写入拒绝矩阵（FR-009、FR-010、FR-014、FR-015）

| 对象或路径 | 要求 |
| --- | --- |
| POST /presales-supports | 禁止四类手工新增，省略 workflowType 也拒绝。运维不开放创建。POST /issues 仅允许合法的非 OA REQUIREMENT、BUG，拒绝伪造来源 |
| /presales-supports、/issues、/technical-support/operations | 拦截 OA 单据的 POST /{id}、/{id}/transitions、/batch-status、/{id}/oa-source/acknowledge，以及工单和运维的 PATCH /{id}/priority。不存在主单 DELETE 接口，继续拒绝，无需新建 |
| POST /oa-sync/presales/{id}/customer、/oa-sync/issues/{id}/customer | 人工客户绑定也会写来源，OA 单据拒绝，不影响正常同步匹配 |
| /issues、/presales-supports 的历史状态及工单历史日期 | GET /historical-status/candidates 与 POST /historical-status，工单另有 /historical-dates/candidates 和 /historical-dates。预览、总数、选中、全部及执行前锁定都排除 OA 单据。旧预览指定的 OA 行提示只读且不计成功。其余合法行按原批量语义执行 |
| 关联操作 | 变更责任人、附件、项目关系等写入需复查真实来源。项目删除或合并若必然写入 OA 引用，按依赖冲突拒绝并回滚。绩效调整不回写原单 |

前端 `/presales-supports?tab=BSCM04` 显示授权的“同步”“查看最新结果”，同步完成后刷新当前页，切换流程不串结果。五页签均无新建，OA 行无编辑、删除、状态、批量勾选及关联修改入口。历史状态更新不对 OA 开放，混合清单保留非 OA 适用操作。旧新建链接提示仅 OA 同步，旧编辑链接先校验详情再以只读方式展示。

无权先走既有 401、403 或不可见对象响应，不披露来源。可见且原有维护权限者调用已开放的单据写接口，统一 409 OA_SOURCE_READ_ONLY，提示“OA 同步数据仅可查看”。不存在的主单 DELETE 路由沿用框架拒绝（已授权请求按路由返回 404 或 405），不新开接口，不强求 409 或单据文案。批量沿用原逐行失败或整批拒绝格式，禁止误报成功。拒绝不得改变版本、附件、关联、状态或触发核算。不接收客户端开关绕过检查，不在日志记录令牌或 OA 正文。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 定义五类数据接入、操作权限、结果读取及人工写入拒绝范围。 |
| 1.0.1 | 2026-12-29 | 区分未开放删除与业务只读拒绝，细化存量手工单和异常日期的接口语义。 |
| 1.0.2 | 2026-12-29 | 说明批次失败时的日期读取与首次同步前的预计日期依据。 |
