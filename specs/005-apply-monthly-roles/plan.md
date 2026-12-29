# Implementation Plan: 绩效角色当月生效与月度自动核算

**Branch** `005-apply-monthly-roles`（Spec Kit 功能标识，当前 Git 分支为 `main`）　**Date** 2026-12-24　**版本** 1.0.1

**Input** [功能规格](spec.md) · [需求原文](../../prompt/prompt-20261224-06-绩效角色当月生效与自动核算.md) · [项目实施及验收安排](../../plan/plan-20261224-06-绩效角色当月生效与自动核算.md)

## Summary

月度考核正式启用且到达启用月后，管理员在两个既有入口保存的分配、替换和取消当月生效。本月采用最新有效角色整月重算。优先交付可独立验证的一条完整路径，即从缺角色待核人员补配支持组员，立即变更职责并自动生成正确的个人和组长成绩。跨组、升降职、退出重入和批量并发在同一规则下扩展。

角色事务负责记录分配、审计、权限生效和刷新请求。现有单活后台负责比较名单、计算并一次发布整月一致版本。授权收窄不等待发布。沿用首月预置、旧系统已经明确排定的未来安排、月初人事信息和历史签批保护。替代范围以[功能 005 的假设](spec.md#assumptions)为准。

## Technical Context

| 项目 | 决策与边界 |
| --- | --- |
| Language/Version | Java 21、TypeScript 5.9.3、Vue 3.5.31，当前前后端 1.28.5 |
| Primary Dependencies | Spring Boot 3.3.13、Spring Security、JdbcClient、Flyway，Element Plus 2.13.6、Pinia、Vue Router、Axios 1.14.0、Vite 8.0.3。复用既有依赖与锁文件 |
| Storage | MySQL 8.0.16 以上的 8.0 版本，V35 → 拟 V36。Redis 沿用现有会话用途。发布与变更记录由数据库事务保证 |
| Testing | Maven 3.9.9、JUnit 5、Spring Boot Test、MockMvc、真实隔离 MySQL/Redis、测试业务时钟、Edge/Playwright、vue-tsc 和 Vite |
| Target Platform | 独立部署的桌面 Web。Windows PowerShell 本地验证，正常 Web 实例的后台开关继续有效 |
| Project Type | 现有前后端分离应用，后端模块化单体。不引入新服务、消息队列或第二个核算调度器 |
| Performance Goals | 169 人、至少 170 条有效技术支持明细，8 类场景各 2 次，16 次均在 60 秒内出现正确结果或具体待核原因。分记后台与页面耗时，统一以页面可见耗时判定，关闭后重开不重置计时 |
| Constraints | 业务月按上海时钟、事件按 UTC、编号及版本用十进制字符串。角色变更不启动 OA 采集，不自动办理评定、反馈、确认、批准或冻结 |
| Scale/Scope | 4 岗互斥，每批 1～100 人，2 个角色入口、4 处结果、7 类调整。沿用当前业务规模整月核算，避免逐人独立发布 |

依据 [后端构建](../../prdmanage-backend/pom.xml)、[前端配置](../../prdmanage-frontend/package.json) 和 [迁移目录](../../prdmanage-backend/src/main/resources/db/migration/)。阶段 0 需确认编辑基线、在册与历史关系、角色变化检测、失败期间授权和跨月保护，结论已归入[研究记录](research.md)。

## Constitution Check

### 研究前检查

| 原则 | 结论与依据 |
| --- | --- |
| I 范围和验收 | 通过。限定 FR-001～012、三个 P1 故事及 SC-001～005。先以单人补配贯通验证，保持现有权重、审批和旧月份边界 |
| II 分层和兼容 | 通过。沿用角色服务、月考发布、调整访问与共用前端组件。保留既有命令、普通角色及首月预置 |
| III 服务端授权 | 通过。管理员和组长职责分开，清单、计数、详情、历史、直接提交及重试均须核对权限 |
| IV 可追溯与恢复 | 通过。同月多次调整要求独立变更记录，采用增量迁移、事务、版本、幂等和受保护结果核对 |
| V 正常入口验证 | 通过。两个入口、专库迁移、时钟、权限正反例、真实页面计时和回退均有验收目标 |

## Project Structure

### Documentation (this feature)

- [spec.md](spec.md) 业务范围及 13 个场景，保留[规格检查表](checklists/requirements.md)。
- [research.md](research.md) 描述现状证据、决定及替代方案。
- [data-model.md](data-model.md) 说明分配历史、名单、核算、角色序号、迁移及恢复。
- [contracts/roles-and-reviews.md](contracts/roles-and-reviews.md) 定义接口、页面和授权边界。
- [quickstart.md](quickstart.md) 提供可执行的隔离验证步骤。执行顺序见[任务清单](tasks.md)。

### Source Code (repository root)

| 目录 | 主要职责 |
| --- | --- |
| [后端月考模块](../../prdmanage-backend/src/main/java/com/prdmanage/module/performance/review/) | ReviewRoleController、ReviewRoleService 和两个角色 Mapper 管理分配与追溯。ReviewMembershipService、ReviewSheetMapper 负责当月名单及整月快照 |
| 同一月考模块 | ReviewRefreshInputs、ReviewRefreshService、ReviewRefreshMapper、MonthlyReviewService 负责领取、比较、重算及发布。ReviewAccessPolicy、ReviewAdjustmentAccess、ReviewAccessMapper、ReviewAccessStamp 统一授权 |
| [访问控制](../../prdmanage-backend/src/main/java/com/prdmanage/module/access/) 与 [后台配置](../../prdmanage-backend/src/main/java/com/prdmanage/config/) | 新增记录查询的管理员保护，复用 BackgroundJobConfiguration 的开关与运行模式 |
| [系统页面](../../prdmanage-frontend/src/views/system/) 与 [前端接口](../../prdmanage-frontend/src/api/monthlyReview.ts) | role/ReviewMembers.vue、role/ReviewRoles.vue、UserRoleSection.vue 共享角色维护、未来安排和变更记录 |
| [月考](../../prdmanage-frontend/src/views/performance/review/) 与 [调整](../../prdmanage-frontend/src/views/performanceAdjustment/) | 复用 reviewRefresh.ts、useAdjustmentList.ts 和会话复核，处理状态、失权和过期输入 |
| [后端测试](../../prdmanage-backend/src/test/java/com/prdmanage/module/performance/) 与 [既有页面验证](../004-automate-oa-performance/e2e/) | 沿用月考、调整、并发及隔离测试设施。005 的新样本及证据独立保存 |

**Structure Decision** 现有 Controller 接收请求，Service 协调授权、锁和事务，Mapper 负责查询与写入。计分继续共用已有服务。界面提交所选角色并原样回传批次编辑基线与逐人版本，不在浏览器计算业务月份或分数。

## Phase 0 · 研究结论

1. 当月编辑版本与未来计划分离。保存成功按原请求号幂等回放，空角色表示明确撤销。新写入以 editContext 比对模式、预期生效月和启用配置版本，再校验每位人员分配版本。旧成功请求按原格式回放，缺基线的首次提交要求刷新。
2. 名单首次固化、来源比较不含角色、旧职责依托已发布版本，是当前三处关键限制。分别用在册名单、独立角色变化检测及即时职责判定解决。
3. 复用首次核算和整月发布。名单、人工事项、核定决定和签批保护在同一发布边界完成。保护比较覆盖退出人员，旧月不能被本月角色改写。
4. 无待定技术选型。既有未来计划按原日期执行，月末未完成的原月变更留存待核原因，沿用[研究第 6 节](research.md)的原月核算。遗留月查阅须同时满足原月最后有效归属及对应发布版范围，禁止依赖旧结果的调整与签批、冻结，跨月不恢复已撤职责。

## Phase 1 · 实施顺序和独立验收

| 顺序 | 范围 | 设计与可观察结果 |
| --- | --- | --- |
| 1. 先建保护与回归基线 | FR-001～004、009～012 | 先以隔离样本复现次月保存、旧名单跳过、原组失权延迟。补齐管理员拒绝、旧回执、同分配版本预置转正式及跨月草稿冲突测试。准备 V36 及恢复点，先接入名单差异和职责判断，再开放当月写入 |
| 2. 首条可验收路径 | FR-001～006、008～009 | 管理员单人补配，用户详情和角色管理显示一致。关闭页面也能首算或重算，原缺角色原因解除，其他待核原因保留。验证管理员以外无法设置角色 |
| 3. 角色联动和历史 | FR-003～007、009～011 | 转组、晋升、降职、取消和再入，核对个人与双方所有组长。从 169 人中选七人独立对账，另选留在支持组的乙与甲合办，不增加样本总数。授权收窄立即生效，职责之外的独立范围不变。核验历史、扣分核定、事件空集及签批保护 |
| 4. 自动刷新与异常 | FR-005、008、011～012 | 启用、新月、连续变更、批量冲突、失败重启、受阻、跨年与已排定撤销。旧尝试不得覆盖新状态。验证职责、月表、调整和依据一致。T067 增设隔离 ReviewRoleClockIntegrationTest，仅替换业务时钟，使用正常 Web 的 10 秒调度。每类前台、关页各一轮，记录起点、后台完成与页面可见三个时刻 |
| 5. 综合验收与交付 | SC-001～005 | 按验证指南逐项留证，确认实际执行和跳过数。实现时同步更新三份设计文档及各自版本记录、前后端版本、锁文件和更新简要。执行项目发布流程并复核本地版本、入口和健康状态，保留当前和上一版 |

页面列表姓名、标题与文字按钮限宽可换行，分页右下角对齐。日志只记录必要标识与状态，验收材料不收集真实人员或凭据。仅本轮规划成果不触发业务代码修改、迁移、发布或生产启用。

## Constitution Check · 设计后复核

| 原则 | 复核结果 |
| --- | --- |
| I | 通过。三组用户故事对应五步执行顺序和五项验收标准，原需求中的月初人事边界、首月预置与已排定计划已分开说明 |
| II | 通过。保留 GET/POST 成员路径和逐人字段，新增批次校验对象。两入口同窗升级，旧成功请求可重放，旧草稿提示刷新。接口契约覆盖受影响的读取和调整入口 |
| III | 通过。调整查询、原单、整表、历史、重放和组长职责独立判断，撤权不依赖成绩新版本，原月未核对时跨月仍生效 |
| IV | 通过。模型列出审计、角色序号、旧版外键、原子发布、双向核验、空库升级及回退限制 |
| V | 通过。验证指南覆盖真实入口、自动时限、权限反例、并发恢复及人工复述。以上是设计检查结论，实施验收尚未开始 |

无需要豁免的复杂度或规范冲突。计划至阶段 1 结束。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-24 | 完成角色当月生效和自动核算研究、设计与验收规划。 |
| 1.0.1 | 2026-12-24 | 补充编辑上下文校验、跨月撤权、真实调度计时及合办任务样本。 |
