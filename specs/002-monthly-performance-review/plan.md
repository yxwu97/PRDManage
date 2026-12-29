# Implementation Plan: 研发中心月度绩效考核

**Branch** Git `main`，Spec Kit 标识 `002-monthly-performance-review`。**Date** 2026-12-22。**Spec** [规格 v1.0.16](spec.md)

**Input** [需求及岗位矩阵](../../prompt/prompt-20261222-03-研发中心月度绩效考核需求清单.md)与[实施及验收安排](../../plan/plan-20261222-02-研发中心月度绩效考核.md)。基线为 e479312 加当前工作区 1.25.4，依赖未提交的技术支持五页签和 V23。复现时必须核对这些变更是否齐备。

## Summary

先交付可独立验收的角色管理与四岗位月表预览，再接入五类 OA 和系统研发任务、人工认定事项、反馈及历史只读。按月初角色、业务截止日和来源证据版本核算，组长按任务去重。新月表与旧计分隔离，启用前归档两维度历史并按权限对照。旧制度保持可用直至满足切换条件。

## Technical Context

| 项目 | 方案 |
| --- | --- |
| 语言及依赖 | Java 21、Spring Boot 3.3.13、Spring Security、现有 JDBC 查询及 MyBatis-Plus 3.5.7。Vue 3.5.31、TypeScript 5.9.3、Pinia 3.0.4、Vue Router 4.6.4、Vite 8.0.3。沿用 pom 和锁文件 |
| 存储 | MySQL 8、Flyway、utf8mb4。Redis 沿用会话和短期协调，成绩及版本以数据库为准。私有文件继续按原权限访问 |
| 测试与运行 | JUnit 5、Spring Boot 隔离集成测试、Maven、vue-tsc、Vite，桌面浏览器正常入口。Windows 本地独立部署的前后端 Web 单体 |
| 性能目标 | 同环境、同数据与权限，100 人、1 万任务，预热 10 次后轮换采样各 100 次，记录列表和详情第 95 个耗时值及 SQL 次数。10 人与 20 人两档满页使用同一筛选，单次列表 SQL 数不得随人数增加，打开月表访问 OA 次数为 0。旧版可比请求为基线，P95 超过基线 20% 作为工程复查建议线，非已批准的验收阈值。无可比基线时独立报数。正式时延阈值待确认。 同步记录扫描行与整月核算耗时 |
| 范围 | 4 个角色，4 套模板共 26 行，7 类指标，5 类 OA 和 1 类研发来源，2 个旧月表入口。FR-01～14，SC-001～016 |
| 约束 | 业务日期按上海时间，事件 UTC，ID 与版本使用十进制字符串。同步来源与本地办理状态分离。只记录签字、批准信息，不引入电子签章或审批流。新方案不得覆盖旧成绩 |

## Constitution Check

对照[项目宪法 1.0.0](../../.specify/memory/constitution.md)。以下检查针对设计范围，实施验收另行执行。

| 原则 | Phase 0 前 | Phase 1 后 |
| --- | --- | --- |
| I 范围与验收 | 通过。按已确认的 14 项需求规划，首项可独立核对角色及模板 | 通过。各批次关联 SC，未授权规则不自动生效。启用月等留作业务前置条件 |
| II 分层与兼容 | 通过。沿用单体和旧查询调用链，区分绩效角色与授权角色 | 通过。Controller 接收参数，Service 负责授权与事务，Mapper 读取快照。旧列表、趋势、明细、导出、调整及下钻有切换规则 |
| III 权限与对账 | 通过。要求验证人员和业务对象双重范围 | 通过。核算与查看分开，月表和明细绑定同版，字段写权隔离、受限依据不泄露、日志脱敏 |
| IV 追溯与恢复 | 通过。识别实时旧分、节点缺失、角色继承风险 | 通过。增量 Flyway、月度人员与来源证据、版本冲突、幂等、历史归档和同批恢复均有设计。实施时同步对象模型、数据库设计、详细设计和字段字典 |
| V 正常入口 | 通过。计划覆盖浏览器、权限失败和迁移路径 | 通过。隔离指南逐项对应 16 项验收，规定空库、升级、恢复和端口清理。代码交付后另做版本发布和就绪复核 |

两轮设计检查无须例外。实际启用不在本次授权范围内。启用月份、完成率分母、认定与评定权限、冻结窗口与权限、冻结后反馈范围、受限成绩展示授权及正式时延阈值尚未获确认，依赖这些决定的功能不得以推测值上线。

## Project Structure

### Documentation (this feature)

| 文件 | 用途 |
| --- | --- |
| [research.md](research.md) | Phase 0 现状、风险与方案比较 |
| [data-model.md](data-model.md) | 角色生效、证据、明细、结果、历史归档 |
| [contracts/scoring.md](contracts/scoring.md) | OA 映射及计分 |
| [contracts/web.md](contracts/web.md) | 页面、接口、权限和旧入口 |
| [quickstart.md](quickstart.md) | 隔离验证与恢复指南 |

### Source Code (repository root)

以下为现有接入位置与拟新增目录。后端包路径相对 prdmanage-backend/src/main/java/com/prdmanage/module，前端相对 prdmanage-frontend/src。

| 区域 | 变更位置和责任 |
| --- | --- |
| 人员与角色 | system/role、system/SystemRoleAssignments、system/permission、access/ModulePermissionInterceptor，分离绩效分配和授权。前端 views/system/role、UserRoleSection.vue、DepartmentRoleSection.vue 及 api/role.ts |
| 来源 | presales/OaPresalesSyncApplier、issue/OaIssueSyncApplier 与两类来源 Mapper 负责同步证据。performance/PerformanceTaskMapper、PerformanceEvaluationRules 提供研发任务和月份规则参照 |
| 新核算 | 新增 performance/review 下角色、期间、取数、计分、月表与归档服务，独立查询。沿用 system/OperationAudit。前端新增 views/performance/review 与 api/monthlyReview.ts，接入 layouts/AppShell.vue 和路由 |
| 旧模块 | performance/PerformanceService、PerformanceAnalysisService、PerformanceExportAdapter、PerformanceTaskSelection、adjustment 及关联文件评论路径。前端 views/performance/PerformanceView.vue、历史明细抽屉、api/performance.ts、api/performanceAdjustment.ts |
| 数据及测试 | prdmanage-backend/src/main/resources/db/migration 和 db/schema-descriptions.json，测试在 prdmanage-backend/src/test/java/com/prdmanage/module/performance 及来源、角色专项。目标分支先确认迁移序号，禁止覆写旧迁移 |

**Structure Decision** 复用现有工程和部署单元。新逻辑独立规则版本，旧接口仅增加期间路由和授权检查。共用日期及对象范围工具，保留旧规则供历史核对。

## 交付次序与确认条件

1. 完成绩效角色目录、月初名单、权限隔离和模板预览。无 OA 依赖即可验收四个样例与角色切换。先验成员集合，待计分实现后再验 SC-013。
2. 接入来源证据和研发任务，复核五类在途及已办覆盖，验证重复同步、仅节点变化、跨月、缺计划与整组去重。按类型对照在途和已办清单，记录批次与事实版本映射，缺单补采再验。覆盖不明保留待核，单据缺计划日先排除。
3. 接入事件、分项、合计、反馈和受限明细。按已认定输入复算，不推定审批人或等级。按同版授权范围对账。奖励各计一次，先加扣再封顶保底。按契约演练显式冻结、并发写入及晚到差异。
4. 对旧计分做冻结对照，启用月 M 由业务确认。完成不同范围账号、源数据变动、归档中断和恢复演练后才能安排授权切换。未配置 M 不更改旧模块运行行为。写请求去重、覆盖及观察关系见[数据模型](data-model.md)。

本命令止于 Phase 1。任务拆分由后续 speckit-tasks 生成。

## 月初名单核对

月初名单包括所有已分配四类绩效角色的人员，以及研发部在职且未分配角色的非系统管理员。未分配者标待核，不按账号登录状态推定离职，不允许有待核人员时冻结整月。

## 签字后的复核

个人月表达到 READY 即可由本人签字或由获授权者记录批准，不要求全员完成。其他人员可继续补录。候选版本逐人核对已签或已批人员的分项、任务、责任关系和得分。未受影响者保留原值，直接变更已确认事件或来源变化涉及其依据时返回 409 并回滚整批，原版本继续可读，等待人工复核。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 完成 Phase 0 调研和 Phase 1 设计，登记双阶段宪法检查和启用前置条件。 |
| 1.0.1 | 2026-12-22 | 同步角色和核算优先级、补采及冻结方案，明确对账和性能测量标准。 |
| 1.0.2 | 2026-12-22 | 同步月初名单规则。 |
| 1.0.3 | 2026-12-22 | 同步个人签字后的并行补录规则。 |
| 1.0.4 | 2026-12-23 | 记录已确认的规则 2 本地启用范围和版本保护。 |

## 规则 2 的启用与复核

后端参数 prdmanage.review.valid-tasks-from 取 YYYY-MM。未配置时沿用原期间规则。配置后，指定月份及以后的规则 1 月表在下一次成功按月核算或保存事件重算时启用规则 2。读取、签字、批准或冻结不触发升级，已采用规则 2 的期间不会因移除参数降级。已签或批准的规则 1 月表若涉及升级，整次核算暂停。旧包不能计算规则 2，回退时须核对数据库、程序、启动设置及回退点后的业务写入。

本地 2026 年 12 月起生效，admin 授权为 1:CALCULATE,1:EVENT，不额外开放签批与冻结。进入“绩效考核 → 月度考核”，先按月核算，再点击姓名和分项分数，在计分依据选择“编辑事件”。核实无事件可勾选“已核实为零次”，有事件时填写类型、次数、提供部门、依据编号和适用的认定分值，保存并重算。保留未修改事件，保存将替换该人该指标全部事件。
