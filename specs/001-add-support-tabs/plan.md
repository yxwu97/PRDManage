# Implementation Plan: 项目工作区技术支持五页签

**Branch**: Git `main`，Spec Kit 功能标识 `001-add-support-tabs` | **Date**: 2026-12-22 | **Spec**: [功能规格](spec.md)

**Input**: [需求及最终范围](../../prompt/prompt-20261222-02-技术支持五页签.md) · [实施与验收安排](../../plan/plan-20261222-01-技术支持五页签.md)

## Summary

将“售前技术支持”原位更名为“技术支持”。页面显示一个筛选区和一个当前清单，按工作任务、售前支持、施工申请、运维支持、售后支持排序。新菜单带 COM04，旧入口保持 SER01。四种支持类业务复用原售前记录、参与人、流转、附件及来源管理，按流程分别查询、同步和授权校验。运维支持展示原 BSCM04 工单，两处使用同一主键、版本和历史，不迁移工单，不新增同步。

首个可独立验收成果是统一入口和 SER01 兼容路径。在隔离环境核对原售前手工与 OA 单、旧下钻、统计及导出。其余类型完成前不对外发布未完成页面。

## Technical Context

| 项目 | 采用方案及边界 |
| --- | --- |
| Language/Version | Java 21、TypeScript 5.9.3，Node.js 满足 ^20.19.0 或 >=22.12.0 |
| Primary Dependencies | Spring Boot 3.3.13、Spring Security、MyBatis-Plus 3.5.7、现有 SQL Mapper、Flyway、POI 5.4.1；Vue 3.5.31、Vue Router 4.6.4、Pinia 3.0.4、Element Plus 2.13.6、Vite 8.0.3。按 pom.xml 与前端锁文件，不引入新框架 |
| Storage | MySQL 8.0.16 以上的 8.0 小版本、独立 Redis 命名空间、私有附件目录。V22 为本地基线，实施时按目标分支下一空号迁移 |
| Testing | JUnit 5、Spring Boot 隔离集成测试、模拟 OA、前端类型检查与构建、正常菜单和旧链接人工验收 |
| Target Platform | 桌面 Web，独立部署。业务日 Asia/Shanghai，事件 UTC，ID 与版本传十进制字符串 |
| Project Type | 前后端分离的模块化单体。Controller 绑定与校验，Service 处理授权、事务和并发，Mapper 负责数据访问 |
| Performance Goals | 进入时只请求当前类型的结果，不预取五份完整清单。数据库先筛选再分页，默认 10 条；按相同样本比较旧售前与新页查询耗时、扫描行数和索引，导出遵守既有上限 |
| Constraints | 保持旧接口与菜单权限；工单权限独立核验；原售前统计只算 SER01。禁止跨类型写入、复制工单和用节点日期推算实际完成时间 |
| Scale/Scope | 1 个入口、5 个页签、4 种支持记录、1 个工单视图、3 个新增 OA 类型。每类至少两单，含跨页和跨类型同号对照 |

## Constitution Check

依据[项目宪法 1.0.0](../../.specify/memory/constitution.md)。下表评价设计是否符合约束，实际执行结果留待开发验收。

| 原则 | Phase 0 前 | Phase 1 后 |
| --- | --- | --- |
| I 范围与验收 | 通过，FR-001 至 FR-011、SC-001 至 SC-006 和用户最终决定明确 | 通过，分段交付，工单同源不迁移，SC-006 验证双向操作 |
| II 分层与兼容 | 通过，保留现有售前和工单模块 | 通过，旧请求默认 SER01，原工单契约不变，运维限定入口复用原服务 |
| III 服务端授权和对账 | 通过，入口权限与工单权限分开 | 通过，按类型和对象范围统一过滤，导出和混合批量有负向验收，日志去敏 |
| IV 可追溯与恢复 | 通过，历史归属和同步冲突纳入调研 | 通过，双重唯一键、版本、摘要、审计、空库和增量验证及同批恢复见数据模型 |
| V 正常入口验证 | 通过，覆盖成功与失败 | 通过，验收指南包含角色、旧链接、日期样本、并发、失败及清理步骤 |

## Project Structure

### Documentation (this feature)

- [research.md](research.md) 记录现状、决策及替代方案。
- [data-model.md](data-model.md) 定义实体、约束、状态机、升级和恢复。
- [contracts/web.md](contracts/web.md) 定义导航、读写、批量、导出和拒绝规则。
- [contracts/oa.md](contracts/oa.md) 定义来源字段、日期口径、配置和重放。
- [quickstart.md](quickstart.md) 提供实施后隔离验证命令、样本和结果。

### Source Code (repository root)

| 代码位置 | 实施责任 |
| --- | --- |
| prdmanage-frontend/src/layouts/AppShell.vue、router/index.ts | 原位更名、菜单显式选择、旧链接兼容、路由权限和返回 |
| prdmanage-frontend/src/views/presales、views/issue、api | 提取共享清单容器和可嵌入结果区，复用表单、详情、来源面板和导出；运维页上下文贯穿原工单操作 |
| prdmanage-backend/src/main/java/com/prdmanage/module/presales | 类型校验、清单与导出、写入归属、来源合并及按类型批次 |
| 同级 issue、access、export | 工单限定入口、数据范围和版本控制、导出条件白名单及审计 |
| 同级 analytics、overview、performance、integration、rd、system | 检查原售前指标、关联统计和下钻。区分统计筛选与通用对象关联 |
| prdmanage-backend/src/main/resources/db | Flyway 新迁移和 schema-descriptions.json，保留现有迁移校验和 |
| prdmanage-backend/src/test/java/com/prdmanage/module | 补充过滤、同号、同步、权限、统计回归和双入口测试 |

**Structure Decision**: 按现有业务模块扩展。支持类型在过滤器、读写服务和同步策略中传递，工单范围由服务端限定入口确定。两类业务共享清单布局，各自保持原状态规则。详细实施顺序见[项目计划](../../plan/plan-20261222-01-技术支持五页签.md)。

## Complexity Tracking

两次检查均无例外。当前阶段止于设计，不生成任务清单、不改代码、不执行发布。

## 实施验证

在 V22 副本恢复、升级并按 ID 和编号核对。对照同量首页及计数的索引与 P95，详见[查询复核](query-review.md)。T008 验证物理恢复，T023 验证按流程恢复活动批次。新增支持流程缺少申请人时正常导入，显示“来源未提供”。proposer_missing 为真时，技术占位人不参与提出人权限推导、筛选和人员统计。有权编辑者可补正，提交有效人员后清除标记。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立技术支持五页签实施方案及研究前、设计后宪法检查。 |
| 1.0.1 | 2026-12-22 | 补充性能与恢复验证口径。 |
