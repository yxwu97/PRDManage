# 绩效调整清单页面与服务契约

本文件约定拟新增的月度能力。保留原路由、原有数字记录详情及旧接口的语义。详见[业务要求](../spec.md)及[计分与发布契约](scoring.md)。

## 页面及月份

入口为 `/performance-adjustments`。复用 `PerformanceAdjustmentList.vue`、`ListFilters`、`BusinessResults` 及抽屉。顶部一个操作区、底部一个表格、一套分页。新月不提供分类型页签或多张表。

| 触发 | 页面行为 |
| --- | --- |
| 从菜单进入或重置 | 获取最新服务端上海业务月，选中该月，全部类型、清空员工与关键词、第一页并自动查询。不得套用旧模块缓存或上次核算月 |
| 从详情返回 | 恢复原查询月、类型、员工、关键词、页码和每页条数，重新读取当前有效版。用 `useListReturn` 区分菜单进入，页内抽屉关闭不重置 |
| 切换月份或类型 | 保留仍有效的其他筛选，人员不再可选时清除并提示。跨制度清除不通用的类型。回到第一页。加载期间旧月表格、总数、截止日和操作状态一起清空，迟到响应不得覆盖新查询 |
| ACTIVE 且月份早于启用月 M | 进入旧模块历史模式，保留原模块筛选及旧查询、详情、评论和附件读取，显示“历史只读”。沿用历史授权，不允许新增、编辑、删除 |
| ACTIVE 且月份不早于 M | 查询月度清单，显示核算截止日、当前版本及适用操作。无月表时保留所选月并提示先按月核算，不回到历史月。未来月提示尚未开始 |
| DISABLED 或 PREPARING | 保留原制度行为。准备期间遵守旧停写保护，不把管理员预览或月度菜单可见当作已激活 |
| 保存、恢复或删除成功 | 展示调整前后值和获权的实际分差。保留筛选，更新到返回的新版本并重载清单和打开的月表。删除末页最后一项回退一页，必要时继续回退至有效页 |
| 查询或写入失败 | 查询错误可重试。写入失败保留输入且不显示成功。版本冲突显示刷新入口，禁止静默重放旧编辑 |

顶部字段为考核月份、类型、员工、关键词、查询、重置、新增。类型值见下表，「全部类型」不传 indicator。员工显示姓名及工号，按字符串 userId 唯一选取。关键词在可见的业务编号、标题、说明和依据编号内匹配。

| 类型 | 关联指标 | 可用动作（还须通过授权及状态检查） |
| --- | --- | --- |
| 技术支持 | SUPPORT | 查看、修改最终扣分、恢复规则值 |
| 研发任务 | RD（产品研发） | 查看、修改最终扣分、恢复规则值 |
| 研发规范 | STANDARD | 新增、查看、编辑、删除 |
| 培训体系 | TRAINING | 新增、查看、编辑、删除 |
| 客户满意度 | CUSTOMER | 新增、查看、编辑、删除 |
| 人员管理 | MANAGEMENT | 仅两类组长，新增、查看、编辑、删除 |
| 合理化建议 | PROPOSAL | 新增、查看、编辑、删除，同人同月仅一笔 |

全部类型下新增只能选择五类人工事项，选定人工类型时预填，自动类型隐藏新增。统一列为考核月份、类型、姓名与工号、业务或事项名称与编号、原始分值、调整后分值、说明、操作人、时间、状态和操作。自动项明确标示“扣 N 分”，人工项用正负方向。未登记或不适用用短横线，零分必须显示 0。标题、人名、链接和文字按钮限宽换行，分页右下对齐，折行仍右对齐。

自动项详情显示流程、计划日、完成日或截止日、逾期区间、天数、原扣、核定、实际扣分、限制原因及影响。零值允许保存。编辑及恢复说明必填，支持撤销未提交输入。人工表单按指标限制事件类型，提供部门、依据编号、说明必填。删除二次确认，说明影响并收集原因。显示核实零次、默认分和真实零分的差别。打开后焦点进入抽屉，关闭后回到原行。

## HTTP 接口

统一返回 `Result<T>`，成功 code 为 200。路径月份与新查询使用 `YYYY-MM`，日期 `YYYY-MM-DD`，事件时间带时区。ID 和并发版本均为十进制字符串，禁止转为 JavaScript number。eventKey、请求号、业务单号是文本，保留前导零和大小写。分数用十进制数表示，空表示不可用。下文 `{base}` 指 `/api/performance/reviews/{month}/adjustments`。

| 方法及路径 | 入参 | 返回 data |
| --- | --- | --- |
| GET /api/performance-adjustments/context | 无，需调整查看权 | currentMonth、cutoverState、activationMonth、legacyLastMonth、canViewMonthly。按授权裁剪，非 ACTIVE 不宣告启用 |
| GET {base} | indicator、userId、q、pageNum、pageSize、可选 revision | month、cutoffDate、revision、periodVersion、ruleVersion、periodState、availability、emptyReason、allowedCreates、page |
| GET {base}/people | q（姓名或工号）、indicator、可选 userId、pageNum、pageSize | 同月授权范围的员工分页，含 userId、displayName、userNo、roleCode、version、可用动作及不可写原因。缺角色人员不得新建 |
| GET {base}/detail | revision、userId、indicator 和一种定位条件，见下文 | 授权范围内的记录、依据、分差、限制原因、行操作及同步后的定位信息。删除回执只返回变更摘要 |
| GET {base}/history | revision、userId、indicator、pageNum、pageSize，可选 changeId（可附 focus=true）、inputId、来源类型及稳定键、事项键或人工事项的 batchRevision | 同一人的有权调整历史。可按指标查已删除或失去当期资格的记录。changeId 由服务定位稳定业务键，不绕过对象授权 |
| POST {base}/changes | 下述调整命令 | requestId、month、userId、indicator、revision、periodVersion、version、state、changeId、locator。按返回的版本和定位信息重读详情 |
| PUT /api/performance/reviews/{month}/users/{userId}/events | 保留原整组请求，扩展逐笔说明、删除原因和零次替换确认 | 原回执及原有规则升级路径保留，详见[发布契约](scoring.md#4-单次发布与拒绝路径) |

- 分页沿用 `items,total,pageNum,pageSize`，页码从 1 开始，默认每页 10，可选 10、20、50、100。q 去除首尾空白，最长 120 字符。业务搜索按字面匹配。查询时固定同一月表快照，翻页带 revision，失效提示刷新。首次加载和保存后刷新可不传旧 revision。
- availability 表示期间，emptyReason 仅描述已核算月的授权查询结果。查询不触发核算、补采或创建空月表。
- 自动分支从当期月表获取 `INCLUDED` 且 `overdue_days > 0` 的任务，包括核定为 0 的记录。人工分支只取 VERIFIED 事件。两个分支使用相同月份、人员、类型及对应授权，再 `UNION ALL`，统一排序后分页。默认按 userId、上表类型次序、来源类型、业务键或事件键排序，追加同版行标识作为稳定尾键。总数和明细共享条件。禁止按类型分别分页后拼接。
- 行的共同字段为 month、userId、displayName、userNo、roleCode、indicator、title、businessNo、description、status、changedByName、changedAt、version、changeId、actions。自动项另带 inputId、sourceType、sourceKey、overdueDays、originalDeduction、fixedDeduction、effectiveDeduction。人工项另带 eventKey、kind、quantity、recognizedPoints、provider、evidenceRef、signedPoints。状态为 ORIGINAL、ADJUSTED 或 MANUAL。人工首次登记前值为空，修改时可从最近变更读前值。历史元数据缺失明示，不能将原事件误判为默认。
- 月表依据 `GET /api/performance/reviews/{month}/users/{userId}/lines/{indicator}` 同步扩展。原 deduction 展示实际扣分，另给原扣、核定、说明及有权查看的变更引用。新增人工表单根据同版月表和该指标依据取得 version、confirmedZero 和既有事件，不能按当前页推断整组为空。

### 空结果与访问边界

按以下顺序判断。权限拒绝优先于返回任何员工资料、统计或期间状态。缺少模块查看权返回 403。指定员工或详情目标不存在、不可见时均返回同一 404，禁止提示是否有隐藏数据。

| 条件 | availability | emptyReason | 提示 |
| --- | --- | --- | --- |
| 未来月 | NOT_STARTED | null | 考核月尚未开始 |
| 无已发布版本 | NOT_CALCULATED | null | 请先按月核算 |
| 已选可见员工且明确缺少当月角色 | READY | MISSING_ROLE | 尚未分配绩效角色，禁止新增 |
| 已核算，指定自动类型且未填关键词，授权范围内无扣分行 | READY | NO_VISIBLE_DEDUCTIONS | 当前可见范围内无扣分记录 |
| 其余授权查询的总数为零 | READY | NO_MATCH | 没有符合条件的记录 |
| 授权总数大于零 | READY | null | 正常展示，页码越界时回到最近有效页 |

所有空结果保留所选月份并清空旧操作，是否允许新增以本次授权结果为准。员工缺角色只能依据已授权的当月名单判定。所有空页总数按授权结果返回，不能为判断原因查询受限记录是否存在。无源数据和全部源数据均不可见的查询应给出相同响应。期间可查不代表可写。

### 保存后定位

- 详情定位四选一。支持本版 inputId、同月目标员工的 eventKey、成对传入 sourceType 与 sourceKey、或本次 changeId。后两者由服务端核对月份、用户、指标、来源权限和当前归属后解析。混合条件或缺半个来源键返回 422。不得使用前版 inputId 猜测新行。
- 清单成功回执的 locator 按操作返回。SET、RESTORE 返回新 revision 对应的 inputId 和不变的 sourceType、sourceKey。ADD、EDIT 返回实际保存的 eventKey，含新增时服务端生成的键。REMOVE 返回被移除的 eventKey 及 deleted=true。changeId 对应主操作的变更记录，替换零次时指新增的真实事项。
- 写后用返回的 revision 与定位条件请求详情，不依赖当前页或当前关键词。删除用 changeId 核对授权的删除摘要、原依据和实际分差，无须当前行存在。此能力随删除交付，完整历史分页随后接入。列表保留筛选刷新，编辑后行移出筛选范围仍能复核本次结果。
- 若又有新版本发布，旧详情请求返回 409。刷新后按稳定来源键或 eventKey 读当前状态，原次差异按 changeId 区分前后版本，不能把最新结果当作原次回执。权限变化重新裁剪或拒绝，不能直接回放旧分数。

## 写入命令

清单写操作均走 changes，严格按 operation 校验字段和[人员写入范围](#人员写入范围)。共同必填 requestId、revision、periodVersion、version（个人版本）、userId、indicator、operation、description。请求号为 1～96 位字母、数字或 `_.:-`。说明去除首尾空白后 1～500 字符。操作人和时间由服务端取得。写后按[保存后定位](#保存后定位)重新读取。

| operation | 所需字段及限制 | 按目标判定的动作 |
| --- | --- | --- |
| SET | inputId、fixedDeduction，限自动项，0 至当前原扣分，最多两位小数。首次及再次修正相同 | EDIT |
| RESTORE | inputId，要求现有核定，取消固定值并按规则计算，禁止填写新分值 | EDIT |
| ADD | 新事件内容，服务端生成新 eventKey。已有 ZERO 时需 confirmReplaceZero=true | CREATE |
| EDIT | eventKey、完整事件内容。禁止换人、改月、换指标 | EDIT |
| REMOVE | eventKey 和删除原因，删除该人该指标的指定事件，禁止对自动项执行 | DELETE |

自动项修正示例，数字仅作说明。

```json
{
  "operation": "SET",
  "requestId": "demo-202611-001",
  "revision": "6",
  "periodVersion": "8",
  "version": "0",
  "userId": "991001",
  "indicator": "SUPPORT",
  "inputId": "12001",
  "fixedDeduction": 0,
  "description": "按当月复核单免扣本条"
}
```

人工新增示例，与上例相互独立。

```json
{
  "operation": "ADD",
  "requestId": "demo-202611-002",
  "revision": "6",
  "periodVersion": "8",
  "version": "0",
  "userId": "991001",
  "indicator": "STANDARD",
  "description": "代码审查缺少确认记录",
  "event": {"kind":"VIOLATION","quantity":1,"provider":"研发中心","evidenceRef":"DEMO-01","recognizedPoints":null}
}
```

- kind、quantity、recognizedPoints 见[计分契约](scoring.md)。新录入沿用现有表单限制，provider 为 1～100 字符，evidenceRef 为 1～200 字符，事件键最长 128 字符。既有月表接口及存储分别支持 200 和 512 字符。历史长值在展示、回填、编辑其他字段与跨版复制时必须完整保留，原接口继续兼容，禁止静默截断。清单不可提交合计、奖励、角色、原始分或原始业务日期。
- 原月表整组保存继续接收 revision、version、indicator、events、confirmedZero、requestId。原月表空组仅在 confirmedZero 为真时作为核实零次。恢复为无记录通过清单 REMOVE 完成。
- 在同一请求作用域内相同请求号和内容只执行一次。目标使用月及人员等短值，完整载荷参与一致性比较。独立修改必须换请求号。重试先复验原对象授权，已删除目标从原版本检查。成功回执只含稳定引用，详情和历史按最新权限重新取得。

## 整组变更与审计

1. 新月表客户端在原 PUT 上附 auditVersion=2，新增、修改的每个 events 元素提供 description。删除用 removalReasons 数组逐项提交 eventKey 和 reason，包含清空真实事项并确认零次时移除的每一项。原因与说明去除首尾空白后为 1～500 字符。未变项保留原说明和历史引用，不制造修改。
2. 服务端按原版本和目标版本事件键求差。删除原因必须与移除的真实事件键一一对应，缺项、重复、额外项、跨指标键或空原因返回 422，整组不写入。替换已核实零次由新界面显式确认并提交 confirmReplaceZero=true，系统在同版记录 CLEAR_ZERO 与 ADD。明确核实零次记 ZERO，系统动作使用真实操作标签。
3. 兼容旧版无 auditVersion 的整组请求。原字段与零次切换沿用原契约，保留已有说明，缺失的新说明或移除原因在历史中显示“旧版月表未提供说明”或“旧版月表未提供删除原因”。缺失标记由服务端生成，不能用原事件说明冒充删除原因。提交扩展字段却未声明版本、或声明未知版本时返回 422。新旧格式一律复核实际动作、签批、版本及授权，不得通过删去字段取得额外权限。
4. 新清单 REMOVE 以必填 description 作为删除原因。两入口均按事件键保留操作者、时间、来源、原依据、前后值和请求号。保留真实的操作前后分差，若有正常重算另列事件净影响。整组的总分差只展示一次。

### 两入口复核

- `revision` 指当前可见月表版本。原 PUT 保存后用回执版本作为 `batchRevision`，按本月、本员工、本指标及变更目标版本定位整批。批次版本为正整数十进制字符串，仅限人工事项历史，与其余定位条件互斥。无匹配返回空页。旧月表版本按原契约返回 409，刷新后保留原批次定位并复验权限。
- 整组保存和清单替换零次产生的多笔审计均保留。跨页查询只在每批第一条可见记录显示授权的整批分差。单条查阅时按该次查询范围显示。单独的事件奖扣与封顶、保底后的实际分差分别展示。
- 自动扣分历史行按原版输入返回 `businessNo`、`plannedOn`、`completedOn`、`overdueDays`、`overdueStart`、`overdueEnd`。未完成使用原变更的 `cutoffDate`，旧值缺失时显示空标记。详情使用 `fromRevision`、`toRevision`、`origin` 标明上次变更，与当前月表得分区分。
- 清单和详情以最新变更说明作为 `description`。旧月表编辑未提交说明时标明缺失，保留的原文通过 `retainedDescription` 单独呈现。关键词可检索两者。月表事件仍返回原事项说明，避免下次编辑把缺失标记写入原事项。

## 人员写入范围

本期月度调整使用以下服务端判定。当前系统管理员身份优先，组长取操作时已经生效的绩效角色，目标取当月已发布个人月表对应的月初岗位。同类型全部组员均适用。禁止由前端传角色、部门或组员列表决定范围。

| 当前操作者 | 可维护的目标岗位 | 目标动作 |
| --- | --- | --- |
| systemAdmin | SUPPORT_MEMBER、SUPPORT_LEAD、RD_MEMBER、RD_LEAD | 适用项 CREATE、EDIT、DELETE |
| SUPPORT_LEAD | SUPPORT_MEMBER | 适用项 CREATE、EDIT、DELETE |
| RD_LEAD | RD_MEMBER | 适用项 CREATE、EDIT、DELETE |
| 其他、资格已失效或无可验证角色 | 无 | 无 |

- 清单及原月表 PUT 统一执行目标授权。非管理员不允许自调。只有管理员可维护组长本人的事项，MANAGEMENT 仅组长适用。自动项限 EDIT，SET 和 RESTORE 均不得转为新增或删除。人工项按增、改、删差异逐项判定，确认零次、撤销零次和替换事件同样受人员限制。
- 上表是月度调整的业务写权。具备所需查看及对象可见范围的组长无需另授全员绩效范围、全局 EVENT 或通用增删改权限。旧 EVENT、ALL、普通增删改或 CALCULATE 均不能单独放行，也不能扩大组长范围。保留旧月表读权限、原始单据授权和启用前归档规则，不修改通用角色或其他月表动作。
- 按已登录身份和生效角色重新验权，预览中的下月角色不能提前使用。保存前、提交前和重复请求都需验证。员工候选、详情、清单行及月表个人详情按目标给出允许动作。月表个人响应增加 adjustmentActions（按指标返回动作集合），不以全月 permissions 中是否有 EVENT 决定某人可编辑。allowedCreates 只作类型提示，最终以目标与岗位校验为准。
- 原月表保存保留旧请求与回执结构。管理员继续按原规则重算。组长若会触发规则升级或使其他人的成绩、依据发生变化，整次返回 409，提示先由有核算权限的人员核算。禁止借整组保存或改请求格式跨人写入。

## 权限与错误

1. 新清单需要 PERFORMANCE_ADJUSTMENT.VIEW 和 PERFORMANCE.VIEW，人员范围取交集，两个部门范围分别绑定。自动项再按 RD_TASK、ISSUE（BSCM04）、PRESALES_SUPPORT（其余四类）校验具体业务对象。历史以原归属及当前权限核对，无法证明可见则不展示受保护内容。访问具体业务页面还要满足原路由条件。
2. 两个入口的月度调整均执行[人员写入范围](#人员写入范围)和目标、来源校验。原月表普通查看仍沿用 PERFORMANCE 权限。月表写入同样核对调整与考核的查看范围交集，不能借更换入口跳过授权。
3. 未获完整依据范围不展示受限总分、分差、隐藏记录数或不可见业务字段。授权过滤在总数及分页前生效。读明细、操作、重试和历史按同一规则。现有历史接口遵守原契约，不新增导出和附件。
4. 采用现有异常结构，返回错误码和请求标识。401 未登录，403 REVIEW_DENIED 缺动作权限，404 REVIEW_NOT_FOUND 目标不存在或不可见，409 REVIEW_CONFLICT 制度或版本不符、重复号异文、受保护、来源变化或并发覆盖，422 REVIEW_INVALID 非法业务字段。通用分页或认证错误沿用项目原错误码。未授权时不得通过不同响应泄露隐藏目标。

## 保存回执与历史定位

- 显式按月核算返回全月待核人数。月表整组保存仅向绩效和绩效调整两个模块均有查看权限且数据范围均为全部的人员返回 `pendingCount`。其他回执省略该字段。同一请求号重试仍检查当前写入权限和统计范围，不重复发布。
- 月度考核、个人月表及调整清单展示同一发布版 `revision`。模板预览和未核算状态不显示版号。规则升级或会影响他人成绩时拒绝整笔调整，提示无核算权限者联系有权限的人员，两入口均由用户刷新后核对。
- 有效任务按来源类型与稳定键查历史，人工事项按事项键查历史。退出当月计分、改派或删除后仍按原变更对应版核对人员和记录，再校验当前授权。当前详情及 `inputId` 仍要求属于指定当前版。不可见和不存在均返回 404，当前可见且未调整的记录返回空页。
- `focus=true` 只用于带 `changeId` 的首个定位请求。按授权后同一条记录的变更版本、变更号降序，返回该变更所在的整页及实际页码。后续翻页省略 `focus`。重查保留清单月份、人员、类型和关键词，撤权时清空旧依据。
- 历史行同时返回同版已授权人员的 `displayName` 和 `userNo`。保存回执按目标 userId 核对姓名和工号，不从筛选项推测。收到同月发布通知即取消旧历史请求、清空旧依据并提示刷新。刷新以当前版重新校验原来源类型和稳定键、事项键或变更号，不重放保存。
- 个人月表沿用 PERFORMANCE 查看范围。仅在原单均可见且绩效人员范围为 ALL 时，组长月表才返回完整 `memberCount`。人员范围受限时省略该字段，不显示子集人数。个人计分范围及组长去重规则不变。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 明确清单交互、按月查询、逐条写入、错误和授权合同。 |
| 1.0.1 | 2026-12-23 | 补充权限边界、空结果、跨版定位、整组审计和旧请求兼容。 |
| 1.0.2 | 2026-12-23 | 说明批次定位、历史业务日期、原说明和调整分差的版本归属。 |
| 1.0.3 | 2026-12-23 | 补充整组回执统计范围、稳定键历史、跨页定位及两入口版本和冲突处理。 |
| 1.0.4 | 2026-12-23 | 约定组长人数可见范围、历史行人员标识与同月更新后的重新定位。 |
