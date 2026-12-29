# Web 入口和业务接口契约

以下为拟实施的增量约定。公共前缀 /api，沿用现有认证、结果包、字段错误、分页和下载格式。示例以当前 main 为准。

## 导航和页面

| 入口 | 行为 |
| --- | --- |
| AppShell 项目工作区“技术支持” | /presales-supports?tab=COM04，沿用 PRESALES_SUPPORT 菜单权限 |
| /presales-supports 未传 tab | 恢复 SER01 及原查询条件。历史售前详情、项目链接、工作台和统计下钻不变 |
| 显式 tab | 固定顺序 工作任务 COM04、售前支持 SER01、施工申请 BSAL05、运维支持 BSCM04、售后支持 SER02。非法值提示并提供返回入口，不查询全量 |
| 详情、编辑、新建和返回 | 保留原业务路由，清单使用 tab，支持详情使用 workflowType 区分流程，保留应用内安全的 from；按对象类型恢复清单，再返回原下钻来源。运维使用工单详情和编辑，保留运维上下文 |

仅渲染一套生效的工具区和结果区。支持类复用 PresalesList 的全部筛选、列序、排序、抽屉及分页，按类型替换名称及按钮文案。运维复用 IssueList 的字段和操作，无新建入口。页签可键盘选择，当前项明确标识。名称、标题和链接限宽换行，分页窄屏仍右对齐。切换时清空勾选及弹层，取消上次请求或按访问标识、类型和请求序号丢弃迟到响应。空、错误、无权限分别提示。

## 四类支持记录

参数 workflowType 放在查询串，取 COM04、SER01、BSAL05、SER02。未传按 SER01，显式空值、未知值和 BSCM04 拒绝。缺类型的详情链接可经 GET /api/presales-supports/{id}/workflow-type 按可见范围解析类型，业务接口缺省仍为售前；新类型内部链接必须携带类型。响应 Summary、Detail 追加 workflowType。类型不可通过编辑修改。

| 方法与路径 | 请求与结果 |
| --- | --- |
| GET /presales-supports | 在原 q、status、oaPending、字典、关联、人员、日期、逾期、sort、pageNum、pageSize 上增加类型，默认第 1 页每页 10 条。先限定类型和数据范围，再计数、排序、分页 |
| POST /presales-supports | 按当前类型及原 Create 字段建单，成功返回详情，初始未分派，无来源 |
| GET、PUT /presales-supports/{id} | 读详情、按 version 更新，校验真实归属，成功返回最新详情 |
| POST /presales-supports/{id}/transitions | version、action 及原动作字段。ASSIGN、RESOLVE、RETURN、CLOSE 见[状态规则](../data-model.md) |
| POST /presales-supports/batch-status | items 为 1–100 个唯一 id 和 version 对。targetStatus 为 RESOLVED 或 CLOSED，completionDateMode 为 TODAY、REQUIRED 或 EXPLICIT。仅显式日期模式提供 actualCompletionDate。返回 changedCount、skippedCount |
| GET /presales-supports/{id}/oa-source、POST 同路径下 /acknowledge | 读取本类型来源，手工单无来源。确认时提交 contentHash，保留原权限和冲突校验 |
| POST /presales-supports/exports | filters.workflowType 必须随当前筛选发送，缺省 SER01，沿用 sort 和 format。导出所有符合条件的可见行，超过现有限额明确报错 |

调用示例为 GET /api/presales-supports?workflowType=COM04&pageNum=1&pageSize=10。清单与导出都由 PresalesFilter 构造相同条件。历史状态管理仍限 SER01。公共评论、文件、关联和消息按授权后的真实目标生成带类型链接，不能仅凭原始编号定位。

## 运维支持

新增限定前缀 /api/technical-support/operations，服务端固定工单资源和 BSCM04 来源。此入口校验技术支持入口可见性，再校验 ISSUE 对应操作及对象范围。原 /api/issues 权限、范围与操作不变。不得以新增路由绕过原授权、版本或审计。

| 相对限定前缀 | 契约 |
| --- | --- |
| GET 根路径、GET /{id} | 复用工单查询参数、分页及详情格式。来源存在性与原工单数据范围取交集，不依赖是否待维护 |
| PUT /{id}、POST /{id}/transitions、POST /batch-status | 沿用 IssueController 对应请求和结果。校验每个工单来源和版本，调用原服务，原入口刷新可见 |
| GET /{id}/oa-source、POST /{id}/oa-source/acknowledge | 仅开放原工单已有的来源读取、核实能力，沿用对应权限和摘要 |
| POST /exports | 沿用原导出请求和工单字段。由受限入口固定来源，复用 IssueExportAdapter 及导出权限、上限、审计和下载格式。不得转发成无范围的普通工单导出 |

限定入口不提供创建或第二套同步。进入详情后仍使用限定访问方式。不能通过更换参数移除来源约束；普通工单页面继续走原接口。

## 拒绝和对账

- 未登录 401，功能权限不足 403；不可见或来源不匹配的对象按原隐藏策略返回 404。版本或来源摘要过期 409。无效业务字段 422，格式错误沿用原绑定错误。返回 requestId，不回显敏感内容。
- 可见无编辑权限者只能查看，导出另验 EXPORT。批量混入越界、重复或旧版本对象时无部分写入；状态不适用按既有规则统计跳过。无工单查看权不返回总数。
- 两条通用导出路径 /api/{resource}/exports 和 /api/exports 共用过滤和授权，不允许未知类型回退全量。原工单导出不承担运维页导出。列表、计数、抽屉、明细和导出统一核对同一时点的可见 id 集合。

## 运维入口权限矩阵

| 技术支持查看 | 工单查看 | 工单编辑 | 工单导出 | 运维入口结果 |
| --- | --- | --- | --- | --- |
| 否 | 任意 | 任意 | 任意 | 入口及限定请求拒绝，原工单入口不变 |
| 是 | 否 | 任意 | 任意 | 提示无权限，不返回记录或总数 |
| 是 | 是 | 否 | 否 | 查看 |
| 是 | 是 | 是 | 否 | 查看及原工单允许的编辑、流转、批量 |
| 是 | 是 | 否 | 是 | 查看和导出 |
| 是 | 是 | 是 | 是 | 查看、导出及原工单允许的编辑、流转、批量 |

每行均同时核验菜单和直接请求。所有允许操作继续校验原工单数据范围、来源和动作权限。来源核实沿用原专门规则。以一张无权访问的来源单和一张有权访问的手工单作反例，均不得从限定入口读取或修改。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 明确导航、权限矩阵和清单读写协议。 |
| 1.0.1 | 2026-12-22 | 补充原单权限矩阵和详情类型解析。 |
