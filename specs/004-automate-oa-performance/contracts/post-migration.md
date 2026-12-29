# 全系统更新请求契约

**版本** 1.0.4　**日期** 2026-12-24　[FR-018～020、SC-006](../spec.md)

## 边界与基线

以下地址全部改为 POST。名称列分别省略 Controller.java 和 prdmanage-frontend/src/api 下的 .ts。1.27.4 有 26 个控制器、38 处 PUT 声明、40 个路径模板和 15 个前端文件内的 33 处 PUT。产品和评论的同一声明均映射两个地址。表中编号用于测试对照。实现时按实际注册映射、调用方和共享类型逐项复查，不以文本计数替代覆盖率。

| 序号 | 控制器 | 前端入口 | 目标路径 |
| --- | --- | --- | --- |
| 1 | Auth | auth | `/api/auth/password` |
| 2 | Comment | comment | `/api/{resource:rd-projects\|tasks\|issues\|presales-supports\|software-products\|device-models\|integration-projects\|integration-tasks\|performance-adjustments}/{targetId}/comments/{commentId}`<br>`/api/products/{resource:hardware}/{targetId}/comments/{commentId}` |
| 3 | Department | system | `/api/departments/{id}/roles` |
| 4 | Department | system | `/api/departments/{id}` |
| 5 | Department | system | `/api/departments/{id}/parent` |
| 6 | Device | catalog | `/api/device-models/{id}` |
| 7 | Device | catalog | `/api/device-models/{id}/images/{imageId}` |
| 8 | Device | catalog | `/api/device-models/{id}/thumbnail` |
| 9 | Device | catalog | `/api/device-models/{id}/compatibility/{softwareVersionId}` |
| 10 | Dictionary | system | `/api/dictionaries/{id}` |
| 11 | Dictionary | system | `/api/dictionaries/{id}/items/{itemId}` |
| 12 | Inbox | inbox | `/api/inbox/{id}/read` |
| 13 | IntegrationProject | integration | `/api/integration-projects/{id}` |
| 14 | IntegrationRecords | integration | `/api/integration-projects/{projectId}/contacts/{id}` |
| 15 | IntegrationRecords | integration | `/api/integration-projects/{projectId}/installed-devices/{id}` |
| 16 | IntegrationTask | delivery | `/api/integration-projects/{projectId}/tasks/{taskId}` |
| 17 | Issue | issue | `/api/issues/{id}` |
| 18 | MonthlyReview | monthlyReview | `/api/performance/reviews/{month}/users/{userId}/events` |
| 19 | OaIssueSource | oaSync | `/api/oa-sync/issues/{id}/customer` |
| 20 | OaPresalesSource | oaSync | `/api/oa-sync/presales/{id}/customer` |
| 21 | OaPresalesSync | oaSync | `/api/oa-sync/presales/settings` |
| 22 | OaSyncSettings | oaSync | `/api/oa-sync/settings` |
| 23 | OperationsSupport | issue | `/api/technical-support/operations/{id}` |
| 24 | PerformanceAdjustment | performanceAdjustment | `/api/performance-adjustments/{id}` |
| 25 | Permission | permission | `/api/permissions/roles/{roleId}/modules/{moduleCode}` |
| 26 | Presales | presales | `/api/presales-supports/{id}` |
| 27 | Product | catalog | `/api/products/hardware/{id}`<br>`/api/software-products/{id}` |
| 28 | Product | catalog | `/api/software-products/{id}/versions/{versionId}` |
| 29 | RdProject | rd | `/api/rd-projects/{id}` |
| 30 | RdProject | rd | `/api/rd-projects/{id}/parent` |
| 31 | RdProjectWork | rd | `/api/rd-projects/{projectId}/members/{userId}` |
| 32 | RdProjectWork | rd | `/api/rd-projects/{projectId}/task-packages/{packageId}` |
| 33 | RdTask | rd | `/api/tasks/{id}` |
| 34 | ReviewRole | monthlyReview | `/api/performance/review-roles/members` |
| 35 | Role | role | `/api/roles/{id}` |
| 36 | Role | role | `/api/roles/{id}/members` |
| 37 | User | system | `/api/users/{id}/roles` |
| 38 | User | system | `/api/users/{id}` |

## 授权和兼容性

- 路径、查询条件、请求体、原有空体语义、业务响应、认证、限流、并发版本和幂等规则不变。保留 workflowType 及各业务子类型。验证评论所有资源、软硬件、用户和字典等共享方法、按新增或编辑选择不同 URL 的表单。OA 出站本就使用 POST，保持第三方协议。不得通过代理、前端重试或方法覆盖将旧 PUT 转发成有效写入。
- 在 `ModulePermissionInterceptor` 读取已匹配 HandlerMethod 上的显式更新动作标记。原有按模块校验 EDIT 的更新必须仍校验 EDIT；原不走通用模块判断的操作继续走专属授权。`/api/performance/reviews` 保留月表专属校验，调整分支按[职责契约](reviews.md)单独判定。角色配置、OA 设置和系统管理仍限原管理员权限。密码修改仅针对登录用户，保留原密码校验、会话失效和审计约定；无权与错误密码不得被当成创建失败。
- 新建仍判 CREATE。按实际映射优先区分静态路径与编号路径，验证 tasks 的 batch-delete 和 historical-dates、issues 的 batch-status 和两种 historical 操作、presales-supports 的 batch-status 和 historical-status、technical-support/operations 的 batch-status 和 exports、integration-projects 的 merge。保留原 DELETE、EXPORT、VIEW 或 EDIT 语义，禁止靠 URL 末尾像编号推断动作。原 PATCH 反馈、GET 和 DELETE 不改方法。

### 编号更新与导出分流

路径表展示对外地址。Spring 映射对第 6、13、17、26、29、33、35 项的末段使用 `{id:[0-9]+}`，保留正数和 long 范围校验。不得给月份、模块代码或资源名套用数字约束。检查其他同层编号更新与固定 POST 的交集，按实际参数类型处理。业务记录地址和导出地址均保持不变。

| 资源 | 编号更新处理器 | 导出入口 |
| --- | --- | --- |
| device-models、integration-projects、issues、presales-supports | Device、IntegrationProject、Issue、Presales 的 update | POST /api/{resource}/exports |
| rd-projects、tasks、roles | RdProject、RdTask、Role 的 update | POST /api/{resource}/exports |

逐资源用实际注册的 HandlerMethod 核对数字编号到对应编辑处理器、exports 到 ExportController.export。按原模块策略分别使用有权和无权身份，支持分授时覆盖仅导出、仅编辑双向拒绝。导出不得进入编辑校验、变更版本或生成编辑审计，编辑不得触发下载。另回归 POST /api/exports 和运维专用导出。静态和通用导出路由均不计入 40 个更新模板。

### 跨域与调用方

- `SecurityConfiguration` 的允许方法去掉 PUT，允许原跨域 POST 与 OPTIONS。应用不注册 PUT 业务方法。直达服务的有效登录且有权、路径已存在的 PUT 期望 405，沿用 ApiExceptionHandler 的 4xx 封装。未登录、越权或跨域预检可先返回 401/403，均无业务写入。受限网络可能在到达服务前断开，不能凭此判定服务端拒绝通过。
- 更新 `specs/002-monthly-performance-review/e2e/monthly-review.cjs`、`specs/003-unify-performance-adjustments/e2e/adjustments-roles.cjs` 和 `adjustments-write.cjs` 的五个旧写入或监听点。原版本证据保留，更新活跃调用示例、交付说明、当前接口设计和验证脚本。仅负向拒绝测试可主动发出 PUT，不修改 Java 集合 put 等非 HTTP 用法。

## 发布和验收

一次切换前后端及自有调用程序。发布说明告知外部调用方改用 POST、打开过旧页面的用户刷新。切换时停止写入并等待在途请求完成，清除过时入口缓存，禁用混合版本流量。接口客户端超时、响应丢失或旧页报错均先查证保存结果，不自动重放。不存在 PUT 宽限期。

每个地址以有效身份、实际对象和有效请求体执行正反测试。先校验旧 PUT 不能改变数据、版本或成功审计，再用 POST 完成一次操作并核对身份与副作用。至少另测一次权限拒绝或参数失败。对分离权限的模块分别以仅新增与仅编辑身份核对，不得新增第二条对象。验证版本过期、重复请求、密码修改前后登录状态及原 POST 操作。对不允许 PUT 的测试入口采集正常请求方法、路径模板、状态与请求编号，密码、令牌、正文和人员分数不落日志。

## 1.28.2 提交结果核对

写操作无响应、网关超时或成功响应缺少有效业务结果时，提示先核对实际结果，再决定是否重新提交。明确业务错误和权限错误保留具体原因。查询和二进制下载保持原行为。使用 e2e/http-result.cjs 与 e2e/post-only.cjs 核对每次提交只有一次请求。

## 1.28.3 网关超时

POST、PATCH、DELETE 收到 HTTP 408 或 504，只有数字 code 和 message 时无法确认写入结果。提示先核对实际结果，不自动重发。明确返回业务拒绝且含 data.errorCode 时显示业务原因。403 拒绝、查询和下载沿用原反馈。

## 1.28.4 提交反馈

POST、PATCH、DELETE 在 408 或 5xx 下若仅收到 code 和 message，即使 JSON 可解析也提示先核对实际结果，不自动重试。明确应用错误包含非成功数字 code、message 以及非空 data.errorCode 时保留业务提示。普通权限拒绝、查询和文件下载沿用原有行为。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 按源码列出 38 处更新声明及对应调用方，定义 POST 单向切换和拒绝用例。 |
| 1.0.1 | 2026-12-23 | 明确七类编号更新与通用导出的匹配和授权验证。 |
| 1.0.2 | 2026-12-24 | 补充提交结果无法确认的处理与测试。 |
| 1.0.3 | 2026-12-24 | 补充 JSON 网关超时及明确业务拒绝的区分。 |
| 1.0.4 | 2026-12-24 | 覆盖仅有数字状态码和消息的 5xx 网关响应。 |
