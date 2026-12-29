# 月表与角色管理契约

以下为拟新增契约。统一前缀 /api，沿用 Result 的 code、message、data 和 PageResult 的 items、total、pageNum、pageSize。ID 与并发版本为十进制字符串，月份 YYYY-MM，日期 YYYY-MM-DD，事件时间带时区。所有写请求按当前用户授权，拒绝客户端指定分数合计、可见范围、授予权限或任意生效月。

## 角色管理

角色管理增加“绩效角色”分类。角色详情与人员角色页共享当前角色、下月角色及生效月。普通角色仍走 /roles 和 /users 原契约。部门继承选项排除四个绩效角色，已授权的管理员可单选、更换和撤销，清楚提示变更影响月份。普通权限配置入口不能修改绩效角色。

| 方法与路径 | 请求 | 结果与校验 |
| --- | --- | --- |
| GET /performance/review-roles | 无 | 四个 code、name、department、template、scopeKind。沿用角色管理查看授权 |
| GET /performance/review-roles/members | month、roleCode、q、pageNum、pageSize | 授权人员范围内的 userId、displayName、roleCode、nextRoleCode、effectiveMonth、version。可查未分配 |
| PUT /performance/review-roles/members | requestId、changes 数组，每项 userId、roleCode 或 null、version | 按原管理员成员维护权限校验，整批原子提交。限定四种编码，null 撤销。同人多条或多个角色拒绝。返回当月角色、已保存的下月分配与生效月份，月内变更不改当月成绩。明确更换无需先撤销 |

编码 SUPPORT_MEMBER、SUPPORT_LEAD、RD_MEMBER、RD_LEAD 与[规格](../spec.md)角色表逐行对应。启用前为已确认的首月准备，启用后服务器按上海业务月确定次月。禁止普通角色修改接口、部门批量关联、复制权限等路径绕过限制。

## 新月表

菜单“绩效考核”下增“月度考核”独立入口。列表按年月、角色、姓名或编号筛选，展示人员、角色、统计范围、状态、分项和合计。点击姓名进入月表，按需求清单 FR-09 的 11 列展示，点击分数查看依据并保留返回位置。标题、名称及按钮限宽换行，分页右下对齐。区分加载、无匹配、缺角色、来源待核、无权限和失败重试，切月丢弃旧响应。评定、反馈、本人签字确认与批准分栏，未填写留空。

| 方法与路径 | 请求 | data |
| --- | --- | --- |
| GET /performance/reviews | month 必填，roleCode、q、pageNum、pageSize 可选 | cutoffDate、revision、periodVersion、periodState、page。行含 userId、displayName、roleCode、state、scores、total、version |
| GET /performance/reviews/{month}/users/{userId} | revision | 岗位、指标行、有效人数、完成及未完成数、待核原因、独立反馈字段和版本 |
| GET /performance/reviews/{month}/users/{userId}/lines/{indicator} | revision、pageNum、pageSize | 分项基础分、加扣分、封顶保底结果、可见依据分页。任务列按[计分契约](scoring.md)，人工项目列事件类型、次数、认定值、提供部门 |
| PUT /performance/reviews/{month}/users/{userId}/events | requestId、revision、version、indicator、events、confirmedZero | 单指标整组替换。事件含 eventKey、kind、quantity、recognizedPoints、provider、evidenceRef。明确零次和空缺互斥，拒绝组员人员管理项，返回新版本与核算状态 |
| PATCH /performance/reviews/{month}/users/{userId}/feedback | requestId、revision、version 及明示的 rating、feedback、selfConfirmation、approval 字段 | 仅更新有权且实际提交的字段，记录填写人和时间。不得联动批准或冒签 |
| POST /performance/reviews/{month}/calculate | requestId、预期 revision，首次为 null | 由完整核算范围的授权者发起，返回 revision、cutoffDate、状态及待核数量。按月防重，失败保留原版 |
| POST /performance/reviews/{month}/freeze | requestId、revision、version（列表的 periodVersion） | 返回 periodState、revision、version，校验核算范围及独立冻结权限，条件不满足返回 409 |

示例输入为 PUT /api/performance/review-roles/members，正文 `{"requestId":"r17","changes":[{"userId":"42","roleCode":"RD_MEMBER","version":"3"}]}`。若已启用且当前为 2026 年 12 月，生效月为 2027-01。仅作为验收数据，不指定实际启用月。

## 权限及失败

- 角色管理请求沿用管理员边界，先于通用 PERFORMANCE 前缀判断。月表查询要求 PERFORMANCE.VIEW 和人员范围。考核角色本身没有授权效果。查看原始单据还须具备相应业务模块查看与对象权限。越界依据不返回标题、编号、原文或隐藏数量，不能对部分可见行重新算成完整成绩。无权核对完整指标时提示受限。
- 拟在原权限目录单独定义核算、事件维护、评定反馈、本人确认和批准记录能力，默认不给普通角色授权，分别校验月表范围和字段。本人确认额外要求本人身份。现有调整编辑权不自动等于新表写权。业务授权名单未确认前保持关闭。写请求同时在服务层复核。日志仅保留请求号、操作人、月份、对象标识、版本及结果码。
- 401 未登录，403 功能或字段无权，404 越界或不存在，409 版本冲突、冻结、旧入口只读或重复键不同内容，422 无效月份、角色或分值。相同请求号、操作者、动作、目标与正文重试返回原结果并再次验权。输入和结果版本不一致时刷新，禁止混用两版明细。

## 冻结与受限对账

冻结采用显式提交，月末不自动批准。正式冻结时点、授权名单和冻结后是否允许补录反馈须业务确认。未配置时正式操作关闭，隔离环境使用指定测试身份。校验完整人员范围、独立冻结权和[模型前置条件](../data-model.md)。月锁内重新检查版本、水位和未决事项，成功记录操作者、时刻、请求号、月份与结果版本。同请求重复提交只返回首个结果。并发重算或新差异造成前置条件失效时返回 409。冻结后仅允许查询，重算、事件及反馈写入返回 409，未授权请求先拒绝。后续如获准补录，另行明确可写字段并修订契约。

| 权限情况 | 响应与对账 |
| --- | --- |
| 有完整月表权限且证据全可见 | visibility=FULL。月表合计与同版分项、依据逐项对账 |
| 有月表权限但证据只部分可见 | visibility=LIMITED。仅返回授权证据与可见分页总数，不返回隐藏条数或可反推出隐藏信息的汇总。独立获准的完整成绩才可显示，未授权字段为 null 并提示受限。不得把子集得分替代整表。完整展示授权未确认时默认隐藏受影响分值和合计 |
| 无月表功能或人员范围 | 无功能权 403，越界 404。清单、人数、详情和下载均不泄露该人信息 |

清单、明细及既有导出在同一身份、范围、月份和版本下核对可见集合。旧档案仍按当前权限与历史范围交集读取，不绕过旧授权。对未获授权的原单不提供下钻。重试先验权再读取已保存结果引用，不在去重表复制敏感正文。

## 旧入口兼容

启用前旧查询与调整行为不变。启用后旧菜单显示“历史只读”，月份上限为 M 前一月。GET /performance、/performance/tasks、/performance/people、/performance/analysis、用户两类得分明细、工单、调整和任务下钻均由同一期间策略保护。旧默认月份回到最后历史月，显式请求 M 及之后的旧分数返回 409，跨界走势相应点留空且不得拼入新总分。保留原分页及下载格式，旧导出同样验 EXPORT、月份和范围。旧任务链接使用归档明细，不能从当前业务清单推回历史。

/performance-adjustments 的新增、编辑、删除、向导提交和针对旧调整的评论、附件写入在启用后拒绝，保留有权限的历史读取与附件下载。禁写仅限旧考核目标，不冻结普通业务任务。未确认新增月表导出和跨制度同比，本期不另增。

成员清单可传 userId 精确定位。角色维护仅系统管理员。月表查看复用 PERFORMANCE 的 VIEW 和人员范围。写权另需配置 prdmanage.review.grants，以逗号分隔的人员编号（用户主键）和动作组合，如 123:CALCULATE。默认空，即使系统管理员也不自动授权。核算、修改事件和冻结还要求完整范围。

## 运维核对

登录及 /auth/me 中 monthlyReviewEnabled 表示已正式启用或隔离演练，legacyLastMonth 为启用前最后一个月。仅隔离实例可设 PRD_PERFORMANCE_IT=true。未配置启用月时分配保留为演练数据，无正式分值。

单独的 POST /api/oa-sync/review-coverage 要求系统管理员和 CALCULATE，提交 requestId、workflowType、cutoffDate、runId。受控只读目录 prdmanage.review.manifest-directory 存放独立上游清单，命名为 类型-YYYY-MM-DD-批次号.json。结构为 {"complete":true,"orders":{"单号甲":"WORKING","单号乙":"DONE"}}。不可使用待核本地数据生成基准。无清单为 UNKNOWN，不发奖励。接口返回差异数量和原同步入口，按授权选择 FULL 或在运维工单中指定覆盖在途的 startDate，补采后用新批次重新核对。不得以核算动作直接调用远程 OA。

个人月表达到 READY 即可由本人签字或由获授权者记录批准，不要求全员完成。其他人员可继续补录。候选版本逐人核对已签或已批人员的分项、任务、责任关系和得分。未受影响者保留原值，直接变更已确认事件或来源变化涉及其依据时返回 409 并回滚整批，原版本继续可读，等待人工复核。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 定义角色、月表、字段授权、错误与旧入口只读契约。 |
| 1.0.1 | 2026-12-22 | 补充显式冻结、受限对账、幂等与调岗生效回显。 |
| 1.0.2 | 2026-12-22 | 明确独立授权及成员定位。 |
| 1.0.3 | 2026-12-22 | 明确演练开关、覆盖核对和补采流程。 |
| 1.0.4 | 2026-12-22 | 按个人确认保护核算。 |
| 1.0.5 | 2026-12-23 | 增加补采接口、来源提示及可见范围。 |
| 1.0.6 | 2026-12-23 | 记录月表规则、提示及人工调整入口。 |

## 月度考核来源与月初证据（1.26.1）

POST /api/oa-sync/review-backfill 接受 requestId、workflowType 和十进制字符串 runId。限系统管理员且具备完整核算权限，校验最新成功批次和当时的来源及人员映射。重试不覆盖旧证据，不修改业务单或生成成绩。无法复原时通过原授权同步入口取得新批次。核算只读本地快照，五类来源需按截止日分别核对独立上游清单。

月表清单在具备完整技术支持查看范围时返回 coverageReason，个人行返回 restrictedIndicators。依据明细 businessNo 与 label 按输入版本读取，旧数据不可用时显示缺失。详见[补采手册](../oa-backfill.md)。

## 规则 2 的启用与复核

后端参数 prdmanage.review.valid-tasks-from 取 YYYY-MM。未配置时沿用原期间规则。配置后，指定月份及以后的规则 1 月表在下一次成功按月核算或保存事件重算时启用规则 2。读取、签字、批准或冻结不触发升级，已采用规则 2 的期间不会因移除参数降级。已签或批准的规则 1 月表若涉及升级，整次核算暂停。旧包不能计算规则 2，回退时须核对数据库、程序、启动设置及回退点后的业务写入。

本地 2026 年 12 月起生效，admin 授权为 1:CALCULATE,1:EVENT，不额外开放签批与冻结。进入“绩效考核 → 月度考核”，先按月核算，再点击姓名和分项分数，在计分依据选择“编辑事件”。核实无事件可勾选“已核实为零次”，有事件时填写类型、次数、提供部门、依据编号和适用的认定分值，保存并重算。保留未修改事件，保存将替换该人该指标全部事件。

已核算的月表列表新增 ruleVersion。规则 2 按原技术支持授权返回 coverageReason，完整考核与技术支持范围才返回 oaWarnings 汇总。个人技术支持即使有分数也可有 reason。人工项 actual 区分默认计分、已核实为零次和事件次数。OA 对照清单、补采和核对接口保留，结果不替代计分资格。
