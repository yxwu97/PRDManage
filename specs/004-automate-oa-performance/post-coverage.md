# POST 迁移验证台账

**版本** 1.0.1　**日期** 2026-12-24

基线 38 处声明、40 个模板、33 处自有前端方法及 5 处月表脚本调用。按[契约](contracts/post-migration.md)展开共享类型。下表定位处理器，逐项复核有效 POST、无权或无效输入、旧 PUT 405 与前后业务版本。密码另核会话失效。静态导出、批量、合并对照单独执行。未执行的业务校验不得以映射测试代替。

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

## SC-006 实测

在 V34 的 prdmanage_rbac_it 专库上启用 PRD_RBAC_IT，执行 Maven 测试选择器 `Post*IntegrationTest,RbacAuthorizationIntegrationTest,PostOnlyContractTest`。最终 49 项全部通过，0 跳过。按接口合并去重后为 48 个具体地址，均有成功的 POST 和旧 PUT 拒绝结果。共享的 10 类评论逐个构造业务对象。所有地址另以错误正文检验拒绝路径。以下编号对应上表。

| 编号 | 实测载体 | 核对内容 |
| --- | --- | --- |
| 3～5、10～12、25、34、36～38 | PostAdminUpdatesIntegrationTest | 11 个更新，部门、字典、用户、角色等版本、数量、越权和重放。已读重复不改时间，权限同参重试不重复审计，绩效角色同号异参拒绝 |
| 2、14～16、30～32 | PostBusinessUpdatesIntegrationTest | 16 个地址，评论与项目记录更新，逐项核对审计和数量。15 个带版本的重放 409，成员编号不一致 422 |
| 7～9、19～23、24、27～28 | PostCatalogSupportIntegrationTest | 12 个地址，图片、缩略图、兼容性、产品、运维同单、客户、两类 OA 设置和旧调整。对比同体旧方法前后业务字段与审计，POST 后核对更新 |
| 6、13、17、26、29、33、35 | PostResourceIntegrationTest | 七类编号编辑、静态导出、通用导出。有效编辑仅一次审计，重放冲突未二次修改，CSV 类型与导出审计符合预期。六类资源分开授权，角色管理依旧限管理员。未发生误新增或编辑导出串路 |
| 1、18，另重复核对 22 | [页面回归](e2e/post-only.cjs) | 25137 / 28037，合成账号。页面强制拦截 PUT，独立测试客户端在每次实际提交前用同一有效请求体探测旧 PUT，配置、事件和两次密码共四次均 405。页面仅发 POST。模拟超时只触发一次，刷新后能核对。改密后原会话 401，新密码登录成功，恢复合成密码后再次验证 |

切换时前端、服务端和维护脚本一起更新。使用旧缓存的用户刷新页面后再提交。外部客户端按原 URL、参数和版本把原 PUT 改为 POST。网络报错先查询结果，禁止换方法重发。没有外部系统实测或生产发布。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 固定原业务入口和自有调用方基线。 |
| 1.0.1 | 2026-12-24 | 补充 48 个实际地址、重放、权限、导出及浏览器证据。 |
