# Implementation Plan: 月度绩效考核加减分规则

**Branch** `007-update-review-scoring`（Spec Kit 功能标识）　**Git 分支** `main`　**Date** 2026-12-29　**Spec** [spec.md](spec.md)

**版本** 1.0.2　**日期** 2026-12-29

**Input** [功能规格](spec.md) · [业务确认 A01～A20](../../prompt/prompt-20261229-02-月度绩效考核加减分规则.md) · [开发与验收清单](../../plan/plan-20261229-02-月度绩效考核加减分规则.md)

## Summary

保留四类岗位、七类指标及原权重。先完成可单独验证的个人任务计分，再按当版个人分计算组长平均，最后统一人工事项的两个入口。新规则以规则 3 发布，首次生效月为 2026-12。授权允许刷新当月未受保护成绩。更早月份只列影响范围，未授权历史回算。签字、批准、冻结和既有审计受保护。

本计划按 1.31.0 既有实现整理设计和复验路径。实施勾选状态沿用开发清单，运行结果见[验收记录](acceptance.md)。本轮只整理规划文档，不重复启用、核算或发布。

## Technical Context

| 项目 | 选型与边界 |
| --- | --- |
| Language/Version | Java 21、TypeScript 5.9.3、Vue 3.5.31。版本依据 [pom.xml](../../prdmanage-backend/pom.xml) 和 [package-lock.json](../../prdmanage-frontend/package-lock.json)。 |
| Primary Dependencies | Spring Boot 3.3.13，项目已有 MyBatis-Plus 3.5.7，月考沿用 JdbcClient、JdbcTemplate 与事务服务。前端 Element Plus 2.13.6、Vite 8.0.3。 |
| Storage | MySQL 8.0，复验基线 8.0.44。Flyway V38 增加启用月份。Redis 沿用现有会话与基础设施，成绩以数据库发布版为准。 |
| Testing | Maven、JUnit 5、MockMvc、隔离 MySQL 与 Redis，vue-tsc、Vite、Playwright 驱动 Edge。 |
| Target Platform | Windows 本地部署，桌面 Web。工作区 15127、API 18027，隔离验证用 25137、28037。 |
| Project Type | 前后端分离的模块化单体，复用月度考核与绩效调整。 |
| Performance Goals | 同一候选批次复用已计算个人结果，避免按每位组长重复核算组员。分页读依据，无有效变化时避免反复自动升版。需求未设额外时延指标。 |
| Constraints | 服务端鉴权和十进制运算，ID 及并发版本传十进制字符串。上海业务日、UTC 事件时刻。保留旧版解释与授权边界，禁止历史隐式重算。 |
| Scale/Scope | 五类 OA、一类系统研发任务、两项任务分与五类人工事项，34 个验收案例。已有本地样本 169 人，其中 13 人有角色，该规模只作对账样本。 |

## Constitution Check

依照[项目宪章](../../.specify/memory/constitution.md)、[协作规范](../../AGENTS.md)、[编码规范](../../rule/code_rule.md)和[界面规范](../../rule/UI设计规范.md)核对。

| 原则 | Phase 0 研究前 | Phase 1 设计后 |
| --- | --- | --- |
| I 明确范围与验收 | 通过。采用已确认 A01～A20，含 A20 的 17 条通用规则，保留原指标与权重。 | 通过。个人分可独立验收，下表将 9 项功能需求和 4 项成功标准映射到全部 34 例。 |
| II 分层及兼容 | 通过。沿用 Controller、Service、Mapper 边界和现有两个页面。 | 通过。以规则版本隔离算法，保留历史 1、2、1E、2E 和旧请求兼容边界，未增加独立服务或新写入口。 |
| III 服务端授权与一致性 | 通过。以目标月份、人员和来源权限为准，双入口共享规则。 | 通过。逐指标校验来源可见性和绩效范围，组长身份与管理员身份分别取证，写入核对角色与来源。列表、依据、调整同版核验，原有导出范围不扩展。 |
| IV 可追溯与恢复 | 通过。生效月、历史回算分别授权，保留快照、调整及保护状态。 | 通过。V38 仅改结构，启用留审计。事务、幂等、版本和来源水位共同保护发布。空库、升级及独立恢复按复验指南设计，恢复结果由 T013 单独核销。 |
| V 正常入口验证 | 通过。按清单覆盖成功、越权、冲突、旧请求及旧月保护。 | 通过。设计包含后端专库、Edge 两入口与发布后检查。本轮 T072 已由用户在登录工作区核对版本、时间及更新说明，见[验收记录](acceptance.md)。 |

两个阶段均无需要豁免的设计偏差。历史回算、外部部署及真实 OA 联调不在本次授权范围内。

## Project Structure

### Documentation (this feature)

```text
specs/007-update-review-scoring/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── contracts/
│   └── reviews.md
├── quickstart.md
├── acceptance.md
├── checklists/
└── e2e/
    ├── seed.sql
    └── scoring.cjs
```

### Source Code (repository root)

```text
prdmanage-backend/src/
├── main/java/com/prdmanage/module/performance/review/
├── main/resources/db/migration/V38__review_scoring_month.sql
└── test/java/com/prdmanage/module/performance/
prdmanage-frontend/src/
├── api/monthlyReview.ts
├── views/performance/review/
└── views/performanceAdjustment/
deploy/publish-local.py
```

**Structure Decision** [月考模块](../../prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/)负责选取来源、计分、核定与同版发布。[月度考核](../../prdmanage-frontend/src/views/performance/review/)和[绩效调整](../../prdmanage-frontend/src/views/performanceAdjustment/)使用相同的 [API 类型](../../prdmanage-frontend/src/api/monthlyReview.ts)。客户端仅展示后端结果和提供输入校验。标题、姓名及文字按钮限宽换行，分页折行后仍靠右。

## Phase 0　调研结论

[调研记录](research.md)逐项给出启用控制、来源选择、奖励取整、平均范围、人工校验和复验策略的依据与备选。无需新增业务选项。审核重点是区分缺计划和来源冲突、个人实扣与组长均分、规则版本与已发布版次。

## Phase 1　设计与验收映射

[数据模型](data-model.md)定义实体、归属、公式和保护状态。[查询与写入契约](contracts/reviews.md)定义正常入口、并发版本及拒绝行为。[复验指南](quickstart.md)给出可重复的专库迁移、回归和浏览器步骤。

| 开发阶段及依赖 | 设计落点 | 规格与成功标准 | 验收编号 |
| --- | --- | --- | --- |
| 一、个人任务，可独立验收 | ReviewTaskSelection 选有效任务，ReviewOverdueRules 分段，ReviewAdjustmentDecision 按人核定，MonthlyReviewScorer 先汇总再限分取整。核对 35 单首奖与实扣归零恢复。 | FR-001、FR-002、FR-003、FR-004 → SC-001 | T01～T20、T25、T26、T32、T33 |
| 二、组长，依赖个人分和当月名单 | MonthlyReviewService、ReviewRevisionMapper 复用个人分，ReviewEvidenceMapper 和 ReviewEvidenceDrawer 提供同版复算。核对同类多组长、无任务成员、变更后关联刷新及不同查看身份。 | FR-005 → SC-002 | T21、T27、T28 |
| 三、人工事项，复用版本和授权校验 | ReviewIndicatorRules、ReviewEventService、ReviewAdjustmentAccess 统一两入口。ReviewEventForm 与 ReviewManualForm 允许逐笔提案，核对封顶、撤销、表扬原因及组员禁写。 | FR-006、FR-007、FR-008 → SC-003 | T22、T23、T24、T29、T30、T31 |
| 四、兼容与交付，贯穿前三项并最终联验 | ReviewRuleSet、ReviewPeriodService、ReviewFreezeService 及刷新服务共用规则与保护校验。对照旧月冻结样本与新月同输入的自动、手动结果。 | FR-009 → SC-004 | T34 |

### 组长依据的查看与验收

在已获准查看目标月表的前提下，ReviewEvidenceService 对每一项独立检查来源范围。技术支持需要 ISSUE 与 PRESALES_SUPPORT 两个来源，产品研发需要 RD_TASK。系统管理员按现有来源豁免处理，其他查看人须具备相应 VIEW 和 ALL 范围。ReviewAccessPolicy 另行检查 PERFORMANCE 的 ALL 范围。两道检查仅决定返回内容，不改变参与名单或个人分。

| 规则 3 组长任务项 | 依据接口预期 | 页面核对 |
| --- | --- | --- |
| 来源完整，绩效范围全部，有参与数据 | FULL，返回 average | 管理员与具备完整权限的组长本人分开登录，按同版复算人数、个人分、平均分。 |
| 来源完整，绩效范围受限 | FULL，average 为空 | 保留可见的指标汇总，不展示参与人列表与个人贡献。 |
| 该指标来源受限 | LIMITED，汇总分值和 average 均为空 | 仅展示获准的来源明细，不从其他页面拼接平均依据。另一项独立判定。 |

T033 核验授权组合，T039 记录实际登录身份、目标岗位、月份、版次和两项响应。既有 Edge 场景使用管理员查看组长月表，不能证明组长本人可查。隔离样本若缺某种预设身份，记录缺项，禁止为通过验收扩大业务权限。

### 日期与总分核对

- T020 以 [预计日期状态表](data-model.md#预计日期采信) 为准，沿 OaExpectedDate、ReviewOaFactMapper、ReviewTaskSelection 检查售前及售后来源。分别验证异常有可信值、无可信值以及明确清空后的下一次同步。
- T057 沿 ReviewRevisionMapper.scoreLines 复核[个人总分](data-model.md#个人总分与待核)，核对个人待核、就绪及整月仍待核时的同版展示。T026、T034、T057 共用该文件，按顺序合并。

### 切换、回退与交付证据

1. 核对[对象模型](../../design/model.md)、[数据库设计](../../design/数据库设计.md)、[详细设计](../../design/详细设计.md)及 V38。按月列出旧规则、人员范围、保护状态与调整数量。记录只读基线，保存可恢复的程序、配置及数据备份。T013 在另一独占实例还原升级前合成快照，以匹配的旧版本只读核对期间、名单、签批、月表、分项、调整及规则说明的数量和校验值。T071 复查恢复记录。备份文件存在或迁移通过均不能代替恢复成功证据。
2. 代码交付沿用前后端同版、锁文件和更新简要，按项目规范使用 `python3 deploy/publish-local.py`。涉及启用月时按授权控制启动，核验实际登记值及审计。仅有健康检查成功不能证明已按新规则核算。
3. 对照同版分项、组长参与人、人工事项、总分及旧版校验值。异常时暂停写入和自动刷新，保留现场，先在独立副本验证恢复。已有新写入时先核对差异，禁止直接覆盖业务库或删除迁移记录。
4. 既有本地交付记录为规则 3、第 33 版，原第 32 版保留。156 人缺角色导致当月仍待核。复验以实际返回版本为准。登录页和已登录工作区版本弹窗分别登记，不用一次观察替代另一处。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 建立 007 技术计划，关联规则设计、接口、34 例验收与启用保护。 |
| 1.0.1 | 2026-12-29 | 补充组长依据权限矩阵、预计日期与总分复核路径、独立恢复证据要求。 |
| 1.0.2 | 2026-12-29 | 同步已登录工作区复核结果及证据入口。 |
