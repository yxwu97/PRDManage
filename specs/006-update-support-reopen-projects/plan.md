# Implementation Plan: OA 技术支持只读、预计完成日期、月考与研发项目重开

**版本** 1.0.1　**日期** 2026-12-29　**功能标识** `006-update-support-reopen-projects`　**Git 工作分支** `main`

**输入**　[功能规格 v1.0.5](spec.md) · [业务确认](../../prompt/prompt-20261229-01-技术支持预计完成日期与研发项目重开.md) · [实施与验收安排](../../plan/plan-20261229-01-技术支持预计完成日期与研发项目重开.md)

## Summary

首批计划交付一条可独立验收的路径。使用两张同号的售前、售后 OA 单，从同步、查日期、筛选、导出到再次同步。同步时只接受 OA 预计日期，用户不能在任何入口手改。随后完成五类只读与运维同步、月考按日期计分和项目显式重开。四项合并通过回归后统一发布。最终选择 A 取消五类 OA 单据的历史状态更新，原工单仅保留非 OA 记录的相关操作。

## Technical Context

| 项目 | 选型和限制 |
| --- | --- |
| 语言、平台 | Java 21、TypeScript 5.9.3。Windows PowerShell 本地构建，独立部署的桌面 Web 系统，保留现有服务与浏览器支持 |
| 服务端 | Spring Boot 3.3.13、Spring Security、JdbcClient、MyBatis-Plus 3.5.7、Flyway、POI 5.4.1。复用模块化单体、现有 Mapper 和事务 |
| 前端 | Vue 3.5.31、Element Plus 2.13.6、Pinia 3.0.4、Vue Router 4.6.4、Axios 1.14.0、Vite 8.0.3。沿用 package-lock 和受支持的 Node 版本 |
| 数据 | MySQL 8.0、Redis、现有附件存储。基线 1.29.1 / V36，拟增一版迁移，保留旧业务日期、历史事实和成绩。无新服务 |
| 测试 | Maven、JUnit、专库集成测试、回环 OA、前端类型检查和构建、Edge 正常入口与既有 Playwright 验证工具 |
| 性能与规模 | 五类流程、两类日期、两种运维入口。按 169 人和 ≥170 有效支持明细，3 次生效至可见均 ≤60 秒。列表批量投影来源，检查筛选、计数、导出执行计划，避免逐行读库 |
| 约束 | 业务日 Asia/Shanghai，事件 UTC，ID 和版本以十进制字符串传输。复用 POST 更新契约。只读包含管理员和旧入口，不扩大查看权。不改既有定时计划、其他流程日期、绩效权重或项目归档规则 |

## Constitution Check

依据[项目宪法 1.0.0](../../.specify/memory/constitution.md)和[协作规范](../../AGENTS.md)。下表是设计审查，代码与运行结果另行验收。

| 原则 | 研究前 | 设计后 |
| --- | --- | --- |
| I 范围与标准 | 通过。规格 16/16，最终 A 消除历史状态例外 | 通过。首批可独立验证，15 个要求与 9 个标准均有归属 |
| II 分层兼容 | 通过。存在可复用的 OA、工单、月表、项目服务 | 通过。Controller 保持入口，Service 管授权与事务，Mapper 统一谓词。新增字段与 REOPEN 动作，明确旧写请求拒绝边界 |
| III 授权与一致性 | 通过。五类只读、原工单范围及个人成绩权限明确 | 通过。原单真实来源、对象授权、历史候选和执行复核、同版证据及导出一致。无权限不泄露内容 |
| IV 可恢复与追溯 | 通过。历史值、已签批成绩和项目完成记录必须保留 | 通过。增量迁移、旧值归档、规则切换点、版本锁、幂等、审计与恢复演练均已设计。实施时联改对象模型和数据库设计 |
| V 正常入口验证 | 通过。成功、拒绝、月考耗时和项目恢复均可观察 | 通过。[隔离指南](quickstart.md)覆盖四组业务专库与独立数据库查看专库、页面、异常、发布前回退及证据。无自动代签或生产联调 |

## Project Structure

### Documentation

| 文件 | 用途 |
| --- | --- |
| [research.md](research.md) | Phase 0 代码依据、选择和替代路径 |
| [data-model.md](data-model.md) | 来源键、日期、迁移、规则版本与项目状态 |
| [contracts/support.md](contracts/support.md) | OA 读取、身份、授权、批量和关联写入 |
| [contracts/review-and-project.md](contracts/review-and-project.md) | 同版月考及重开接口 |
| [quickstart.md](quickstart.md) | 实施后分库、命令、样本和验收标准 |

### Source Code

```text
prdmanage-backend/
  src/main/java/com/prdmanage/
    config/
    module/{access,issue,presales,export,integration,rd,performance/review,system}/
  src/main/resources/db/migration/
  src/test/java/com/prdmanage/module/{access,issue,presales,rd,performance}/
prdmanage-frontend/
  src/{api,router,components}/
  src/views/{presales,issue,system,rd,performance/review,performanceAdjustment}/
design/
deploy/
```

继续使用现有前后端项目。复用 [编码规范](../../rule/code_rule.md) 和 [UI 规范](../../rule/UI设计规范.md)，清单及内嵌表的标题、名称和操作链接限宽换行，分页折行仍靠右。依据 [详细设计](../../design/详细设计.md) 联查调用者。

## Phase 0 研究结果

三路只读调研核对 OA 映射、绩效核算、工单维护权限，主线核对研发项目和发布验证。关键风险为旧日期失真、来源摘要漏变更、批量及关联操作改写、结果查询补写和已完成项目全局写保护。[决策记录](research.md)逐项给出处理方式。无未定技术选型。

## Phase 1 设计与后续实施顺序

| 顺序 | 设计及依赖 | 覆盖 |
| --- | --- | --- |
| A 日期闭环 | 先建原行为反例和迁移样本。两类白名单、分组、摘要、合并、单据和事实同事务，覆盖 SER01 旧分支与终态。四类新增保护先落地，先验两类日期、只读、同号及历史值。月考发布前保留旧版证据 | US1，FR-001、FR-002、FR-005、FR-014。SC-001、SC-008 展示与禁写阶段 |
| B 五类只读与运维 | 共用来源判定，统一预览、锁定、保存与关联写。验证原工单与运维同一记录，复用同步互斥，查询只读。保留普通工单和历史手工记录的普通维护权限，预计日按 FR-005 限制。与 A 共用来源及测试样本 | US3、4，FR-008、FR-009、FR-010、FR-014、FR-015。SC-004、SC-005、SC-009 |
| C 计分和版本 | 依赖 A 的日期可信标记。ReviewRuleSet 分开计量和延期判断。贯通 ReviewInputService、ReviewRefreshInputs、ReviewRefreshService、MonthlyReviewService、ReviewFreezeService 和快照查询。调整清单与个人依据按同版对账。核对异常日回退与清空后同月核定恢复。切换前预检签批指纹，保护性冲突整月回滚 | US2，FR-003、FR-004、FR-005、FR-006、FR-007、FR-014、FR-015。SC-002、SC-003、SC-007、SC-008 月考阶段 |
| D 项目重开 | 可与 C 独立实施。资料编辑、REOPEN、祖先锁、任务校验与审计。与 B 一起验证项目删除不能间接改写 OA 引用 | US5，FR-011、FR-012、FR-013、FR-014。SC-006、SC-009 |

测试先按 T002 使用 006 回环样本。旧接口成功写入用例拆成 OA 拒绝、非 OA 正向与同步成功三类。T012 独立运行数据库查看专库，不用其他专库的测试开关代替。已有写入口和未开放删除入口按各自契约拒绝。无来源售前及售后手工单保留普通资料维护权，预计日只能追溯。

每条路径先验证旧行为，再覆盖正常、越权、重复和并发回归。实施时联改[对象模型](../../design/model.md)、[数据库设计](../../design/数据库设计.md)、接口及相关说明，递增文档版本并追加修订记录。发布前核对 Flyway 空库、V36 增量、重跑、恢复和已保护历史。回退需停止新写入，核对升级后增量，在隔离副本验证匹配的旧包与备份，禁止旧程序直接解释新规则或覆盖新增业务数据。

实施验收通过后再同步前后端版本、锁文件与发布简要，执行 `python3 deploy/publish-local.py`，核对运行中工作区重启、健康、登录页与工作区版本和真实入口。保持本地进程 OA 定时停用及自动核算开启的既有授权边界，重启前核对有效配置，不改持久计划。只保留当前发布和最近一次历史发布，保护备份与业务资料。未安排 126 部署。

## Complexity Tracking

五项设计检查均通过，无需例外。任务拆分留给下一阶段。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 完成功能 006 技术上下文、两轮宪法检查、实施顺序与验收映射。 |
| 1.0.1 | 2026-12-29 | 对齐规格 1.0.5，拆分 SC-008，补齐数据库专库、旧测试及签批检查。 |
