# 007 月度绩效加减分隔离复验

**版本** 1.0.1　**日期** 2026-12-29

[计划](plan.md) · [逐例输入](../../plan/plan-20261229-02-月度绩效考核加减分规则.md) · [已有运行证据](acceptance.md)

## 1. 准备独占测试环境

在独立工作副本的仓库根目录使用 Windows PowerShell。使用 Java 21、Maven 3.9.9、Node 22.12+、npm、MySQL 8.0.44、Redis、Edge，保证 Node 能从浏览器脚本解析 playwright。参照[隔离配置](../004-automate-oa-performance/quickstart.md)准备两个独占的空库及 Redis。仅使用合成数据，断开外部 OA。不得指向本地业务库、15127 或 126。浏览器固定样本依赖上海时间 2026-12-18 至 12-31，窗口外在专用虚拟环境复现，禁止修改工作区系统时间。

从干净终端开始，确认路径、端口占用者与测试实例一一对应，28037 和 25137 空闲。先构建一次。以下命令假定 Maven 在 PATH 中。

```powershell
$ErrorActionPreference='Stop'
$repo=(Get-Location).Path
$front="$repo/prdmanage-frontend"
$pom="$repo/prdmanage-backend/pom.xml"
$feature="$repo/specs/007-update-review-scoring"
$guard="$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1"
Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in 23327,26327,23437,26437,28037,25137 } | Select-Object LocalAddress,LocalPort,OwningProcess
if(Get-ChildItem Env: | Where-Object Name -Match '^(PRD_|SPRING_|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS)'){throw '需要干净终端'}
mvn.cmd -B -ntp -f $pom clean package
if($LASTEXITCODE){throw '后端构建失败'}
$jar=(Resolve-Path "$repo/prdmanage-backend/target/prdmanage-backend-1.31.0.jar").Path
npm.cmd --prefix $front ci
if($LASTEXITCODE){throw '依赖安装失败'}
npm.cmd --prefix $front run build
if($LASTEXITCODE){throw '前端类型或构建失败'}
node.exe --check "$feature/e2e/scoring.cjs"
if($LASTEXITCODE){throw '浏览器脚本解析失败'}
```

## 2. 选择专库并验证迁移

先运行 performance。浏览器另开干净终端，复用上节路径变量和已构建 jar，改选 browser。仅向对应进程安全注入该专库的 PRD_DB_USER、PRD_DB_PASSWORD、PRD_REDIS_PASSWORD、PRD_JWT_SECRET、PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD。不要输出或提交凭据。

```powershell
$suite='performance'
if($suite -notin 'performance','browser'){throw '未知专库'}
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_DB_NAME=if($suite -eq 'performance'){'prdmanage_performance_it'}else{'prdmanage_review_e2e7'}
$env:PRD_DB_PORT=if($suite -eq 'performance'){'23327'}else{'23437'}
$env:PRD_REDIS_PORT=[string]([int]$env:PRD_DB_PORT+3000)
$env:PRD_REDIS_PREFIX="plan007-$($suite):"
$env:PRD_FILES_ROOT=Join-Path $repo ".local/plan004/007/$suite/files"
New-Item -ItemType Directory -Force -Path $env:PRD_FILES_ROOT | Out-Null
$env:PRD_OA_ALLOWED_URLS='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
$env:PRD_OA_SCHEDULER_ENABLED='false'
$env:PRD_REVIEW_REFRESH_ENABLED='false'
& $guard -Suite $suite
try {
  java.exe -jar $jar --migrate-only
  if($LASTEXITCODE){throw '迁移失败'}
} finally {
  $env:PRD_MIGRATION_USER=$null
  $env:PRD_MIGRATION_PASSWORD=$null
}
```

空库应到 V38。增量验证另取独立 V37 合成快照，同样执行迁移后重复校验。比较前后期间、月表、分项及调整记录，新增月份字段初始为空，无自动回算。测试恢复时仅将备份恢复至另一独占实例，对照校验值和原程序读取结果。

## 3. 个人、组长、人工与切换回归

```powershell
& $guard -Suite performance
$tests='ReviewScoringV3Test,ReviewLeaderAverageIntegrationTest,ReviewRevisedEventsIntegrationTest,ReviewScoringCutoverIntegrationTest'
$env:PRD_PERFORMANCE_IT='true'
try {
  mvn.cmd -B -ntp -f $pom "-Dtest=$tests" test
  if($LASTEXITCODE){throw '规则回归失败'}
} finally {
  $env:PRD_PERFORMANCE_IT=$null
}
```

核对 Surefire 报告，专库集成用例不得因环境条件跳过。完整回归将上面 $tests 替换为[验收记录](acceptance.md)中“合并运行选择”的 28 个类，再运行该块。1.31.0 的既有基线为 314 项，专库结果和默认构建不重复相加。

| 检查 | 预期 |
| --- | --- |
| 两个主营岗位，34、35、55 单且日期齐全、零实扣 | 主营分别 50、52、60，非主营 20 |
| 40 单中 5 单无计划，另有一天逾期 | 51，免扣后 53，恢复后 51。两笔半分必须先相加。 |
| 跨月暂停、多人承担 | 仅算本月，完成只计一次，核定一人不改他人。 |
| 同类组长与无任务成员 | 49、52、56、50 平均后为 51，另一位组长排除。 |
| 冻结、签批、旧版请求、重复提交 | 受保护分数与参与依据无变化，冲突无部分写入，重试无重复事项。 |

## 4. 两处页面联动

使用第 2 节 browser 专库，停止测试 Web 服务后准备数据。在同一 MySQL 会话中运行[006 基线](../006-update-support-reopen-projects/e2e/baseline.sql)、[007 样本](e2e/seed.sql)和[日期矩阵](../006-update-support-reopen-projects/e2e/review-dates.sql)。仅将基线中 expected_state 的缺列检查改为存在检查，其他防误用校验全部保留。准备仅授权该库的 MySQL 临时登录路径 review007，并安全注入临时演示密码对应的 bcrypt 值 PRD_DEMO_HASH。脚本不回显该值。

```powershell
& $guard -Suite browser
$old="$repo/specs/006-update-support-reopen-projects/e2e"
$base=Get-Content "$old/baseline.sql" -Raw -Encoding UTF8
$pattern="AND NOT EXISTS\(SELECT 1 FROM information_schema\.columns WHERE table_schema=DATABASE\(\)\s+AND table_name='t_review_oa_fact' AND column_name='expected_state'\)"
if([regex]::Matches($base,$pattern).Count -ne 1){throw '复核基线版本'}
if($env:PRD_DEMO_HASH -cnotmatch '^\$2[aby]\$[0-9]{2}\$[A-Za-z0-9./]{53}$'){throw '核对临时演示配置'}
$base=$base -replace $pattern,"AND EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='t_review_oa_fact' AND column_name='expected_state')"
$OutputEncoding=[Text.UTF8Encoding]::new($false)
try {
  @("SET @demo_hash='$env:PRD_DEMO_HASH'", $base, (Get-Content "$feature/e2e/seed.sql" -Raw -Encoding UTF8), "SET @variant='matrix'", (Get-Content "$old/review-dates.sql" -Raw -Encoding UTF8)) -join ";`n" | mysql.exe --login-path=review007 --protocol=TCP -h 127.0.0.1 -P 23437 --default-character-set=utf8mb4 --batch prdmanage_review_e2e7
  if($LASTEXITCODE){throw '样本加载失败，请从独立空库重新准备'}
} finally {
  $env:PRD_DEMO_HASH=$null
}
```

确认存在唯一 11 月冻结样本，12 月无既有人工事项。保留隔离快照以便重复测试。后端终端执行以下命令，仅对演示管理员设置所需权限。

```powershell
& $guard -Suite browser
$env:PRD_API_PORT='28037'
$env:PRD_REVIEW_REFRESH_ENABLED='true'
java.exe -jar $jar '--server.address=127.0.0.1' '--prdmanage.review.grants=991000:CALCULATE,991000:EVENT' '--prdmanage.review.valid-tasks-from=2026-12' '--prdmanage.review.scoring-from=2026-12'
```

另开前端终端，从仓库根目录执行。

```powershell
$env:PRD_API_URL='http://127.0.0.1:28037'
npm.cmd --prefix "$((Get-Location).Path)/prdmanage-frontend" run dev -- --host 127.0.0.1 --port 25137 --strictPort
```

确认测试 API 就绪、12 月已有规则 3 发布版、OA 调度关闭。第三个终端仅注入相同演示密码 PRD_DEMO_CRED，核对 25137 代理目标是 28037 后执行。

```powershell
$env:PRD_DB_NAME='prdmanage_review_e2e7'
$env:PRD_DB_PORT='23437'
$env:PRD_OA_SCHEDULER_ENABLED='false'
try {
  node.exe "$((Get-Location).Path)/specs/007-update-review-scoring/e2e/scoring.cjs"
  if($LASTEXITCODE){throw '页面复验失败'}
} finally {
  $env:PRD_DEMO_CRED=$null
}
```

期望出现 `PASS scoring UI`。对照[接口契约](contracts/reviews.md)核对提案 2、2、3 封顶 5，删除 3 后恢复 4，无附件表扬 12.5，组员不可登记管理项，组长一次违规得 3，两项平均可复算。只读核验 11 月仍为规则 1、FROZEN 第 1 版。12 月以程序返回的同一版次对账，勿硬编码版号。

## 5. 补充复验

### T013 独立恢复

按第 2 节使用匹配版本的旧包建 V37 专库。006 基线仅在内存中调整 expected_state 列的存在性检查。为避免影响第 4 节唯一冻结样本，将基线复制到独立演练库，准备包含签批、分项、规则说明和实际调整的两个版次。确认两个实例端口和库归属后，以 mysqldump --single-transaction 导出，向另一个实例的独占空库还原。用旧程序类路径中的 ReviewPeriodMapper.find 及只读连接核对期间、版次、规则和状态，核实分项之和与总分、调整与事项关联。逐组比较数量及校验值，结果格式见 [T013 记录](acceptance.md)。只保留脱敏摘要。

### T020、T022 日期与 T054、T057 总分

使用第 2 节的 performance 专库。先在单独空目录复制后端项目并加入[总分用例](e2e/ReviewTotalProbeTest.java)，不要写到正常应用源码目录中。使用第 3 节的合并测试类列表作为 $tests。下列命令同时运行[日期探针](e2e/ScoringDateProbe.java)，日期探针也可在第 4 节隔离 browser 库启动服务前独立执行。

```powershell
& $guard -Suite performance
$work=Join-Path $repo ('.local/plan004/verify007-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
Copy-Item -LiteralPath $pom -Destination "$work/pom.xml"
Copy-Item -LiteralPath "$repo/prdmanage-backend/src" -Recurse -Destination "$work/src"
Copy-Item -LiteralPath "$feature/e2e/ReviewTotalProbeTest.java" -Destination "$work/src/test/java/com/prdmanage/module/performance/ReviewTotalProbeTest.java"
if(($tests -split ',').Count -ne 28){throw '请按第 3 节选择完整合并列表'}
$env:PRD_PERFORMANCE_IT='true'
try {
  mvn.cmd -B -ntp -f "$work/pom.xml" "-Dtest=$tests,ReviewTotalProbeTest" test
  if($LASTEXITCODE){throw '专库测试失败'}
} finally {
  $env:PRD_PERFORMANCE_IT=$null
}
$report=Get-ChildItem "$work/target/surefire-reports/TEST-*.xml" | Select-Object -First 1
$xml=[xml](Get-Content $report.FullName -Raw -Encoding UTF8)
$cp=($xml.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
New-Item -ItemType Directory -Path "$work/probes" | Out-Null
javac.exe -proc:none -encoding UTF-8 -cp $cp -d "$work/probes" "$feature/e2e/ScoringDateProbe.java"
if($LASTEXITCODE){throw '日期探针编译失败'}
java.exe -cp "$work/probes;$cp" com.prdmanage.module.performance.review.ScoringDateProbe
if($LASTEXITCODE){throw '日期采信验证失败'}
```

核对 29 类 315 项全部通过，日期检查 16 项通过且事务回滚。确保待核个人总分为 NULL，零分人员为数值 0，不能将期间状态映射为全员无分。

### T033、T039 组长本人独立会话

第 4 节的 scoring.cjs 使用演示管理员。本人场景在另一份未启动的 V38 矩阵快照上执行，使用浏览器专库及同一临时凭据。在第 4 节装载 review-dates.sql 的同一数据库会话末尾追加 [leader-access.sql](e2e/leader-access.sql)，保留 @demo_hash 和 @variant。若从快照恢复，先核实目标为空库并在恢复后从该合成样本重新设置会话变量。

```sql
SET @variant='matrix';
SET @demo_hash=(SELECT password_hash FROM t_user WHERE id=991000 AND user_no='e2eadmin');
```

按第 4 节启动 API 与前端，将最后的 Node 命令改为 `node.exe "$feature/e2e/leader-access.cjs"`。确保使用 25137 和回环代理 28037，PRD_DEMO_CRED 仅本进程可用。预期 8 个独立非管理员会话、16 组同版 GET 及页面断言通过。检查[权限矩阵](plan.md#组长依据的查看与验收)中的全部组合。组长脚本不执行管理员写入流程。

### T040、T044 登记保护

使用未登记规则 3 的独占矩阵，关闭 OA 与月度调度，逐次启动并关停同一隔离 API。仅变更 scoring-from 参数，依次省略、传 2026-12、再次传 2026-12、传 2027-01。比较 t_review_cutover.version、scoring_from_month 和 t_operation_log 中 ENABLE_SCORING_V3 数量。确认仅首次授权登记一次，冲突启动被拒绝。随后恢复隔离月度刷新并使用正确月份，核实旧月保持冻结。

## 6. 记录和收尾

按 T01～T34 记录输入、实际结果、环境、失败或跳过原因。关闭本轮测试前后端及子进程，核对专库和 Redis 归属后停止测试实例，复查第 1 节端口，清理本轮临时凭据、测试数据与缓存。保留必要的脱敏日志与恢复证据。已发布工作区登录后版本弹窗须在授权会话另行复核，隔离登录不能代替。本轮复核结果见[验收记录](acceptance.md)。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-29 | 提供双专库迁移、后端回归、Edge 样本复现和历史保护核验方法。 |
| 1.0.1 | 2026-12-29 | 补充恢复、日期、总分、本人权限和启动保护复验，独立区分管理员与组长样本。 |
