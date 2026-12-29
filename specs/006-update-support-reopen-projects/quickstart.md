# 006 隔离验收指南

**版本** 1.0.2　**日期** 2026-12-29　[计划](plan.md) · [同步与只读](contracts/support.md) · [月考与重开](contracts/review-and-project.md)

以下步骤供实现后执行。1.29.1 用于复现旧行为。只在独立工作副本和可恢复的合成数据上测试，不连接真实 OA、工作区业务库或 126。先为每轮建立独立快照。

## 1. 环境与构建

Windows PowerShell 从仓库根目录执行。准备 JDK 21、Maven 3.9.9、Node 22.12+、npm、Edge、MySQL 8.0.16 以上的 8.0 实例和 Redis。按[004 第 1 节](../004-automate-oa-performance/quickstart.md)的四组库名与端口准备独占实例，禁止外连。先确认应用端口空闲及数据库端口归属，不停用无关进程。 T012 另用空白的 prdmanage_dbviewer_it 专库，示例独占端口为 MySQL 23867、Redis 26867。先确认实例和账号仅供该轮测试，否则停止。

```powershell
$ErrorActionPreference='Stop'
$repo=(Get-Location).Path
$pom="$repo/prdmanage-backend/pom.xml"
$front="$repo/prdmanage-frontend"
$guard="$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1"
$mvn=if(Get-Command mvn.cmd -ErrorAction SilentlyContinue){'mvn.cmd'}else{'C:/Tools/apache-maven-3.9.9/bin/mvn.cmd'}
Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in 23327,26327,23657,26657,23767,26767,23437,26437,23867,26867,28037,25137,28999 } | Select-Object LocalAddress,LocalPort,OwningProcess
if(Get-ChildItem Env: | Where-Object Name -Match '^(PRD_|SPRING_|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS)'){throw '请使用干净终端'}
& $mvn -B -ntp -f $pom clean package
if($LASTEXITCODE){throw '后端构建失败'}
$jars=@(Get-ChildItem "$repo/prdmanage-backend/target" -Filter 'prdmanage-backend-*.jar')
if($jars.Count -ne 1){throw '核对候选包'}
$jar=$jars[0].FullName
npm.cmd --prefix $front ci
if($LASTEXITCODE){throw '前端依赖失败'}
npm.cmd --prefix $front run build
if($LASTEXITCODE){throw '前端构建失败'}
```

## 2. 迁移及回归

每轮选一个 suite，先为 T012 单独执行 dbviewer，再按阶段执行 performance、presales、oa、browser。仅由隔离环境注入该库专用的 PRD_DB_USER、PRD_DB_PASSWORD、PRD_REDIS_PASSWORD、PRD_JWT_SECRET 和迁移专用 PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD。禁止输出凭据。 每套使用干净进程，保留第 1 节路径变量。数据库查看专库只跑空库迁移后的用例，不能装入业务样本。

```powershell
$suite='dbviewer'
$ports=@{dbviewer=23867;performance=23327;presales=23767;oa=23657;browser=23437}
if(!$ports.ContainsKey($suite)){throw '未知专库'}
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_DB_NAME=if($suite -eq 'browser'){'prdmanage_review_e2e7'}else{"prdmanage_$($suite)_it"}
$env:PRD_DB_PORT=[string]$ports[$suite]
$env:PRD_REDIS_PORT=[string]($ports[$suite]+3000)
$env:PRD_REDIS_PREFIX="plan006-$($suite):"
$env:PRD_FILES_ROOT=Join-Path $repo ".local/plan004/006/$suite/files"
New-Item -ItemType Directory -Path $env:PRD_FILES_ROOT -Force | Out-Null
$env:PRD_OA_ALLOWED_URLS='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
$env:PRD_OA_SCHEDULER_ENABLED='false'
$env:PRD_REVIEW_REFRESH_ENABLED='false'
function Assert-Feature006Suite {
  if($suite -ne 'dbviewer'){
    & $guard $suite
    return
  }
  if($env:PRD_DB_NAME -cne 'prdmanage_dbviewer_it' -or $env:PRD_DB_HOST -ne '127.0.0.1' -or
     $env:PRD_REDIS_HOST -ne '127.0.0.1' -or $env:PRD_DB_PORT -ne '23867' -or $env:PRD_REDIS_PORT -ne '26867'){
    throw '库名或回环端口不匹配'
  }
  if($env:PRD_JDBC_URL -or (Get-ChildItem Env: | Where-Object Name -Match '^(SPRING_|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|PRD_.*(_IT|_BENCHMARK)$)')){
    throw '请清除外部配置和其他测试开关'
  }
  if($env:PRD_OA_ALLOWED_URLS -cne 'http://127.0.0.1:28999/TuShu/getWorkflowInfo' -or
     $env:PRD_OA_SCHEDULER_ENABLED -ne 'false' -or $env:PRD_REVIEW_REFRESH_ENABLED -ne 'false'){throw '未隔离调度'}
}
Assert-Feature006Suite
try {
  java.exe -jar $jar --migrate-only
  if($LASTEXITCODE){throw '迁移失败'}
} finally {
  $env:PRD_MIGRATION_USER=$null
  $env:PRD_MIGRATION_PASSWORD=$null
}
$cases=@{dbviewer='DatabaseViewerIntegrationTest';performance='*Review*Test,Performance*Test,PostOnlyContractTest';presales='OaPresalesBatchTest,Presales*Test,SupportScopeIntegrationTest';oa='OaSyncRunIntegrationTest,OaScheduleIntegrationTest,Issue*Test'}
if($suite -ne 'browser'){
  Assert-Feature006Suite
  try {
    switch($suite){
      dbviewer {$env:PRD_DATABASE_VIEWER_IT='true'}
      performance {$env:PRD_PERFORMANCE_IT='true'}
      presales {$env:PRD_PRESALES_IT='true'}
      oa {$env:PRD_OA_SYNC_IT='true'}
    }
    $started=Get-Date
    & $mvn -B -ntp -f $pom "-Dtest=$($cases[$suite])" test
    if($LASTEXITCODE){throw '专库测试失败'}
    if($suite -eq 'dbviewer'){
      $report=Get-Item -LiteralPath "$repo/prdmanage-backend/target/surefire-reports/TEST-com.prdmanage.module.database.DatabaseViewerIntegrationTest.xml"
      if($report.LastWriteTime -lt $started){throw '报告非本轮生成'}
      $result=([xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $report.FullName)).testsuite
      if([int]$result.tests -lt 1 -or [int]$result.skipped -ne 0 -or [int]$result.failures -ne 0 -or [int]$result.errors -ne 0){throw '数据库查看验收未通过'}
    }
  } finally {
    $env:PRD_DATABASE_VIEWER_IT=$null
    $env:PRD_PERFORMANCE_IT=$null
    $env:PRD_PRESALES_IT=$null
    $env:PRD_OA_SYNC_IT=$null
  }
}
```

检查 Surefire 实际执行与跳过数。用空库、带旧人工值和受保护月表的 V36 副本及再次执行三轮验证[迁移约束](data-model.md)。比较升级前后来源计数、旧日期、已签月表、无来源工单和其他日期。纯迁移不得启动自动任务。单独验证将升级前备份恢复到另一隔离实例并用原包读取。

运行 T012 前核对数据库查看专库使用 MySQL 8.0、工单和项目成员表为空、测试 ID 未占用。数据库查看用例自行创建随机 Redis 前缀和临时目录。记录三列物理类型、元数据、受限读取与单独报告的执行数。其他四套库仍使用原隔离检查。

旧集成用例分三组。OA 单据从同步建立，原有手改、来源确认、绑定、历史关闭的成功断言改为拒绝且无副作用。普通需求、Bug 通过原入口创建，存量手工支持记录从隔离种子载入，保留适用的成功断言。同步后再同步仍须成功。上面的专库命令用于全套回归。分阶段在对应库按实际测试方法缩小 -Dtest 范围，T028、T055 分别只跑已实施部分，依赖 US4 的旧写用例在 T072 补跑，T086 完整复跑，不得将未跑部分计为通过。

## 3. 正常入口联调

页面库按[003 样本准备](../003-unify-performance-adjustments/quickstart.md)及[005 隔离时钟](../005-apply-monthly-roles/quickstart.md)准备当前业务月、正式启用的合成样本。计时组 169 人、至少 170 条有效支持明细，含个人及同组多人负责的单据。固定 12 月示例时对齐测试时钟、规则启用月和数据月份，不修改主机时钟。另建未启用、签字、批准、冻结和历史月份副本。

独立终端直接启动 T002 新建的 006 回环样本，首次验收前确认脚本存在。沿用 004 的协议及五类起始日期，按样本内的 boundaries 配置。以环境变量 FIXTURE_006 选择场景，每次只重启本轮样本进程，保持流程、单号和处理人不变。依次选择 missing、valid、changed、invalid、conflict、clear、invalid、restored、archived。另用 empty、error、delay 验证缺席、失败及互斥。预期日期依次为空、15 日、16 日、沿用 16 日、沿用 16 日、空、异常且不恢复、15 日。archived 用于运维归档，须确保前后均能返回目标单。

```powershell
$env:FIXTURE_006='missing'
node ./specs/006-update-support-reopen-projects/e2e/oa-fixture.cjs
```

后端沿用第 2 节 browser 终端。前端另用不含凭据的终端。定时验收仅在回环配置核实后短时开启测试进程的 OA 调度，月考自动刷新独立开启。

```powershell
if($suite -ne 'browser'){throw '仅限页面库'}
& $guard browser
$env:PRD_BIND_ADDRESS='127.0.0.1'
$env:PRD_API_PORT='28037'
$env:PRD_CORS_ORIGINS='http://127.0.0.1:25137'
$env:PRD_REVIEW_REFRESH_ENABLED='true'
java.exe -jar $jar
```

```powershell
$env:PRD_API_URL='http://127.0.0.1:28037'
npm.cmd --prefix ./prdmanage-frontend run dev -- --host 127.0.0.1 --port 25137 --strictPort
```

从 `http://127.0.0.1:25137` 登录。准备系统管理员、原有维护权经办人、只有查看权和无权用户，以及项目编辑与任务新增权分离的账号。直接请求在同一隔离身份中重放，不外传会话。

## 4. 逐项验收

| 标准 | 操作和预期 |
| --- | --- |
| SC-001、SC-008 第一步（T028） | 两类同号各验首次有值、首次无值、补填、仅日期变化、明确清空、重复共 12 组。来源、筛选、清单、详情、导出一致。两类 × 两身份 × 填写、改写、清空共 12 次拒绝。旧人工日 10 日不显示，OA 补至 15 日才显示。两类各一张无来源手工单验证普通资料可改、改期被拒绝、旧日期不参与当前展示和筛选。此步只验同步和展示。另测缺键、冲突、非法日、旧值等于推算日、缺失观察补采及无法重建 |
| SC-004 | 运维和原工单同时触发只执行一次，查无结果、失败、终态写入失败重试，GET 无写入。同步结束后两处同单同状态。五类 OA 均无历史状态更新，候选及计数排除，选中、全部、旧预览误关 0，普通工单可关闭 |
| SC-005、SC-009 | 五类 × 两身份 × 增改删共 30 组同时查界面和直接请求，成功 0。各类同单同步两次只新增 5 条。重放原工单改删、旧表单、更换来源、混合批量、附件、优先级、历史补日期、关联删除与合并，确认 OA 原单未变且无权者不可读。已授权且有维护权的已开放单据写请求核对 409 OA_SOURCE_READ_ONLY。无权沿用鉴权拒绝，未开放 DELETE 按原路由返回 404 或 405，不要求业务提示。验证普通工单和存量手工单 |
| SC-002、SC-007 | 在月度考核、个人月表、计分依据、绩效调整对同版。两类 × 个人和组长 × 五种情形共 20 组，按期、完成晚两天、处理中晚两天、完成缺日、处理中缺日原扣 0、1、1、0、0。再按故事 2 场景 5～7 核对 12 组，包括 34/35、20/35、旧单切换，分差 0 |
| SC-008 第二步（T045） | 在隔离快照中复用 T028 的同两张单，17 日完成。仅有人工旧值时原扣、实扣均 0，补齐 OA 15 日后无核定时均 1 分，两阶段证据齐备才通过。 |
| 故事 2 场景 8～9 | 同月同人同单原扣 1、核定 0.5，清空再恢复时实扣 0.5 → 0 → 0.5。另测新原扣更低、RESTORE、跨月和组长独立核定。预计 15 日后收到非法或冲突日仍按 15 日计扣并显示异常，清空后再异常不恢复旧日。 |
| SC-003 | 补填、改期、清空分别从成功批次生效计到页面新版或明确待核原因，三次各 ≤60 秒。核对新旧规则、历史核定、签批保护、重复运行及跨月重启。受保护成绩覆盖 0，不以手工核算代替。另测新旧规则切换时分数相同的已签字及批准样本，预检和锁内复核均保护整月，页面给出具体原因。无保护对照组正常发布 |
| SC-006 | 项目清单编辑已完成项目并保存，状态不变且不能新建任务。详情恢复开发，旧开始日保留，结束日清空。新增任务后完成项目应拒绝，完成任务再关闭应成功。核对日志、无权限、直接和继承归档、已完成上级、过期版本、并发重开仅一次成功 |

归档脱敏批次、单号、版本、前后值、计时、拒绝结果、截图、测试报告及未完成项。停止本次启动的进程和子进程，核对 28999、28037、25137 已释放。仅清理本轮可丢弃的隔离资源。

## 5. 本轮复验命令

先执行 node e2e/oa-fixture.cjs --check。在 23437 的新 V36 页面库按 baseline.sql 注释注入一次性测试密码摘要，备份后用候选包升级，运行 migration-check.sql 应得 9。运行浏览器脚本时使用已隔离的页面库环境和 PRD_DEMO_CRED，Node 需可找到 Playwright 与 Edge，脚本自己开启回环样本时不要再单独运行 oa-fixture.cjs。仅页面进程连续测试时可设 PRD_LOGIN_ACCOUNT_LIMIT=100，OA 定时仍关闭。

从此目录执行 node e2e/dates.cjs、node e2e/operations.cjs --clear，停止页面后端，独立备份后导入 e2e/review-dates.sql。按该文件注释配置隔离授权及月份重启，执行 node e2e/review-dates.cjs、node e2e/operations.cjs、node e2e/readonly.cjs、node e2e/project-reopen.cjs、node e2e/layout.cjs。重复只读新增验证使用独立 FIXTURE_TAG，例如 READ006B。重复月考验证恢复对应合成快照。

后端补跑 -Dtest=RdProjectReopenTest,RdCascadeDeleteTest,OaSourcePolicyTest,OaMergeGuardTest,CollaborationTargetsTest,PostOnlyContractTest。工单测试包含故障触发器，需该临时 MySQL 实例允许验收用户在专库创建触发器。驾驶舱两类、角色目录、合并、导入和历史日期测试按各自测试类的库名和独立开关运行，不能混入上述五个实例。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 建立构建、分库迁移、正常入口联调和九项验收指南。 |
| 1.0.1 | 2026-12-29 | 补充独立数据库查看专库与报告检查，使用 006 样本，拆分旧值验收并增加核定恢复与保护反例。 |
| 1.0.2 | 2026-12-29 | 补充页面样本准备、六个浏览器入口及专项回归命令。 |
