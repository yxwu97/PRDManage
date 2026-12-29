# 月度考核和绩效调整接口契约

**版本** 1.0.6　**日期** 2026-12-24　[规格 FR-005～017](../spec.md) · [数据模型](../data-model.md)

沿用现有 Result(code,message,data) 与分页 items、total、pageNum、pageSize。下表 R 为 `/api/performance/reviews`，M 为 `R/{month}`，A 为 `M/adjustments`，U 为 `M/users/{userId}`。month 格式 YYYY-MM，日期 YYYY-MM-DD，时点为 UTC 带 Z。编号、revision、periodVersion、个人 version 均为十进制字符串。以下新增字段只在有权时返回。

## 1. 当前月和跨月

| 方法及地址 | 行为和可见范围 |
| --- | --- |
| GET R | 保留 month、岗位、关键字和分页条件。月表用户按原人员范围查分。附加 serverMonth、live、允许办理的 permissions。首次未发版明确显示计算中，禁止用预览数据标为已发布 |
| GET U 及 GET U/lines/{indicator} | 保留原月表人员、字段、原单裁剪和 revision 校验。已打开的计分依据按同版展示。过期提示重新核对，不能将隐藏分项推成 0 |
| GET M/refresh-status（新增） | 仅有该月考核查看权或当月调整入口资格者可查轻量状态。只含 serverMonth、month、revision、periodVersion、accessStamp、live，不含人数、得分和来源明细；不触发采集或发布 |
| POST M/calculate、POST M/freeze | 保留独立授权、版本和幂等规则。当前月无需手工核算即可查询与调整，既有手工入口不扩大权限。冻结沿用已结束月份、月末截止及完整性等校验 |
| PATCH U/feedback | 保持 PATCH。rating、feedback、selfConfirmation、approval 在上海当月及未来月份一律拒绝，包括清空、只改一个字段、组合写入和旧页面提交。次月首日 00:00 起按原角色和个人状态处理，避免自动填入或代签 |
| POST U/events | 原月表整组人工事项提交由 PUT 改为 POST。保持原月表人员查看及整组操作要求，按目标员工、类型和实际变更再次核对职责。不得仅凭调整入口资格使用整组路径或修改其他人。原月表没有组员人员管理计分行，该登记从调整清单维护 |

当前月状态示例（data）

```json
{
  "serverMonth": "2026-12",
  "accessStamp": "scope-example-17",
  "month": "2026-12",
  "revision": "11",
  "periodVersion": "12",
  "live": {
    "state": "CURRENT",
    "cutoffDate": "2026-12-23",
    "checkedAt": "2026-12-23T08:30:20Z",
    "publishedAt": "2026-12-23T08:30:04Z",
    "lastSuccessAt": "2026-12-23T08:30:20Z",
    "reasonCode": null
  }
}
```

- live 只适用于 ACTIVE 的当前月。未启用、未来、归档和已结束月份为 null，仍正确返回 serverMonth。第一版生成前 revision、periodVersion、发布时间为空。历史初始化缺少时间时显示“暂无记录”。状态含义见[数据模型](../data-model.md)，CURRENT 仅表示依据已检查，不代表业务已批准或 OA 完整。
- RUNNING 有旧版时标明上次成功时间及旧数据；FAILED、BLOCKED 显示可执行的核对提示，不用旧值冒充新值，不泄露他人签批身份。来源过期不能基于旧值提交。OA 单类失败按原规则保留最后成功事实和来源提示，不将来源提示等同于核算失败。跨月后原月自动刷新终止，保留有效月表和已保存调整。
- 同一用户打开多个页面只读状态，不因页面数量新增核算。可见页面每 10 秒最多一笔在途状态请求，恢复前台、切月即复核，销毁时停止。用月份和请求序号丢弃迟到结果。revision、periodVersion、serverMonth 或 accessStamp 任一变化时重新读取授权结果，全部未变才只更新状态。已开编辑保留用户输入、禁用旧版提交并提示刷新。历史和保存回执沿用稳定来源键、事项键或变更号重新定位。跨年时保持已选月份，刷新四项办理资格。清单不依赖先访问月表。
- `ReviewFeedbackService` 在身份与字段权限校验后、查询幂等回执前校验月份，提交前再校验。当前月的四项入口不开放，直接提交由有权用户收到 409、原因 REVIEW_MONTH_OPEN，提示次月办理。隐藏操作不抹去已存在内容。本人确认仍限本人，有待核人员时按已确认的个人与整月保护分别判断。

### 权限变化与正在查看的内容

- 每次 GET M/refresh-status 由服务端按当前登录人及所选月重新计算 [ReviewRefreshStatus.accessStamp](../data-model.md#4-既有字段与接口投影)。输入覆盖系统管理员身份、经办时有效岗位、该月目标人员范围、月表和旧档案查看权、可见字段与允许动作。按稳定顺序生成不透明标记，不能返回人员名单、原始权限组合或在不同用户之间复用缓存。相同授权快照保持稳定。权限判定独立于成绩版本及 live，历史月同样复核。读写请求分别按实时权限处理，客户端标记不能替代鉴权。
- 首次加载先取授权基线。可见页每 10 秒复核一次，重新进入、恢复前台、切月及会话更新时先复核再展示旧数据。即使月表仍可查、成绩未变，调整资格收窄也必须改变标记。完全失权按 401 或 403 处理。状态接口不缓存，不发起核算。
- 标记变化或身份失效时优先于编辑保留规则。立即递增本地请求序号，取消在途查询，清空旧范围的人员、筛选定位、清单、详情、依据、历史、回执、弹窗和草稿，通知同一会话的其他页签独立复核。拒收旧序号的响应。重读会话、context 和可用操作，仍有权才重新取数，否则退出受限视图。暂时无法复核时遮蔽原数据、暂停提交，恢复后重新校验，不能据此重放写请求。
- 仅成绩版本变化且权限相同时才保留输入并阻止过期提交。覆盖同一版号下仅失去调整权、完全失权、目标范围缩小和迟到响应四种场景。

## 2. 调整入口、范围和最小字段

| 身份 | 已启用月份的调整目标 | 允许动作 |
| --- | --- | --- |
| 系统管理员 | 该月所有考核人员，含组长。无角色可查待核原因 | 有有效岗位且未受保护时按下表操作 |
| 在任 SUPPORT_LEAD | 目标月初 SUPPORT_MEMBER，排除本人 | 技术支持、研发任务查改，五类人工项增删改查 |
| 在任 RD_LEAD | 目标月初 RD_MEMBER，排除本人 | 同上 |
| 其他人 | 只保留原有获准查看范围 | 不因拥有普通编辑、EVENT、CALCULATE 或原单权限新增调整写权 |

1. 认证信息新增布尔值 monthlyAdjustmentEntry，服务端根据 ACTIVE 状态及当前有效身份返回。作用限于显示绩效调整清单。登录、重新进入、跨月及权限变化后重读，不持久化为全局 VIEW。`GET /api/performance-adjustments/context` 继续返回 currentMonth、cutoverState、activationMonth、legacyLastMonth、canViewMonthly，补充 canViewLegacy。只具月度职责时不得借此查看启用前档案。原旧调整新增、详情、编辑、评论、附件及导出保持原鉴权。
2. 只对上述 context、明确列出的 A 路径及状态读取启用职责校验。月表完整查看、源单、附件、全月人数、无关人员和业务正文继续执行原权限。其余 reviews 路径保持原鉴权。管理员优先，按月初岗位筛人，操作时从有效分配复核组长资格，历史亦按当下资格复验。只凭组长不能查本人、其他组长和跨组调整。
3. 角色可见依据独立于原单权限。对有调整职责但无原单查看权者，自动项仅展示员工姓名工号、月份、类型、业务编号、计划日、完成日或截止日、逾期天数、规则原扣、核定、实扣、调整说明和实际变更差额。允许必要定位键、变更号、时间与操作者。标题、原始正文、无关人员、附件及原单跳转不得泄露，关键词也不能命中隐藏字段。人工事项仅含授权目标的类型、内容、次数或认定分、提供部门、依据编号、原因和获准的变更信息。
4. 另行判断绝对分数和总分权限。仅有职责时只给 scoreDelta、totalDelta 等获准差额，隐藏 beforeValue、afterValue 中无权读取的绝对分、基线总分及敏感字段。切勿先发整份历史再在页面隐藏。仅凭职责不返回月表待核总数。人员候选、混合列表、分页总数、详情、历史、已删除回执及已有导出先裁剪后分页。原业务单和整张月表仍须分别授权。

## 3. 调整查询、写入和重试

| 方法及地址 | 关键输入与结果 |
| --- | --- |
| GET A | 保留 userId、indicator、q、revision、pageNum、pageSize。返回原 Listing 和 serverMonth、live。首页取最新，翻页锁定版本。计算中、未开始、无匹配、无岗位、无权、无可扣任务分别提示 |
| GET A/people | 同一授权范围和筛选，返回可选目标、roleCode、actions、disabledReason，不能通过指定工号扩大可见人数 |
| GET A/editor-context（新增） | userId、indicator、revision 必填，限本职责内人工项。只返回目标身份、roleCode、indicator、revision、periodVersion、version、scoringMode、actions、provider、confirmedZero、eventCount、disabledReason。不取个人全表或整组事项正文 |
| GET A/detail、GET A/history | 保留原人员、类型、revision 和定位方式。当前版自动项用 inputId，跨版用 sourceType 与 sourceKey，人工项用 eventKey，删除及回执用 changeId。focus=true 定位本次保存，整组历史可按 batchRevision 核对。重读时复验目标和字段权限 |
| POST A/changes | 原命令保持单笔语义。成功后返回 month、userId、indicator、revision、periodVersion、version、requestId、state、changeId 及 locator；改查仍需重新鉴权 |

所有调整命令携带 userId、requestId、revision、periodVersion、version、indicator、operation 和 1～500 字 description。客户端不提交角色、操作权限、计分模式或整张成绩。编号和版本遵循原校验。下表按月表岗位列出可用操作。

| 指标 | 命令 | 限制 |
| --- | --- | --- |
| SUPPORT、RD | SET 传 inputId 和 fixedDeduction，RESTORE 仅传 inputId | 已有可调记录，核定值 0 至原扣分，任务本身不变 |
| STANDARD、TRAINING、CUSTOMER、MANAGEMENT、PROPOSAL | ADD 传 event，EDIT 传 eventKey 和 event，REMOVE 传 eventKey 及删除说明 | 沿用原事项校验；原已核零次的适用事项须显式 confirmReplaceZero。人员、月份、类型不可更换 |

MANAGEMENT 在两类组员的列表、详情、编辑、变更前后值、回执重读中均标记 `scoringMode=RECORD_ONLY`，显示“仅登记，不计分”。保留真实记录和删除历史，相关分差为 0。组长为 SCORED，5 分起每次减 2 分，最低 0。其他指标不因该标记改变。

未登录时返回 401，功能无权 403，目标不可见或不存在按现有隐藏规则 404，版本过期、受保护或同号异参 409，非法组合和分值 422。错误不带受限依据。请求号相同且内容相同的合法重试只返回原结果引用并复验资格。首次确认结果不明时先刷新核对，不自动再次发写请求。撤权、换月及明确关闭清空旧定位与敏感内容。

## 1.28.1 补充约定

- 原单可见性按当前业务参与关系复核。原单范围变化即使人员名单不变也更新标记。手工核算当月候选跨日时拒绝发布。个人月表和依据抽屉复用同版实时状态，历史显示 cutoffDate。
- 月表整组保存缺少 auditVersion 时保留非删除兼容。若要移除真实事项，返回 422 REVIEW_INVALID，提示刷新并逐条提供删除原因。新版用 auditVersion=2 及 removalReasons 对应每个被移除的 eventKey。

## 1.28.2 可见性复核

- GET refresh-status 可携带 previousRevision。若旧版低于当前版且需复核部分可见原单，previousAccessStamp 为按当前授权重算旧版及以前原单的标记，否则沿用 accessStamp 进行比较。只读月表和调整经办人均覆盖。两个标记均不得用作访问凭证。
- GET /api/performance-adjustments/context 可携带启用前的 legacyMonth（YYYYMM）。只在已启用且允许查看旧档案时返回 legacyAccessStamp，覆盖所选月份可见调整、员工和关联业务可读性。前端按可见页轮询及恢复前台复核，撤权清理在途查询和抽屉。
- 保留的成绩版本与最新进度分别显示。服务端当前月、展示月、成绩版本和月表版本一致时才使用对应实时信息。

## 1.28.3 展示版本与历史详情

- 月度考核与绩效调整的列表 GET 对已发布成绩返回 accessStamp，与列表在同一可重复读事务内读取。未发布时允许为空或省略。previousRevision 取当前展示成绩的 revision。列表先取得新版时，取消仍按旧版读取的状态请求并重新复核。未提交的编辑仍按展示版本判断授权。
- /performance-adjustments/:id 在正式启用后先定位档案月份，取得该月 legacyAccessStamp 后重读详情。可见页面每 10 秒和恢复前台时复核。范围变化或复核失败先卸载详情、评论及抽屉，再刷新会话。关联业务失权按最新投影展示，单条不可读时保留受限提示，失去入口资格时退出详情。
- 状态轮询落后于已展示版本时，个人月表及计分依据使用该版自身的核算状态。同版实时更新。轮询领先、仅 periodVersion 变化或已跨月时，保留旧表编辑的页面提示刷新，并禁止按过期版本保存。

## 1.28.4 同版与授权复核

- 刷新、两处列表、个人月表及计分依据的 live 增加十进制字符串 attemptSeq。无尝试为 "0"。依据另返回 periodVersion，完整与受限视图一致。仅在同一查询月、serverMonth、revision 和 periodVersion 内按序号比较，同一次尝试的终态优先于运行中，兼容旧响应时比较 checkedAt。不同发布版沿用原有待刷新与编辑保护。
- 历史考核打开调整时，个人汇总接口复核考核人员和原单可读性，context 的 legacyMonth 复核独立档案权限。每 10 秒可见复核，恢复前台立即检查。复核失败即撤下原数据，丢弃迟到请求，重新读取有权查看的内容。
- 工作区每 30 秒可见复核会话，月考授权标记变化或恢复可见时也复核。调整入口采用当前职责或独立菜单及查看权，打开路由仍须有职责或独立查看权。切换会话后旧响应失效。

## 1.28.5 历史人员与得分复核

历史调整清单的 GET /api/performance-adjustments/people 要求独立调整查看权，按 assessmentMonth 指定月份，支持 q 姓名或工号搜索、userId 精确查找、pageNum 与 pageSize 分页。仅返回该月可见调整中的去重责任人编号、姓名和工号。选项与总数共用当前和归档授权交集，禁止通用目录缓存回填。新月考启用后的月份走原月度人员入口。

历史工单和研发任务得分在可见期间每 10 秒及恢复前台时重读获授权的得分明细。权限收窄时以最新授权结果替换原明细，仍能看成绩的人员保留只读汇总。读取失败清空明细，迟到响应作废。

在同一查询月、服务端月份、成绩版号和期间版本内，列表、个人月表和依据共享最新核算尝试。即使轮询落后也按已收到的尝试顺序显示状态。展示状态不代替权限复核标记，换月或撤权后重新建立范围。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 规定实时月考、办理时间、七类职责、最小字段及页面联动。 |
| 1.0.1 | 2026-12-23 | 补充按用户及所选月份复核授权范围、同版撤权与旧响应清理的约定。 |
| 1.0.2 | 2026-12-24 | 登记旧版删除约束、原单范围复验及跨日和同版状态。 |
| 1.0.3 | 2026-12-24 | 记录跨成绩版号及旧档案的授权复核。 |
| 1.0.4 | 2026-12-24 | 补充展示版本标记和独立档案详情复核。 |
| 1.0.5 | 2026-12-24 | 补充尝试顺序、依据期间版本和历史考核及菜单复核。 |
| 1.0.6 | 2026-12-24 | 细化档案人员查询、得分复核和轮询落后时的展示。 |
