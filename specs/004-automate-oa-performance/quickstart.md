# 隔离验收指南

**版本** 1.0.5　**日期** 2026-12-24　[实施计划](plan.md) · [验收指标](spec.md)

适用 1.28.4 和 V35。所有验收写入使用隔离样本，禁止用工作区账号、真实 OA 或生产数据跑测试。

## 1. 构建与专库准备

在独立工作副本根目录开启干净的 PowerShell，使用 JDK 21、Maven 3.9.9、Node 22.12 以上受支持版本、npm、Edge 和 Playwright。预建下列独占本机 MySQL 8.0.16 以上的 8.0 实例和 Redis，确认数据可丢弃、账号仅能访问对应测试库。用外部测试配置分别注入 PRD_DB_USER、PRD_DB_PASSWORD、PRD_REDIS_PASSWORD、PRD_JWT_SECRET，迁移前另注入 PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD。检查 JVM、Spring、代理及外部配置，禁止出站访问真实 OA。不要在脚本和报告中填写密钥。

| 用途 | 库名 | MySQL / Redis |
| --- | --- | --- |
| 月考和调整 | prdmanage_performance_it | 23327 / 26327 |
| 工单和计划 | prdmanage_oa_it | 23657 / 26657 |
| 其余四类 OA | prdmanage_presales_it | 23767 / 26767 |
| 正常入口 | prdmanage_review_e2e7 | 23437 / 26437 |

```powershell
$ErrorActionPreference='Stop'
$repo=(Get-Location).Path
$pom=(Resolve-Path -LiteralPath "$repo/prdmanage-backend/pom.xml").Path
$front=(Resolve-Path -LiteralPath "$repo/prdmanage-frontend").Path
$mvn=if (Get-Command mvn.cmd -ErrorAction SilentlyContinue) {'mvn.cmd'} else {'C:/Tools/apache-maven-3.9.9/bin/mvn.cmd'}
if ($env:PRD_JDBC_URL -or (Get-ChildItem Env:SPRING_* -ErrorAction SilentlyContinue)) { throw '检查数据源覆盖' }
if (Get-ChildItem Env:PRD_* | Where-Object { $_.Name -match '_IT$|_BENCHMARK$' }) { throw '先清除其他测试开关' }
Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in 23327,26327,23657,26657,23767,26767,23437,26437,28037,25137,28999 } | Select-Object LocalAddress,LocalPort,OwningProcess
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_OA_ALLOWED_URLS='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
$env:PRD_OA_SCHEDULER_ENABLED='false'
$env:PRD_REVIEW_REFRESH_ENABLED='false'
function Set-PrdIsolatedSuite([ValidateSet('performance','oa','presales')]$suite) {
  $ports=@{performance=23327;oa=23657;presales=23767}
  $env:PRD_DB_NAME="prdmanage_$($suite)_it"
  $env:PRD_DB_PORT=[string]$ports[$suite]
  $env:PRD_REDIS_PORT=[string]($ports[$suite]+3000)
  $env:PRD_REDIS_PREFIX="plan004-$($suite):"
  $env:PRD_FILES_ROOT=Join-Path $repo ".local/plan004/$suite/files"
  New-Item -ItemType Directory -Path $env:PRD_FILES_ROOT -Force | Out-Null
}
Set-PrdIsolatedSuite performance
```

核对端口和进程后执行。构建与前端命令不需要迁移凭据。前端另开无凭据终端时重新设置 $front。

```powershell
& $mvn -B -ntp -f $pom clean package
if ($LASTEXITCODE) { throw '后端构建失败' }
$jars=@(Get-ChildItem -LiteralPath "$repo/prdmanage-backend/target" -Filter 'prdmanage-backend-*.jar')
if ($jars.Count -ne 1) { throw '核对候选包' }
$jar=$jars[0].FullName
npm.cmd --prefix $front ci
if ($LASTEXITCODE) { throw '安装失败' }
npm.cmd --prefix $front run build
if ($LASTEXITCODE) { throw '前端构建失败' }
```

每个专库依次选择一行执行，先切换对应的测试凭据。首轮空库迁移，另在隔离副本上从 V32 升级并再执行一次。按[数据模型](data-model.md)核对 Flyway 校验和、初始关闭、计划行唯一、历史快照及事件不变。启动迁移与切换工具不得产生任何自动轮次或成绩。

```powershell
Set-PrdIsolatedSuite performance
# 第二轮改用 Set-PrdIsolatedSuite oa，第三轮改用 Set-PrdIsolatedSuite presales
try {
  java.exe -jar $jar --migrate-only
  if ($LASTEXITCODE) { throw '迁移失败' }
} finally {
  $env:PRD_MIGRATION_USER=$null
  $env:PRD_MIGRATION_PASSWORD=$null
}
try {
  switch ($env:PRD_DB_NAME) {
    'prdmanage_performance_it' {
      $env:PRD_PERFORMANCE_IT='true'
      & $mvn -B -ntp -f $pom '-Dtest=*Review*Test,Performance*Test,PostOnlyContractTest' test
    }
    'prdmanage_oa_it' {
      $env:PRD_OA_SYNC_IT='true'
      & $mvn -B -ntp -f $pom '-Dtest=OaSyncRunIntegrationTest,OaScheduleIntegrationTest' test
    }
    'prdmanage_presales_it' {
      $env:PRD_PRESALES_IT='true'
      & $mvn -B -ntp -f $pom '-Dtest=PresalesOaSyncIntegrationTest' test
    }
    default { throw '专库不匹配' }
  }
  if ($LASTEXITCODE) { throw '集成测试失败' }
} finally {
  $env:PRD_PERFORMANCE_IT=$null
  $env:PRD_OA_SYNC_IT=$null
  $env:PRD_PRESALES_IT=$null
}
```

核对每轮 Surefire 结果，分别留存。PostOnlyContractTest、OaScheduleIntegrationTest、ReviewRefreshIntegrationTest 必须实际执行。专用时钟用例按[既有隔离验证指南](../003-unify-performance-adjustments/quickstart.md)第 1 节单独打开 PRD_ADJUSTMENT_CLOCK_IT。只在测试源码中通过 BusinessClock 推进上海时点，调度用例在测试上下文显式打开对应开关。不得修改主机时间或开放校时接口。

## 2. 正常入口和样本

1. 按上述既有指南第 2 节准备独立浏览器库，沿用 002 的 monthly-review.sql 和 003 的 adjustments.sql 及同一个临时测试密码散列。先在两项后台开关关闭时迁移、备份，核实清单及七项岗位分配，按 prepare、stage、activate 顺序启用隔离样本的 2026-11。切换失败先停下排查。仅复用样本和启动配置，历史脚本的请求方式和授权断言按本期契约更新。
2. 补充专用合成样本，当前月月初共 169 人，覆盖四岗、未分岗、同岗多组长、跨月变岗、仅新增及仅编辑。两组长无调整菜单、绩效范围仅本人且无原单权。导入至少 170 条有效技术支持明细和固定研发任务、人工事项，另备无任务、缺日期、签字、批准、冻结和归档副本。按各月独立准备，避免先签后阻断其余场景。预先独立列出原扣、实扣、组内去重及每项应得分。
3. 使用现有 OA 测试的回环模拟服务扩展五类响应，浏览器用例固定端口 28999，记录调用时间、流程类型和日期。核实 28037、25137 空闲，沿用第 2 节准备好的后端环境和候选包。仅浏览器测试服务打开两个后台开关。

```powershell
if ($env:PRD_DB_NAME -ne 'prdmanage_review_e2e7' -or $env:PRD_DB_PORT -ne '23437' -or $env:PRD_REDIS_PORT -ne '26437') { throw '检查浏览器专库' }
$env:PRD_BIND_ADDRESS='127.0.0.1'
$env:PRD_API_PORT='28037'
$env:PRD_CORS_ORIGINS='http://127.0.0.1:25137'
$env:PRD_OA_SCHEDULER_ENABLED='true'
$env:PRD_REVIEW_REFRESH_ENABLED='true'
java.exe -jar $jar '--prdmanage.review.valid-tasks-from=2026-11' '--prdmanage.review.grants=991000:CALCULATE,991000:EVENT,991000:FREEZE,991000:RATING,991000:FEEDBACK,991000:APPROVAL,991001:SELF_CONFIRMATION'
```

在独立无凭据的前端终端执行以下命令，从 http://127.0.0.1:25137 登录。正常入口的月界演练使用测试启动器复用上述隔离配置和受控时钟，日常计时使用真实经过时间。

隔离验收专用的四项授权同时适用于上述浏览器命令和 ReviewAdjustmentClockTest 的测试属性。测试启动器会单独覆盖 grants，与 T019 保持一致。时钟测试前停止占用 28037 的测试 JAR，沿用浏览器专库 23437 / 26437 和独立测试凭据，不在工作区或生产环境增配权限。

| 办理项 | 有权样本 | 权限 | 对照 |
| --- | --- | --- | --- |
| 评定 | 991000 | RATING | 可看该员工但无此项权的用户 |
| 反馈 | 991000 | FEEDBACK | 可看该员工但无此项权的用户 |
| 本人确认 | 991001 本人 | SELF_CONFIRMATION | 非本人或无此项权的用户 |
| 批准 | 991000 | APPROVAL | 可看该员工但无此项权的用户 |

预先核对四项服务端授权和目标人员范围，分别准备可办理的 READY 副本及满足批准前置条件的已确认副本。跨年前后用同类样本、有效当前版本和各自新请求号分别测试。12 月内四个有权请求均须命中 409 REVIEW_MONTH_OPEN，403 或其他 409 不作通过。次年 1 月对 12 月逐项正常办理并刷新核对，另测对 1 月仍禁办。无权对照两侧均拒绝，验证实际未写入。所有签批只在隔离副本执行。

```powershell
$front=(Resolve-Path -LiteralPath './prdmanage-frontend').Path
$env:PRD_API_URL='http://127.0.0.1:28037'
npm.cmd --prefix $front run dev -- --host 127.0.0.1 --port 25137 --strictPort
```

## 3. 逐项验收

- **导出分流** 对[七类交叉资源](contracts/post-migration.md#编号更新与导出分流)逐一断言实际处理方法、操作权限、响应类型、业务记录数和审计。分别验证数字编号编辑、通用导出、交叉拒绝和旧 PUT 拒绝。导出不能进入编号转换错误或写入业务数据。
- **五类最近成功时间** 先查无历史，再顺序注入手动成功、定时成功空批、部分失败、失败和跳过。按流程核对 lastSuccessAt，重看旧轮次时分清本轮结束与查询时最近成功。同号跨表不影响结果。
- **重叠更新** SC-002 的两次研发更正中，一次正常执行，一次用测试同步点让旧轮已读输入但尚未锁定最终来源，提交新的研发日期后放行。用单调计时记录更正提交、旧轮退出、追赶启动、正式版发布及页面可见时点。追赶不等下一周期，不因重试重置计时，十次各自不超过 60 秒，不以平均值判定。
- **失败合并** 连续两次同因失败检查计数 1→2 及最近失败时间，重复结算和迟到回调不改变记录。原因切换、成功无变化后再失败、受阻后再失败分别新开段。核对恢复后原发布版完整，成功或受阻计数为 0。
- **无改分撤权** 固定成绩版号，同时打开清单和详情，延迟一条旧响应。依次在独立副本测试只撤调整权但保留月表查看、完全失权、缩小目标范围及切到后台后失权。复核下一次可见页检查或恢复前台时清除旧范围，随后放行旧响应，验证无数据回显、无重放。用原账号直接提交仍由服务端重新判断。

| 指标 | 操作 | 通过条件 |
| --- | --- | --- |
| SC-006 | 按[更新契约](contracts/post-migration.md)展开全部路径和共享资源，每项测试正常更新、拒绝或校验失败、有权且参数有效的旧 PUT。比较仅新增和仅编辑账号，覆盖静态路径、过期及重复写。另在拦截 PUT 的测试代理后修改密码、保存 OA 和月表 | 浏览器及维护脚本发 PUT 为 0。直达应用的旧 PUT 全部被拒，逐次对比数据、版本和业务副作用，写入为 0。无误新增，密码会话处理符合原规则，超时不重发 |
| SC-001 | 从[每日计划](contracts/oa-schedule.md)设置五个不同日期，分别放入前一天、当天、后一天样本，连续两个业务日到点。另测关闭、改时、单类失败、无数据、手工撞期、撤权、重启和跨午夜 | 每日在指定分钟发起一次，15 条日期判断全对，只有后一天符合。配置日期未改，重取无重复，人工处理保留，单项异常可定位且其余照常 |
| SC-002 | 两个入口分别作为首次入口，另测同步入库、研发更正、人工变更、跨日。五类各两次，分别记录起点、发布、页面可见时间。首次从打开页面计，其余从数据可用或跨日计 | 10 次每次 ≤60 秒见最新结果或明确待核原因，不能用计算中或旧版充数。无手工核算、重复采集和无变更增版。另测中途失败、并发保存、恢复、旧弹窗和跨页签，不能混版或部分写入 |
| SC-003 | 按[月考契约](contracts/reviews.md)比对四岗各一人及未分配一人。增改删组员人员管理后重算。上海 2026-12-31 23:59:59 和次年 00:00 分别从页面和接口办理四项，核对有权和无权路径 | 分项、总分和依据与独立复算相符。组员与组长分差均 0。组长本人规则仍为 5 分每次扣 2 最低 0。当月全部拒绝，次月按原顺序办理。受保护成绩无覆盖，无自动签批和冻结 |
| SC-004 | 管理员和两类组长分别查改两种扣分、增删改查五种事项。加测恢复、本人、同类组长、跨组、历史、搜索总数、导出、原单、附件、旧月表、撤权及伪造目标 | 3 × (2 × 2 + 5 × 4) = 72 项符合矩阵。最小权限组长可核对必要依据，无权原单不可读，越权披露、误写均为 0。删除保留原因及前后值 |
| SC-005 | 一名配置员独立判读五类结果，两类组长各自更正一次扣分并完成一次人工事项增改删 | 三人均无需代操作，原筛选下能复核人员、依据和分差。单独登记真人结果，未参加则标未验 |

## 4. 入口复验

- 在浏览器专库注入隔离样本登录凭据 PRD_DEMO_CRED，设置 Playwright 模块路径和 25137 到 28037 的独立代理。以激活后的 002、003 空白演示库为恢复点。先校验样本，依次应用 e2e/adjustment-scope.sql、运行 node e2e/adjustment-scope.cjs、node e2e/adjustment-ui.cjs、node e2e/layout.cjs。命令相对本功能目录。
- 在独立副本运行 node e2e/post-only.cjs，脚本只允许回环测试代理，校验密码变更、旧会话失效、恢复、保存 OA 与月表事件。切换前同步通知所有外部调用方保留原 URL、参数、版本和请求号并将更新方法改为 POST。禁止在失败时自动重试。旧页面先刷新。PATCH 和 DELETE 保持原约定。
- 月界计时每轮从空白演示库单独加载 e2e/live-review.sql。停止 28037 的常规测试服务，保留 Vite，设置 PRD_LIVE_CLOCK_IT=true，PRD_LIVE_FIRST 分别为 reviews 和 adjustments。单独执行 Maven -Dtest=ReviewLiveClockTest test，必要时指定 -Dlive.test.root 指向仓库根目录。测试专用时钟和会话配置不得用于业务服务器。
- OA 连续两日另开 23857 / 26857 的 prdmanage_oa_it 和独立回环代理，用 PRD_OA_CLOCK_IT=true、PRD_API_URL=http://127.0.0.1:28057 执行 OaScheduleBrowserTest。具体验收结果及未覆盖项见各专项记录。

## 5. 交付和回退演练

- 留存构建标识、版本、校验和、测试计数、脱敏请求矩阵、五类执行记录、10 次耗时、72 项权限结果、对账差异、真人验收与未完成项。排除口令、令牌、业务正文和个人资料。
- 实施完成后更新前后端版本、锁文件、更新简要和项目设计文档。按项目流程在获准工作区执行 `python3 deploy/publish-local.py`，验证实际重启、版本、发布时间和三个页面。前后端及维护调用方同窗切换，旧页面刷新后再提交。保留 current 与最近一个历史版本。本轮不发布到 126。
- 隔离演练先暂停写入、禁用两项后台任务并等待在途结束，备份数据库、文件、配置和前后端版本，验证恢复。失败时先封写并核对升级后增量。无新增写入时可恢复成套备份并验证历史成绩和原入口。有新增记录时保全增量并先对账，优先修复后前进，不直接用旧版解释组员登记或覆盖新成绩。核实重启不会重放当日轮次。
- 结束后关闭本次测试应用、代理、模拟服务及子进程，核实测试端口释放。仅清理归属确认且可丢弃的隔离资源，保留证据与回退备份。

## 6. 1.28.2 补充验证

- 空库执行 35 项迁移，V34 专库增量执行 V35。用原隔离环境运行 ReviewAdjustmentScopeContractTest、ReviewRefreshIntegrationTest，核对 8 项授权和 9 项核算。重复恢复仅保留一次中断记录。
- 在下次 Maven clean 前构建前端，使用 Playwright 和 Edge 执行 `node e2e/adjustment-disclosure.cjs --contract`。使用后端 target 下 review-access-fixture.json 的合成标记，核对新增任务时保留草稿、同时撤权、档案失权、页面恢复、两版到达顺序与跨月。无参数模式仅用于独立检查页面行为。
- 执行 `node e2e/http-result.cjs`，再在正常入口专库执行 post-only.cjs。核对断网、网关返回空内容或 HTML、损坏的成功响应、明确拒绝，每次提交只发送一次。入口脚本不允许指向工作区。

## 7. 1.28.3 补充验证

沿用 V35 和第 6 节的专库命令，重新生成 7 个合成标记，先运行带 --contract 的浏览器检查，再清理 Maven target。第 5 版既有项目保留权限，第 6 版仅撤销新增项目的参与关系。核对两处页面都清空对应内容，并拒收迟到的依据。检查同版、仅月表版号变化、轮询领先或落后和跨月。历史档案从清单和直接链接各打开一次，持续等待一次轮询，另验后台切回、关联业务隐藏、个人抽屉关闭和延迟请求。HTTP 用例覆盖 408、504 的 JSON 响应，表单核对每次提交只发送一次。

## 8. 1.28.4 补充验证

- 运行 `node e2e/session-entry.cjs` 验证跨会话旧响应失效。执行第 6 节的授权标记回放，观察工作区、月考职责变化和历史抽屉清理。第 76 版依次显示 12:00:00 成功、12:00:08 失败、运行中、签批保护及 12:01:00 恢复，迟到响应不能倒退。
- 运行 `node e2e/http-result.cjs`，专库运行 post-only.cjs，覆盖简单 JSON 的 502、503 及明确业务拒绝。
- OA 专用空库开启 PRD_OA_CLOCK_IT，设置 PRD_OA_E2E_DIR 为本目录下 e2e 的绝对路径，按 [OA 验收](oa-acceptance.md) 指定回环端口。OaScheduleBrowserTest 自行启用后台线程，账号保存后退出，模拟日从上海明天与末次轮次次日中取较晚者，禁用后再推进一天。单独执行 OaScheduleIntegrationTest 保留手动重复领取等回归。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 建立隔离验证流程，覆盖迁移、旧方法拒绝、定时同步、当月刷新、权限和回退。 |
| 1.0.1 | 2026-12-23 | 补充跨年隔离授权和反例、交叉路由、撤权、批次时点、重叠计时及失败合并检查。 |
| 1.0.2 | 2026-12-24 | 同步 V34 实际脚本、双入口计时、独立测试环境和外部 POST 切换步骤。 |
| 1.0.3 | 2026-12-24 | 补充 V35、授权标记回放与提交异常检查。 |
| 1.0.4 | 2026-12-24 | 增加按展示版复核、独立历史详情和网关超时的复验步骤。 |
| 1.0.5 | 2026-12-24 | 增加同月职责、历史抽屉、同版状态、网关和真实调度复核。 |
