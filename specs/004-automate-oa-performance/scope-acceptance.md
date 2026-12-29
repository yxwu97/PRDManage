# 绩效调整职责与人员管理验收

**版本** 1.0.1　**日期** 2026-12-24

## 结论

隔离环境实测 72 个正向组合全部通过。支持组长、研发组长各用一个无调整菜单、无原单权、绩效范围仅本人的账号，从工作区完成扣分核定、恢复和组员人员管理增改删。两类组员的登记不影响成绩。管理员维护两类组长时，人员管理从 5 分扣至 3 分，删除后恢复 5 分。

本轮由自动化操作。SC-005 两位组长真人独立操作尚未验证。部分失权场景以模拟响应覆盖，详见下表。未在工作区或正式环境修改业务数据。

## 实测范围

2026-12-24 使用 002、003 合成样本和 [职责隔离脚本](e2e/adjustment-scope.sql)，测试考核月 2026-11。浏览器入口 127.0.0.1 的 25137，后端 28037，数据库 prdmanage_review_e2e7 的 23437，Redis 26437。运行前已有激活后备份。测试后将副本交集成负责人重置。

后端使用阶段候选 `.local/plan004/browser/app.jar`，SHA-256 为 `056A216B0E9DEFDE0F617A9989A698E2250EE2DAE42D1A191229D6F1AF013035`。该包早于补齐新增与删除快照空侧计分标记、旧快照按历史岗位回读的兼容修改。两处修改另由 ReviewManagementIntegrationTest 覆盖，最终构建和复跑结果见[总验收记录](acceptance.md)。

| 身份 | 自动项查改 | 人工项增查改删 | 合计 | 结果 |
| --- | ---: | ---: | ---: | --- |
| 管理员 | 4 | 20 | 24 | 24 项通过 |
| 支持组长 | 4 | 20 | 24 | 24 项通过 |
| 研发组长 | 4 | 20 | 24 | 24 项通过 |
| 总计 | 12 | 60 | 72 | 72 项通过 |

[矩阵](e2e/adjustment-matrix.csv)和[请求脚本](e2e/adjustment-scope.cjs)通过代理调用实际服务。每次保存都按变更号重读详情及历史。两个自动项另外验证恢复规则值。受限账号的响应不含标题、节点、无权绝对分、基线总分或待核人数，按隐藏标题检索返回零行。验证了本人、其他组长、跨组、无岗、指定目标伪造、旧清单及整张个人月表拒绝。组员人员管理变更后复核各分项和总分，并在修改后执行重算。删除保留原依据和删除原因。该组完成于月表第 65 版。原单、附件和独立导出接口未在这组脚本中逐一调用。

| 入口或场景 | 方法 | 观察结果 |
| --- | --- | --- |
| 支持组长 | Edge 实际页面 | 第 66～70 版依次核定技术支持、恢复、人员管理新增、编辑、删除 |
| 研发组长 | Edge 实际页面 | 第 71～75 版依次核定研发任务、恢复、人员管理新增、编辑、删除 |
| 撤去组长职责，保留月表本人查看 | Edge 与实际服务，保持第 75 版，延后返回已获准的详情响应 | 旧弹窗关闭，跳转无权页，释放迟到响应后未回显人员，原会话直接保存返回 403 |
| 成绩更新且范围未变 | Edge 加载实际前端构建，模拟接口与版本 | 第 75 版变为第 76 版时输入保留，保存按钮禁用 |
| 目标范围缩小、跨页通知、后台恢复 | 同一浏览器上下文三个标签页，模拟第 76 版和可见性事件 | 可见两页清空原人员、草稿和弹窗，只显示剩余目标。第三页恢复前台后重新校验并清空 |
| 暂时无法复核、完全失权 | 模拟 503 及恢复，随后模拟 403 和无权会话 | 复核失败隐藏数据，成功后重读。撤权后无菜单、清单及弹窗，未发写请求 |

## 复核方式与证据

1. 按[隔离指南](quickstart.md)准备独立副本并启用 2026-11。首次登录前在副本执行 adjustment-scope.sql。只在专库测试终端注入临时样本凭据和 Playwright 环境。确保两个目标的人工项为空。
2. 依次执行 `node specs/004-automate-oa-performance/e2e/adjustment-scope.cjs` 和 `node specs/004-automate-oa-performance/e2e/adjustment-ui.cjs`。本轮日志为 `.local/plan004/browser/scope.log`、`scope-ui.log`。
3. 在同一副本设置 `PRD_SCOPE_REVOKE=true` 后再执行[页面脚本](e2e/adjustment-ui.cjs)。脚本发出 READY 后仅对隔离样本 adjust1 的 2026-11 生效记录应用 SQL 文件中 revoke 分支，将支持组长改成支持组员，保留月表查看和原成绩版号。核实仅一条合成记录变更。日志为 `.local/plan004/browser/scope-revoke.log`。
4. [模拟脚本](e2e/adjustment-disclosure.cjs)默认加载前端 dist。执行 `node specs/004-automate-oa-performance/e2e/adjustment-disclosure.cjs`，全部网络请求由 Playwright 拦截，无需服务或凭据。本轮使用独立 Vite 构建和 `PRD_SCOPE_ISOLATED_BUILD=true`，日志为 `.local/plan004/scope-disclosure.log`。
5. 性能专库曾发现旧整组测试仍发送 PUT，以及同一测试事务连续演练失败造成临时重复键。已换用 POST 并拆分异常事务。修复后 ReviewAdjustmentScopeContractTest 4 例、ReviewAdjustmentWriteIntegrationTest 8 例、ReviewManagementIntegrationTest 7 例、ReviewAdjustmentEventIntegrationTest 9 例均通过。最终统计以集成复跑为准。

## 1.28.1 隔离复测

- `ReviewAdjustmentScopeContractTest` 5 项通过。移除项目成员关系后，第 5 版成绩与月表人员范围不变，accessStamp 改变，重新查询保留调整依据并隐藏标题。前端 dist 的 `adjustment-disclosure.cjs` 另用模拟响应验证同版收窄、跨页通知、后台恢复、复核失败与完全失权。服务端参与关系与前端清理分层验证。
- `ReviewAdjustmentEventContractTest`、`ReviewAdjustmentEventIntegrationTest` 和 `ReviewAdjustmentEventTest` 共 47 项通过。用户确认旧格式只兼容非删除保存。原先无原因删除返回 200，修复后为 422 并提示刷新填原因，版号与删除历史不变。逐条填写原因后保存及同参重放通过。
- 在 23437/26437 的合成副本，先导入已校验的 active.sql，再运行 `e2e/adjustment-scope.sql` 和 `e2e/adjustment-scope.cjs`。文件目录限于本项目 .local/plan004 下的 browser/files。以 1.28.1 发布包复测。两位最小权限组长分别核对工单、运维、研发任务与售前原单 4 个地址均 403，3 个附件均 404，9 个导出入口均 403。管理员对照均 200，附件内容一致。72 项操作、核定恢复及组长 5→3→5 均通过。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-24 | 记录 72 项隔离矩阵、两位组长页面操作、同版撤权、模拟异常及未覆盖项。 |
| 1.0.1 | 2026-12-24 | 补齐 T082、T083、T086 的原单可见性、删除和直接访问验证。 |
