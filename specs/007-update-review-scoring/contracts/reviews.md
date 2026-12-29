# 007 月度考核与绩效调整契约

**版本** 1.0.1　**日期** 2026-12-29

[计划](../plan.md) · [计算与校验规则](../data-model.md) · [前端类型与调用](../../../prdmanage-frontend/src/api/monthlyReview.ts) · [服务端](../../../prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/)

## 共同约定

沿用登录会话、JSON 请求及统一响应。下表路径相对 `/api/performance/reviews`。月份为 YYYY-MM。ID、revision、periodVersion、version 均用十进制字符串，未核算时 revision 可空。ruleVersion 为规则标识，不能充当并发版本。分值用 JSON 数字，次数用正整数，分页从 1 开始。成功读取 data，失败读取 errorCode 和 message。

服务端按当前身份、月份、目标人、当期角色和可见来源判定权限。普通查看不自动授予写权。调整遵循绩效与绩效调整可见范围，系统管理员可管理全部适用对象，支持组长、研发组长分别限同类组员，不可借组长身份写自己或其他组长。月表写入还检查原月表人员范围。任务核定另校验来源对象。仅有旧 EVENT 权限不能越权。核算、冻结分别检查全范围及 CALCULATE、FREEZE 权限。

## 查询

| 方法及路径 | 参数 | 消费方式 |
| --- | --- | --- |
| GET 根路径 | month、可选 roleCode、q、pageNum、pageSize | 月度列表读取 ruleVersion、revision、periodVersion、期间状态与人员成绩。 |
| GET /{month}/refresh-status | 可带 previousRevision | 观察已发布版次、刷新状态与阻塞原因。轮询只读。 |
| GET /{month}/users/{userId} | revision | 从名单进入同版个人月表，保留个人 version、分项、总分与允许动作。 |
| GET /{month}/users/{userId}/lines/{indicator} | revision 必传，可带 periodVersion、pageNum、pageSize | 查同版任务或人工依据。跨页固定版本，冲突时重新加载。 |
| GET /{month}/adjustments | indicator、userId、q、revision、pageNum、pageSize 按需筛选 | 同一清单按七类区分，q 最多 120 字，区分未启用、未核算、已就绪。 |
| GET /{month}/adjustments/people | 人员检索及分页 | 只返回可选人员。 |
| GET /{month}/adjustments/editor-context | userId、indicator、revision | 预取写入版本、零次状态和可用操作。 |
| GET /{month}/adjustments/detail | 同上加一组定位条件 | 查单条任务或事项、原扣、实扣及变更依据。 |
| GET /{month}/adjustments/history | 同一目标与分页，可选定位条件及 focus | 查变更前后和原因，人工事项历史另支持 batchRevision。 |

定位条件使用 inputId、sourceType 与 sourceKey 组合、eventKey 或 changeId，互斥。依据为 LIMITED 时汇总数字和平均信息置空，不从局部明细推算。仅当 FULL、全范围授权且规则 3 的组长任务项有参与数据时返回 average。以下为取整前可核对的示例片段，个人分按同一指标取值。

```json
{
  "score": 51,
  "average": {
    "count": 4,
    "personalScore": 49,
    "participants": [
      {"userId":"11","displayName":"组长甲","personalScore":49},
      {"userId":"12","displayName":"组员乙","personalScore":52},
      {"userId":"13","displayName":"组员丙","personalScore":56},
      {"userId":"14","displayName":"组员丁","personalScore":50}
    ]
  }
}
```

## 写入与幂等

请求携带 requestId，格式 `[A-Za-z0-9_.:-]{1,96}`。同一操作者、动作、目标及请求号的相同内容可重放原回执，复用请求号改变内容返回冲突。修改后重新发起业务操作用新请求号。规则、权重、参与人和最终分数由服务端决定。

- `POST /{month}/calculate` 提交 requestId 和 revision，首次可空，重算带当前版。返回 revision、cutoffDate、state、pendingCount。与自动刷新复用相同核算路径。检查历史范围时不可调用此接口。
- `POST /{month}/freeze` 提交 requestId、revision、version（期间版本）。检查月份已结束、就绪、角色与来源未变、签批及既有冻结条件，返回 revision、periodState、version。
- `POST /{month}/users/{userId}/events` 保存一个人工指标完整组。提交 requestId、revision、version（个人版）、indicator、数值 auditVersion 2、events、confirmedZero、removalReasons。events 为空时 confirmedZero 必须为 true，非空必须为 false。替换已确认零次需 confirmReplaceZero 为 true。先按版读全组再保存，禁止把单页当成全组。
- 每条月表事项有组内唯一 eventKey，禁用 ZERO: 前缀，新增或变更必须带 description。每条移除的真实事项逐一提交 `{eventKey,reason}`。无 auditVersion 的旧格式保留兼容，但缺原因的真实删除、规则 3 下旧格式新增或变更表扬均拒绝，提示刷新后补填。
- `POST /{month}/adjustments/changes` 逐条提交，公共字段为 requestId、userId、revision、periodVersion、version（个人版）、indicator、operation、description（必填，最多 500 字）。回执带目标、month、requestId、revision、periodVersion、version、state、changeId、locator。刷新关联人员及两处入口，按新回执重新定位。

| operation | 目标与附加字段 | 限制 |
| --- | --- | --- |
| SET | SUPPORT 或 RD，inputId、fixedDeduction | 原扣为正，核定实扣从 0 至原扣，最多两位小数。 |
| RESTORE | 同上，inputId | 恢复原扣，省略 fixedDeduction。 |
| ADD | 人工项，event | 服务端生成键，替换零次时额外确认。 |
| EDIT | 人工项，eventKey、event | 保留现有键，重新校验整组。 |
| REMOVE | 人工项，eventKey | 原因取 description，保留历史并按剩余记录重算。 |

event 内容为 kind、quantity、provider、evidenceRef 与适用时的 recognizedPoints。新填或更改的提供部门和依据编号必填，分别最多 100、200 字。附件可选。逐笔提案允许并存，书面表扬必须说明认定原因。示例使用虚构版本，仅供隔离验证。

```json
{
  "requestId":"sample007-praise-1","userId":"991001","revision":"4",
  "periodVersion":"6","version":"1","indicator":"CUSTOMER","operation":"ADD",
  "description":"客户书面表扬，核实现场问题已解决",
  "event":{"kind":"PRAISE","quantity":1,"recognizedPoints":2.5,
           "provider":"验收部门","evidenceRef":"SAMPLE-01"}
}
```

## 页面与拒绝路径

- `/performance/reviews` 展示当期规则、版次、分项与总分。个人月表打开任务依据时区分本人奖扣与组长平均。只展示服务端授权的明细。旧版按历史说明展示。
- `/performance-adjustments` 与月表共用校验口径。任务只查改核定值，不新增删除来源。人工项允许逐条编辑，提案显示原始与封顶结果。组员隐藏人员管理入口，直接构造写入也要拒绝。标题、姓名及链接有最大宽度并换行，分页靠右。
- 403 REVIEW_DENIED 拒绝越权，404 REVIEW_NOT_FOUND 表示目标不可用。409 REVIEW_CONFLICT 提示重读最新版本或处理保护原因，409 REVIEW_MONTH_OPEN 提示当月流程尚未开放。422 REVIEW_INVALID 提示更正指标、分值、原因或字段。拒绝时不发布半份结果，不自动以新版本覆盖用户输入。

## 历史月份写入限制

- 已有发布版的历史月调用 calculate 时，除既有权限外，服务端必须存在匹配核算人和该月的单独授权，缺失返回 403 REVIEW_DENIED。请求参数不能替代审批。首次核算和当月核算不增加此项要求。成功回算按审批编号、人员、月份和版次留痕。
- 历史 events（含旧格式）和 adjustments/changes 只允许在原计分依据上调整。规则变化、来源快照缺失或不符返回 409 REVIEW_CONFLICT，提示另行授权回算。整笔拒绝，不生成新成绩或调整。审批没有解除签字、批准、冻结及其他人员保护。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 固化月表与调整查询、同版依据、逐笔维护、权限和拒绝路径。 |
| 1.0.1 | 2026-12-29 | 补充历史回算和历史月表保存的 403、409 拒绝条件及审计要求。 |
