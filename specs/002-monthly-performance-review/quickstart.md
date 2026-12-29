# 隔离验证指南

供实施后执行。基线参见[技术计划](plan.md)，验收依据为[规格](spec.md)。测试月份 M、人员和 OA 样本均使用虚构数据。不得指向工作区或生产库。

## 1. 环境与构建

使用独立工作副本、JDK 21、Maven、项目可用 Node/npm、MySQL 8 和 Redis。由测试环境预建专用空库 prdmanage_performance_it 与手工验证库 prdmanage_review_demo，分别授予应用及迁移账号必要权限。安全注入 PRD_DB_USER、PRD_DB_PASSWORD、PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD、PRD_JWT_SECRET 和所需的 Redis 密码。先核实 23327、26327 属于独占测试实例，25127、28027 空闲。仓库根目录 PowerShell 执行。

```powershell
Get-NetTCPConnection -State Listen | Where-Object LocalPort -in 23327,26327,25127,28027
if ($env:PRD_JDBC_URL) { throw '解除外部地址覆盖后再验证' }
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_DB_PORT='23327'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_REDIS_PORT='26327'
$env:PRD_REDIS_PREFIX='review-it:'
$env:PRD_FILES_ROOT=Join-Path $PWD '.local/review-it/files'
New-Item -ItemType Directory -Force -Path $env:PRD_FILES_ROOT | Out-Null
$mvn=if(Get-Command mvn.cmd -ErrorAction SilentlyContinue){'mvn.cmd'}else{'C:\Tools\apache-maven-3.9.9\bin\mvn.cmd'}
$pom='prdmanage-backend/pom.xml'
& $mvn -B -ntp -f $pom clean package
if ($LASTEXITCODE) { throw '后端构建失败' }
npm.cmd --prefix prdmanage-frontend ci
if ($LASTEXITCODE) { throw '依赖安装失败' }
npm.cmd --prefix prdmanage-frontend run build
if ($LASTEXITCODE) { throw '前端构建失败' }
$jar=@(Get-ChildItem prdmanage-backend/target/prdmanage-backend-*.jar)
if ($jar.Count -ne 1) { throw '请核对构建产物' }
foreach ($db in 'prdmanage_performance_it','prdmanage_review_demo') {
  $env:PRD_DB_NAME=$db
  java.exe -jar $jar[0].FullName --migrate-only
  if ($LASTEXITCODE) { throw '迁移失败' }
}
$env:PRD_MIGRATION_PASSWORD=$null
$env:PRD_DB_NAME='prdmanage_performance_it'
$env:PRD_PERFORMANCE_IT='true'
& $mvn -B -ntp -f $pom '-Dtest=PerformanceScorerTest,PerformanceIntegrationTest,PerformanceAdjustmentIntegrationTest' test
if ($LASTEXITCODE) { throw '旧绩效回归失败' }
```

检查 surefire-reports 的实际执行数和跳过原因。下列专项测试类为实施时新增，沿用上述隔离库保护，未创建或跳过不能视为验证通过。

```powershell
& $mvn -B -ntp -f $pom '-Dtest=MonthlyReviewRulesTest,MonthlyReviewIntegrationTest,ReviewCutoverIntegrationTest,ReviewFreezeIntegrationTest,ReviewCoverageIntegrationTest' test
if ($LASTEXITCODE) { throw '新绩效专项失败' }
$env:PRD_PERFORMANCE_IT=$null
$env:PRD_DB_NAME='prdmanage_review_demo'
$env:PRD_REDIS_PREFIX='review-demo:'
$env:PRD_FILES_ROOT=Join-Path $PWD '.local/review-demo/files'
New-Item -ItemType Directory -Force -Path $env:PRD_FILES_ROOT | Out-Null
$env:PRD_API_PORT='28027'
java.exe -jar $jar[0].FullName
```

在第二个无凭据终端运行以下命令。使用测试环境准备的授权账号和本地 OA 替身，禁止连接真实 OA。演练启用前按[模型](data-model.md)准备首月名单、两个旧维度历史样本和切换基线。使用测试时钟跨月，不调整主机时间。

```powershell
Invoke-RestMethod http://127.0.0.1:28027/actuator/health/readiness
$env:PRD_API_URL='http://127.0.0.1:28027'
npm.cmd --prefix prdmanage-frontend run dev -- --port 25127 --strictPort
```

## 2. 通过正常入口验收

打开 http://127.0.0.1:25127，按[页面及权限契约](contracts/web.md)核对。先在未启用环境验证旧行为，再在已归档并启用的测试期间验证新行为。

| 规格 | 操作与通过依据 |
| --- | --- |
| SC-001、011、012 | 角色管理和人员页各试四岗位及六组冲突，含并发更换、撤销、普通授权与部门继承。冲突零写入，权限不变。月表 11 列共 26 行，样表各 100 分 |
| SC-013、014 | 复现故事 1 场景 6、7。每名组长每维度 3 项扣 1 分。12 月中转岗，整月原组，1 月新组，回查不变 |
| SC-005、006、008 | 按[取数契约](contracts/scoring.md)分别投放 5 个处理中、11 个完成、5 个其他节点及跨类同号、重复批次、仅节点变化。混合样例 5 完成加 5 未完成。移除指定完成值 5 项待核。另验 11 月提交 12 月归档及 10 次计划日边界 |
| SC-007、009、010、015 | 两类任务各验证跨月扣 1 和 1.5 分、合办去重、34 张有效单加 1 张缺日期单无单量奖励、零单四岗位保底。模拟一次同步失败，不能认定零单 |
| SC-002、003 | 逐项核对 30、34、35、54、55、60 单奖励为 0、0、1、4、5、5。40 单例为 50.5 和 103.5 分。覆盖培训封顶、扣分保底、投诉表扬、提案越界、缺认定与反馈留空 |
| SC-004 | 有权、仅本人、无权、原单受限账号对照清单与明细，直接越界读取及写入均失败。核对重复提交、版本冲突、切月迟到响应、窄屏换行和分页 |
| SC-016 | 在基线副本演练增量迁移，按不同授权账号保存 M 前旧清单、分数、明细、调整、趋势、下钻和导出。切换后修改源任务再对照，旧结果不漂移。调整、附件等越权写入失败。M 月只出新分，空库及备份恢复同样核验 |

## 3. 边界复验

1. SC-012、014 在角色页更换后立即读取当月及次月，前者不变，后者显示待生效分配。启用前按已确认的首月名单预置。正式启用后月内首次分配从次月生效，月初无角色者当月提示待核，禁止追溯回填。验证次月生效前撤销分配不会改变当月。US1 只验组长成员集合，US2 才核对 SC-013 的八组实际明细和扣分。
2. SC-002、006、015 取 55 张有效单且无逾期，支持组员技术支持应为 60 分。重复核算仍为 60。已完成任务仅缺完成日期时待核，同时缺计划日期时排除，分别验证 OA 和研发任务。
3. SC-005、010 对每类模拟漏一张在途单、等量错单、整批失败、无可信基线。验证待核且无奖励。补采后复核来源键集合，状态变化产生新事实，相同内容跨批次保留两个观察关联同一事实，回放不重复。用未授权和无完整范围身份验证不能补采或发布。
4. SC-004、016 以全权、部分证据、功能无权、人员越界四类账号核对[可见性矩阵](contracts/web.md)。受限时只核对可见分页总数与记录，原始单据、隐藏数量和未授权分数不可见。旧导出同范围对照。
5. SC-003、004 隔离环境以完整核算范围及冻结权限调用冻结契约。月中、待核、过期版本、并发水位变动均拒绝。完整月份提交成功后同键重试只冻结一次，异文冲突，降权重试拒绝。冻结后重算、事件、反馈均不能改写，晚到证据只登记差异，批准栏不变。注入写失败验证去重记录和业务写入一同回滚。
6. 按[性能目标](plan.md)对照 10 人与 20 人满页的 SQL 次数、访问 OA 次数和 P95，复查超线样例并登记差异。未获确认的建议线不作业务验收结论。

## 4. 证据及清理

保存基线提交、迁移号、样本编号、请求标识、授权范围、通过及跳过数量、性能对照和脱敏截图。按[恢复方案](data-model.md)在隔离副本注入归档中断并验证恢复。Ctrl+C 结束两个前台进程，复查 25127、28027 已释放。仅停止本次创建的独占依赖并清理已确认的测试数据，保留必要的恢复证据。

隔离专项同时运行 MonthlyReviewScorerTest、OaLaggingReplayUnitTest。性能测试需单独设置 PRD_REVIEW_BENCHMARK=true 并仅运行 ReviewBenchmarkIntegrationTest，结束后解除。切换和恢复完整命令见[操作手册](cutover-runbook.md)，不得把演练月份用于实际切换。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 登记隔离构建、专项测试、16 项验收和恢复步骤。 |
| 1.0.1 | 2026-12-22 | 增加冻结、补采、分级对账、并发和性能复核步骤。 |
| 1.0.2 | 2026-12-22 | 补充专项测试、性能与恢复入口。 |
