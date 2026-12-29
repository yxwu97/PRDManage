# 005 隔离验证指南

**版本** 1.0.2　**日期** 2026-12-29　[计划](plan.md) · [契约](contracts/roles-and-reviews.md) · [模型](data-model.md)

用于实现后的验证。升级前的 1.28.5 按次月生效，可用于复现差异。以下命令从项目根目录的 Windows PowerShell 执行，仅操作独占、可丢弃的合成样本。不得在工作区业务库、126 或真实 OA 上运行。

## 1. 环境与构建

使用独立副本、JDK 21、Maven 3.9.9、Node 22.12 以上受支持版本、npm、MySQL 8.0.16 以上的 8.0 版本、Redis、Edge 和 Playwright。预建性能测试库 prdmanage_performance_it（23327、26327）和页面库 prdmanage_review_e2e7（23437、26437），分开准备空库和 V35 副本。先核对端口为空或已归属本次测试服务，禁止停用无关进程。

```powershell
$ErrorActionPreference='Stop'
$repo=(Get-Location).Path
$pom=(Resolve-Path -LiteralPath "$repo/prdmanage-backend/pom.xml").Path
$front=(Resolve-Path -LiteralPath "$repo/prdmanage-frontend").Path
$mvn=if(Get-Command mvn.cmd -ErrorAction SilentlyContinue){'mvn.cmd'}else{'C:/Tools/apache-maven-3.9.9/bin/mvn.cmd'}
Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in 23327,26327,23437,26437,28037,25137,28999 } | Select-Object LocalAddress,LocalPort,OwningProcess
if(Get-ChildItem Env: | Where-Object Name -Match '^(PRD_|SPRING_|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS)'){throw '请用干净终端并检查外部配置'}
& $mvn -B -ntp -f $pom clean package
if($LASTEXITCODE){throw '后端构建失败'}
$jars=@(Get-ChildItem -LiteralPath "$repo/prdmanage-backend/target" -Filter 'prdmanage-backend-*.jar')
if($jars.Count -ne 1){throw '候选包不唯一'}
$jar=$jars[0].FullName
npm.cmd --prefix $front ci
if($LASTEXITCODE){throw '前端依赖失败'}
npm.cmd --prefix $front run build
if($LASTEXITCODE){throw '前端构建失败'}
```

## 2. 专库迁移及测试

每个库独立使用干净终端，复用上节路径变量。由受控测试环境提供当前库专用的 PRD_DB_USER、PRD_DB_PASSWORD、PRD_REDIS_PASSWORD、PRD_JWT_SECRET 和迁移时的 PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD。勿在命令历史、截图或结果中保存凭据。继承 [004 隔离检查](../004-automate-oa-performance/e2e/check-isolation.ps1)要求的目录前缀，用 005 独立子目录。阻断外部 OA，核对 Redis 前缀与附件路径。

```powershell
$suite='performance'
$env:PRD_DB_NAME='prdmanage_performance_it'
$env:PRD_DB_PORT='23327'
$env:PRD_REDIS_PORT='26327'
# 页面库改用下列四项，再执行本节的公共环境设置及迁移
# $suite='browser'
# $env:PRD_DB_NAME='prdmanage_review_e2e7'
# $env:PRD_DB_PORT='23437'
# $env:PRD_REDIS_PORT='26437'
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_REDIS_PREFIX="review005-$($suite):"
$env:PRD_FILES_ROOT=Join-Path $repo ".local/plan004/005/$suite/files"
New-Item -ItemType Directory -Path $env:PRD_FILES_ROOT -Force | Out-Null
$env:PRD_OA_ALLOWED_URLS='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
$env:PRD_OA_SCHEDULER_ENABLED='false'
$env:PRD_REVIEW_REFRESH_ENABLED='false'
& "$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1" $suite
try {
  java.exe -jar $jar --migrate-only
  if($LASTEXITCODE){throw '迁移失败'}
} finally {
  $env:PRD_MIGRATION_USER=$null
  $env:PRD_MIGRATION_PASSWORD=$null
}
```

分别检查空库、带已签月表及未来安排的 V35 副本和二次运行。迁移完成前后对比历史、分配、确认、附件和归档清单，旧人员在册、序号均为零，工具执行期间无新增自动轮次。先验证备份能在另一隔离实例恢复，再验证升级。

```powershell
if($suite -ne 'performance'){throw '仅限性能测试专库'}
& "$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1" performance
try {
  $env:PRD_PERFORMANCE_IT='true'
  & $mvn -B -ntp -f $pom '-Dtest=ReviewRoleContractTest,ReviewCutoverIntegrationTest,ReviewAdjustmentReadContractTest,ReviewAdjustmentHistoryContractTest,MonthlyReviewIntegrationTest,ReviewRosterIntegrationTest,ReviewRefreshIntegrationTest,ReviewRefreshJobTest,ReviewAdjustmentScopeContractTest,ReviewAdjustmentConcurrencyTest,ReviewAdjustmentEventIntegrationTest,ReviewAdjustmentWriteIntegrationTest,ReviewFreezeIntegrationTest,ReviewLiveContractTest,MonthlyReviewScorerTest,PostOnlyContractTest' test
  if($LASTEXITCODE){throw '角色与月考回归失败'}
} finally { $env:PRD_PERFORMANCE_IT=$null }
```

逐一核对 Surefire 的实际执行数和跳过条件，不以默认构建结果代替专库测试。扩展已有测试类覆盖本指南。将旧的“12 月变更只影响 1 月”断言替换为本月生效，保留预置和人事档案次月生效反例。通过测试时钟推进月界，禁止改主机时间或暴露调时接口。

## 3. 页面联调

按 [003 第 2 节](../003-unify-performance-adjustments/quickstart.md)准备独立浏览器样本，复用 [月考数据](../002-monthly-performance-review/e2e/monthly-review.sql) 和 [调整数据](../003-unify-performance-adjustments/e2e/adjustments.sql)。按对应测试月份准备并核实启用状态，不能把 2026-11 的固定记录当作其他月份的实测结果。准备 169 人和不少于 170 条有效技术支持明细、固定研发任务、人工事项、跨组共同任务及无任务样本。签批、冻结、未启用、空月和已有未来角色安排分别使用独立副本。切换命令只对已备份的隔离样本执行。

七人对账组包含支持组员甲、研发组员、两位支持组长、两位研发组长和一位未分配人员。从其余 162 人中选择支持组员乙，准备甲独办及甲乙合办的不同业务键。乙留在支持组，参与组长汇总，不计入七人独立复算，也不另增样本。

页面库配置完成后，常规联调按下列命令分别运行后端和前端。SC-001 和跨月复核改用第 3.1 节后端。前端终端不带数据库凭据。确认本次 28037、25137 端口空闲。

```powershell
if($suite -ne 'browser'){throw '仅限页面专库'}
& "$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1" browser
$env:PRD_BIND_ADDRESS='127.0.0.1'
$env:PRD_API_PORT='28037'
$env:PRD_CORS_ORIGINS='http://127.0.0.1:25137'
$env:PRD_REVIEW_REFRESH_ENABLED='true'
java.exe -jar $jar '--prdmanage.review.valid-tasks-from=2026-11'
```

```powershell
$env:PRD_API_URL='http://127.0.0.1:28037'
npm.cmd --prefix ./prdmanage-frontend run dev -- --host 127.0.0.1 --port 25137 --strictPort
```

从 http://127.0.0.1:25137 登录。自动核算测试不授予人工核算权。验证手动办理和权限反例时按 [004 隔离授权说明](../004-automate-oa-performance/quickstart.md)另配有权、无权账号。不得以给两位组长配置额外菜单或原单权替代职责授权。

### 3.1 隔离时钟与真实调度

停止本次普通后端，确认 28037 已释放，保留 25137 前端。沿用第 1、2 节的页面专库终端及变量，注入隔离登录样本所需的 PRD_DEMO_CRED。先恢复独占样本，核对数据库、端口、Redis、附件目录与 OA 限制。禁止在生产包暴露调时接口或更改宿主机时间。

```powershell
if ($suite -ne 'browser') { throw '仅限页面专库' }
if (Get-NetTCPConnection -State Listen -LocalPort 28037 -ErrorAction SilentlyContinue) { throw '28037 已占用' }
& "$repo/specs/004-automate-oa-performance/e2e/check-isolation.ps1" browser
if (!$env:PRD_DEMO_CRED) { throw '缺少隔离样本登录配置' }
$env:PRD_BIND_ADDRESS='127.0.0.1'
$env:PRD_API_PORT='28037'
$env:PRD_CORS_ORIGINS='http://127.0.0.1:25137'
$env:PRD_OA_SCHEDULER_ENABLED='false'
$env:PRD_REVIEW_REFRESH_ENABLED='true'
try {
  $env:PRD_ROLE_CLOCK_IT='true'
  if (Test-Path "$repo/.local/plan004/005/timing.csv") {throw '请先归档上轮计时 CSV'}
  $env:PRD_ROLE_CASE='.*'
  & $mvn -B -ntp -f $pom "-Dlive.test.root=$repo" '-Dtest=ReviewRoleClockIntegrationTest' test
  if ($LASTEXITCODE) { throw '隔离调度验证失败' }
} finally {
  $env:PRD_ROLE_CASE=$null
  $env:PRD_ROLE_CLOCK_IT=$null
  $env:PRD_REVIEW_REFRESH_ENABLED='false'
}
```

ReviewRoleClockIntegrationTest 仅在 PRD_ROLE_CLOCK_IT 启用且隔离检查通过时运行。测试通过 Spring Boot 定端口 Web 实例注入 MutableBusinessClock，只控制业务日期。由 BackgroundJobConfiguration 正常启动 ReviewRefreshJob，保留真实 10 秒周期，禁止手动 tick、另建调度器或调用核算接口。勿直接复用 004 关闭自动刷新并自行驱动 tick 的测试配置。测试进程驱动 Edge 的 role-latency.spec.ts 及 T057 跨月用例，仅传隔离登录所需配置，不向浏览器传数据库凭据。核对 Surefire 无跳过且收到 16 条完整计时记录。

每轮使用可重建样本，重置前停止该轮实例，防止初始化数据被后台提前处理。启用首算在正式配置已就绪、业务时钟尚未到启用月时启动。新月首算从已启用且前月已发布开始。由测试进程推进上海月界。连续变更用测试同步点确认旧轮已开始，待最后变更提交后释放旧轮，不持有阻塞该保存的锁。另用未发布样本跨月验证撤权，失败、受阻和恢复不计入正常计时轮次。

启动前在 Node 模块路径中配置 Playwright，确保 Edge 可用。每轮使用独立 Redis 命名空间，登录限流参数保持不变。首次分配触发授权复核时，若筛选框被清空，则在新版出现后重新查询同一人，查找耗时仍计入 t2。计时 CSV 保存同一 JVM 内的单调时钟纳秒值，不代表日期。检查 16 条记录时运行以下命令。

```powershell
& "$repo/specs/005-apply-monthly-roles/e2e/observe-roles.ps1" -Mysql (Get-Command mysql.exe).Source -TimingFile "$repo/.local/plan004/005/timing.csv"
```

另在恢复后的干净 V36 页面副本执行跨年场景，不能与上一组共用正在运行的后端。保留 25137，按上面相同的环境执行 Maven，将 PRD_ROLE_CASE 设置为 boundary，省略计时文件检查。此场景使用 role-access.sql 限制两位合成组长的独立权限，暂停发布后跨年，两组均不得取得旧组依据。该场景单列一项，不计入 16 轮。

### 3.2 计时证据

用同一 Java 测试进程的单调时钟记录下表事件。日期跳变只影响业务月，禁止跨进程直接相减时钟值。每轮按同一业务月、角色批次、版号和预期人员核对，另存可读时间和实际状态。

| 事件 | 观察点 |
| --- | --- |
| t0 | 到达启用月或新月的时钟切换点，角色变更取最后一次有效保存事务提交时刻。用测试事务回调记录，不从下次轮询开始算 |
| t1 | 对应最新输入的后台发布或明确待核结论提交完成。由测试事务提交回调采集，只读观察脚本核对落库结果，禁止把上次成功时间当成本轮完成 |
| t2 | Edge 首次实际显示同月正确结果或具体待核原因并通过可见性和内容断言，测试进程收到浏览器即时通知时记录。仅返回 HTTP 响应不算可见 |

每类一轮保持成绩页可见，另一轮在 t0 前关闭所有成绩和调整页，保留独立角色操作入口及已登录会话。关页轮次在 t1 后立即打开目标页面，保留加载耗时。分别记录后台耗时 t1−t0 和页面耗时 t2−t0。要求 t0 ≤ t1 ≤ t2，16 轮每轮 t2−t0 ≤ 60 秒。缺事件、错版、超时、后台失败及仅显示等待均标记未达标，保留原轮次。

## 4. 验收与证据

| 对应标准 | 操作与样本 | 通过条件 |
| --- | --- | --- |
| SC-001 | 按第 3.1、3.2 节验证启用首算、新月首算、首次分配、跨组、升降职、取消、批量、运行中再变更各 2 次 | 16/16 页面可见耗时均在 60 秒内，分别留存后台与页面耗时。未点击核算，无 OA 采集 |
| SC-002 | 系统管理 → 角色管理 → 绩效角色 → 详情与成员，另从用户详情进入。分别设置四岗和取消 | 10/10 两处生效月、人员数和有效值一致。研发部在职非管理员取消后待核，其余不符合名单条件者退出 |
| SC-003 | 七名核心人员及留在原组的辅助组员乙。转岗前后分别独立计算个人及组长，并核对月度列表、个人月表、依据、调整 | 支持转研发基础分 50/20 变 20/50。独办转新组，原组合办因乙仍在原组而保留，每组仅计一次。晋升后一次未执行扣至 3 分，降回组员只登记。分差 0 |
| SC-004 | 原组长打开详情、编辑、历史、另一后台页。转组、撤任后立刻重放旧提交及直达读取，模拟延迟、核算失败再恢复前台。月底转组后保留未发布状态跨年，复核旧链接、重启和原月重新核对前后权限。对照新组长、管理员和普通人员 | 旧职责无权请求成功 0 次，复核后残留 0 项。跨月不恢复旧职责，新职责不泄露旧组依据。未核对前拒绝依赖旧结果的调整、签批和冻结。两扣分项仅查改，五类人工项按范围增删改查，独立原单与档案授权不变 |
| SC-005 | 保持分配版本不变，将预置切为正式，旧草稿提交须整批 409。另测缺基线首次写入、旧成功请求回放、月末等待锁、跨年同请求重放、过期批次、并发重算、失败重启、签批人退出、冻结和归档。由管理员复述变更记录、组长解释分差 | 已成功请求不重记，冲突整批回滚，后来的有效角色获胜，受保护版本、上月角色及签批内容不变。重复计分、历史误改、自动签批均为 0 |

额外核对已有次月撤销、本月保存相同角色、同月退出再入并恢复空事件集、取消最后一名应考人、原版撤权时授权标记即时变化。单独核验纯任务变更保留草稿并拒绝过期提交。每次记录匿名人员键、起止时间、任务集合、角色、版本、原扣与实扣、实际状态和失败原因。未实测的人工结果单列。关闭本次启动的前后端及专库进程，复查端口释放。恢复和发布风险见[数据模型第 5 节](data-model.md)。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-24 | 建立隔离启动、专库回归、计时和业务验收指南。 |
| 1.0.1 | 2026-12-24 | 补充测试业务时钟与真实调度的隔离入口、双计时、辅助人员、旧草稿及月末撤权验证。 |
| 1.0.2 | 2026-12-29 | 补充独立缓存前缀、历史回归、计时记录归档和跨年浏览器入口。 |
