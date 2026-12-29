# 绩效调整清单隔离验证指南

供功能实施后验证。当前计划仅给出步骤与期望值。业务预期以[规格](spec.md)、[计分与发布契约](contracts/scoring.md)、[页面与接口契约](contracts/web.md)和[模型](data-model.md)为准。

## 1. 构建和专库回归

在独立工作副本根目录使用 PowerShell、JDK 21、Maven、Node 20.19.x 或 22.12 以上受支持版本、npm 和 Edge。预建两套独占的 MySQL 8.0.16 以上 8.0 实例和 Redis，均仅监听本机。核对进程、磁盘、账号授权、端口归属，确认应用端口空闲。避开工作区 13327、16327、18027、15127。测试进程禁止访问真实 OA。使用干净会话，排除外部 Spring 配置、JVM 参数、数据源覆盖。仅通过测试环境安全注入 PRD_DB_USER、PRD_DB_PASSWORD、PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD、PRD_REDIS_PASSWORD 和 PRD_JWT_SECRET，禁止写入仓库及证据。

```powershell
$ErrorActionPreference='Stop'
$repo=(Get-Location).Path
$pom=Join-Path $repo 'prdmanage-backend/pom.xml'
$front=Join-Path $repo 'prdmanage-frontend'
Get-NetTCPConnection -State Listen | Where-Object LocalPort -in 23327,26327,23437,26437,25137,28037
if ($env:PRD_JDBC_URL -or (Get-ChildItem Env:SPRING_* -ErrorAction SilentlyContinue)) { throw '检查外部配置' }
$mvn=if (Get-Command mvn.cmd -ErrorAction SilentlyContinue) {'mvn.cmd'} else {'C:\Tools\apache-maven-3.9.9\bin\mvn.cmd'}
$env:PRD_PERFORMANCE_IT=$null
$env:PRD_REVIEW_BENCHMARK=$null
$env:PRD_DB_HOST='127.0.0.1'
$env:PRD_REDIS_HOST='127.0.0.1'
$env:PRD_DB_PORT='23327'
$env:PRD_REDIS_PORT='26327'
$env:PRD_DB_NAME='prdmanage_performance_it'
$env:PRD_REDIS_PREFIX='adjust-it:'
$env:PRD_FILES_ROOT=Join-Path $repo '.local/adjust-it/files'
New-Item -ItemType Directory -Force -Path $env:PRD_FILES_ROOT | Out-Null
$env:PRD_OA_ALLOWED_URLS='http://127.0.0.1:28999/TuShu/getWorkflowInfo'
& $mvn -B -ntp -f $pom clean package
if ($LASTEXITCODE) { throw '后端构建失败' }
$jars=@(Get-ChildItem -LiteralPath "$repo/prdmanage-backend/target" -Filter 'prdmanage-backend-*.jar')
if ($jars.Count -ne 1) { throw '核对候选包' }
$jar=$jars[0].FullName
java.exe -jar $jar --migrate-only
if ($LASTEXITCODE) { throw '专库迁移失败' }
$env:PRD_MIGRATION_USER=$null
$env:PRD_MIGRATION_PASSWORD=$null
$env:PRD_PERFORMANCE_IT='true'
& $mvn -B -ntp -f $pom '-Dtest=*Review*Test,Performance*Test' test
if ($LASTEXITCODE) { throw '月度考核或旧绩效回归失败' }
$env:PRD_PERFORMANCE_IT=$null
```

专库迁移前为空库，迁移后仅含基线数据，不导入浏览器样本。检查 `prdmanage-backend/target/surefire-reports` 中的实际执行数和跳过原因。核对原调整、切换、冻结、有效任务、来源边界和月表计分测试。实施时新增的混合查询、个人核定、逐条事件、权限和并发测试须进入测试选择范围，缺失或跳过不能计通过。另在恢复的独立 V31 副本比较迁移前后已发布成绩、旧记录、签批和归档，重复执行迁移无新增变动。

若需复现既有 100 人、1 万任务的月表性能基线，在同样的独占测试库复核无其他业务数据后单独执行。新清单的混合分页和变更耗时另行采集。

```powershell
$env:PRD_PERFORMANCE_IT='true'
$env:PRD_REVIEW_BENCHMARK='true'
try {
  & $mvn -B -ntp -f $pom '-Dtest=ReviewBenchmarkIntegrationTest' test
  if ($LASTEXITCODE) { throw '月表规模基线验证失败' }
} finally {
  $env:PRD_REVIEW_BENCHMARK=$null
  $env:PRD_PERFORMANCE_IT=$null
}
```

在没有后端凭据的第二个终端从同一根目录构建前端。

```powershell
$front=Join-Path (Get-Location).Path 'prdmanage-frontend'
npm.cmd --prefix $front ci
if ($LASTEXITCODE) { throw '依赖安装失败' }
npm.cmd --prefix $front run build
if ($LASTEXITCODE) { throw '类型检查或打包失败' }
```

### 上海跨年与查询状态

T012 实施后单独运行此项，不在普通 Maven 回归或生产应用内切换时间。使用可丢弃的浏览器专库快照，按下节准备已启用月份、账号及代理，测试时停用常规测试后端，确认 28037 空闲。前端代理仍指向该端口。测试环境提供独立的 Playwright、Edge 及一次性登录凭据。仓库根目录执行，退出后再启动下一节的普通测试后端。

```powershell
$env:PRD_ADJUSTMENT_CLOCK_IT='true'
try {
  & $mvn -B -ntp -f $pom '-Dtest=ReviewAdjustmentClockTest' test
  if ($LASTEXITCODE) { throw '跨年联动失败' }
} finally {
  $env:PRD_ADJUSTMENT_CLOCK_IT=$null
}
```

- 仅在测试源码的 common 包内通过测试配置和优先 Bean 将可推进的 java.time.Clock 注入 BusinessClock。测试类以 PRD_ADJUSTMENT_CLOCK_IT 为开关，核实隔离库、回环地址、端口及身份后启动真实 Spring 服务，继承本节的测试配置，禁止修改主机时间、业务代码或增加校时接口。
- Java 测试启动 `specs/003-unify-performance-adjustments/e2e/adjustments-list.cjs`，使用标准输入输出握手并设置超时。服务端固定在 2026-12-31T15:59:59Z，浏览器登录进入清单，断言上次已核算 11 月也仍查 12 月，未核算时保持月份。脚本设置筛选并发出就绪信号。测试推进至 2026-12-31T16:00:01Z，通知同一浏览器会话重置。确认 context、查询请求和选中值都为 2027-01，员工及关键词清空，全部类型、第一页。测试结束停止子进程并关闭测试上下文。
- 按[空状态契约](contracts/web.md#空结果与访问边界)逐项核对月份、已授权缺角色、无可见扣分、无匹配及权限错误。无记录和全部被过滤两组对照的提示与总数应一致，不暴露隐藏对象。

## 2. 准备真实登录样本

1. 第一个终端切换到另一套空库与缓存，重新注入该实例的测试凭据。确认数据库服务端自身端口为 23437。不得改动样本的目标检查。
2. 迁移后按[月度考核隔离记录](../002-monthly-performance-review/e2e-evidence.md)在遇错即停的 MySQL 会话中，将一次性测试密码的 60 位 bcrypt 哈希赋给 `@demo_hash`。在同一会话执行[虚构样本 SQL](../002-monthly-performance-review/e2e/monthly-review.sql)。不运行旧浏览器脚本，它会提前签字和冻结。
3. 只在这套专库停写、备份并校验可恢复性。按[切换手册](../002-monthly-performance-review/cutover-runbook.md)准备真实备份清单。以下用仓库独立副本下的 `.local/adjust-demo/backup/manifest.txt` 举例。样本启用月为 2026-11。

```powershell
$env:PRD_DB_PORT='23437'
$env:PRD_REDIS_PORT='26437'
$env:PRD_DB_NAME='prdmanage_review_e2e7'
$env:PRD_REDIS_PREFIX='adjust-demo:'
$env:PRD_FILES_ROOT=Join-Path $repo '.local/adjust-demo/files'
New-Item -ItemType Directory -Force -Path $env:PRD_FILES_ROOT | Out-Null
java.exe -jar $jar --migrate-only
if ($LASTEXITCODE) { throw '浏览器专库迁移失败' }
$env:PRD_MIGRATION_USER=$null
$env:PRD_MIGRATION_PASSWORD=$null
```

完成导入、停写和备份后才执行以下两步。

```powershell
$env:PRD_REVIEW_MONTH='2026-11'
$env:PRD_REVIEW_BATCH='demo_202611'
$env:PRD_REVIEW_APPROVAL='isolated_test'
$env:PRD_REVIEW_WRITES_PAUSED='YES'
$env:PRD_REVIEW_BACKUP_MANIFEST=(Resolve-Path -LiteralPath "$repo/.local/adjust-demo/backup/manifest.txt").Path
$env:PRD_REVIEW_BACKUP_SHA256=(Get-FileHash -LiteralPath $env:PRD_REVIEW_BACKUP_MANIFEST -Algorithm SHA256).Hash.ToLowerInvariant()
java.exe -jar $jar --review-cutover prepare
if ($LASTEXITCODE) { throw '准备失败' }
java.exe -jar $jar --review-cutover stage
if ($LASTEXITCODE) { throw '暂存失败' }
```

按手册对账 10 月归档、两种维度和 11 月两人名单。仅在本专库核对一致后激活并启动。下述授权仅限本次测试进程。

```powershell
$env:PRD_REVIEW_RECONCILED='YES'
try {
  java.exe -jar $jar --review-cutover activate
  if ($LASTEXITCODE) { throw '激活失败' }
} finally {
  $env:PRD_REVIEW_RECONCILED=$null
}
$env:PRD_REVIEW_WRITES_PAUSED=$null
$env:PRD_BIND_ADDRESS='127.0.0.1'
$env:PRD_API_PORT='28037'
$env:PRD_CORS_ORIGINS='http://127.0.0.1:25137'
java.exe -jar $jar '--prdmanage.review.valid-tasks-from=2026-11' '--prdmanage.review.grants=991000:CALCULATE,991000:EVENT,991000:FREEZE,991000:APPROVAL,991001:SELF_CONFIRMATION'
```

第二个终端启动前端。用浏览器核对 `http://127.0.0.1:25137/actuator/health/readiness` 为 UP，再从 `/login` 登录。

```powershell
$env:PRD_API_URL='http://127.0.0.1:28037'
npm.cmd --prefix $front run dev -- --host 127.0.0.1 --port 25137 --strictPort
```

## 3. 从正常入口对账

以 e2eadmin 登录，在「月度考核」选择 2026-11，核对有效任务规则 2 后按月核算。先保留未签字基线。当前月无成绩时，在「绩效调整清单」应看到当月和核算提示，手动切至 2026-11。选 e2eself（验收甲），查技术支持。40 张有效单只显示 DEMO-01、DEMO-02 两笔扣分，原天数分别为 1、2。无其他调整时依次核对下表。

| 操作 | 本人实扣合计 | 单量奖 | 无逾期奖 | 技术支持 | 个人总分 |
| --- | --- | --- | --- | --- | --- |
| 初版 | 1.5 | 2 | 0 | 50.5 | 100.5 |
| DEMO-01 核定为 0 并填说明 | 1 | 2 | 0 | 51 | 101 |
| DEMO-02 也免扣 | 0 | 2 | 5 | 57 | 107 |
| DEMO-02 恢复规则 | 1 | 2 | 0 | 51 | 101 |
| DEMO-01 恢复规则 | 1.5 | 2 | 0 | 50.5 | 100.5 |

每次保存后直接打开月表依据对比版本、原扣、实扣、奖励、分项和总分。免扣行保留且显示 0。无须再次按月核算。以 e2eother 对照无关个人成绩。再给甲登记一次研发规范违规，改为两次后删除，分项应为 12、9、15，删除历史可追踪。选择 2026-10 确认原归档只读且不参与 11 月计分。

### 两入口兼容与逐项复核

在独立快照中执行以下场景，不影响 40 单复算。除专门验证源权限的场景外，提供所需模块查看权、可见人员与原单范围。

| 场景 | 预期 |
| --- | --- |
| 管理员、支持组长、研发组长、普通组员、仅有原 EVENT 和完整绩效范围的经办人 | 管理员可维护全部适用人员。支持组长只可维护支持组员，研发组长只可维护研发组员。两类组长在没有全局 EVENT 和全员范围时仍可在组内维护。后两种普通账号不能写 |
| 选择自己、同类其他组长、另一组成员、无原单权限的任务 | 组长不能维护。人员管理仅管理员对组长办理。前端禁用和直接调用结果一致。检查旧事件整组提交、删除、零次以及同号重试 |
| 授权变化 | 下月组长不提前生效。当前资格失效后，旧页保存与重试均拒绝。被考核人岗位按所选月份核对。不得附带授予核算、冻结、签批及额外查看权 |
| 规则 1 待升级月的平行副本 | 管理员在原月表保存事件可按配置升级至规则 2，原响应保持兼容。清单保存或组长触发升级返回 409。涉及已签批人员则整批不变。核对实际分差和事件净影响分别展示 |
| 修改后不再匹配、删除及新增 | 以新 inputId 或来源键核对自动项，新增凭 eventKey 打开，删除凭 changeId 复核原因和分差。不能使用上版编号。再次发布时旧请求冲突，权限撤销后不可读 |
| 同组两条删除、新旧客户端交替 | 新版逐键提交原因，漏填、重复、错键均拒绝。旧版缺失原因明示，原说明保留。每次核算和保存后每个未变键在候选版恰有一行，说明、版本及引用不丢失 |

## 4. 扩展矩阵与退出

基础样本仅覆盖两名组员和一个流程。实施时另建独立样本，补齐四岗位、同名人员、共享单、研发任务、五类 OA、历史规则和限制权限账号。按[计分样例](contracts/scoring.md)独立复算，记录脱敏证据。

| 验收项 | 操作及通过条件 |
| --- | --- |
| SC-001 | 从菜单、详情返回、未核算月及模拟上海跨年重置逐一核对月份。按 10/20/50/100 行翻页，同版全部类型与七个单类的键集、总数一致，无重复、遗漏或迟到覆盖。窄屏分页右对齐、长名称换行 |
| SC-002 | 对照每类节点、计划日、完成日及跨月边界，包含图书节点、同号不同流程、BSCM04 单一工单、多人和组长。缺日期、已取消、未分配和无扣分项不得误入。分项至 0 仍见原扣。预期匹配 100% |
| SC-003 | 共享单只改本人。验证原扣 2 核定 1 后原扣增至 3、降至 0.5、失去资格及次月重算。逐类增查改删且保留同组其他事件，交叉使用月表入口，验证零次互斥、组长限制、提案唯一和超范围拒绝。同一事实连算三次无重复 |
| SC-004 | 限权账号尝试直达列表、人员、详情、历史、原单及两个写入口。分别测试签字、批准、冻结、并发修改、过期版本、同号重试、同号异参、来源变化及提交前故障。不得泄露、误写或部分发布。已签甲不阻止独立处理乙 |
| SC-005 | T064 自动回归与 T075 真人计时分别记录。已知工号和单号，从查找到保存及核对共计时 10 次，至少 9 次在 60 秒内正确复述原扣与结果。另对 100 人万任务样本记录耗时、查询次数及执行计划，排查逐行查询 |

### 第十阶段的扩展样本

1. 使用 23437 的独立空库完成迁移，依次导入月考样本和 `e2e/adjustments.sql`。两次导入复用同一个临时 bcrypt 值。按上文停写、备份、暂存、核对和启用 2026-11。扩展样本启用前核实 7 条当月岗位分配，归档两种维度均完整。
2. 仅在 25137 代理到隔离后端 28037、确认 `PRD_DB_NAME=prdmanage_review_e2e7`、进程已注入临时样本凭据并具备 Playwright 后运行。先执行 `node specs/003-unify-performance-adjustments/e2e/adjustments-roles.cjs`，再设置 `PRD_ADJUSTMENT_HISTORY_IT=true` 运行 `node specs/003-unify-performance-adjustments/e2e/adjustments-write.cjs`。结束后清除该开关，扩展样本不复用为两人基础样本。
3. 核对两类受限组长及管理员的有效人数、同名组长共享单的跨页回执、双页更新后迟到响应、删除事项定位和拒绝重读后清空。最后一项的浏览器拒绝响应为模拟，另由 `ReviewAdjustmentHistoryContractTest` 以真实权限变化核对后端。此流程会写入虚构数据，不能用于真人计时或本地真实工作区。

### 经办人隔离计时

1. 测试负责人先确认 127.0.0.1 的 25137 仅转发到隔离后端，连接 `prdmanage_review_e2e7`。使用 2026-11 虚构样本，验收甲的两笔任务初始实扣均等于规则原扣。在进程内提供 PRD_DB_NAME、PRD_DEMO_CRED 和 Playwright，运行 `node specs/003-unify-performance-adjustments/e2e/adjustments-operator.cjs`。不使用真实工作区账号。
2. 经办人在 Edge「绩效调整计时」看清本轮单号和动作，点「开始本轮」。在清单按工号 e2eself 和单号 DEMO-01 或 DEMO-02 找到目标。可以在员工框选中验收甲、关键词填完整单号，再点「查询」。
3. 只执行该轮指定的操作。修改时最终扣分填 0，恢复时点「恢复规则值」，填写调整说明并确认。保存后读出「规则原扣」和「实际扣分」，关闭详情，回到计时页。未自动返回时按 Ctrl+Tab。
4. 填入刚才复述的两个数字，点「已复述，提交」。看到已提交轮数增加才完成一轮。直至显示已完成 10 轮再关闭窗口。保留每轮用时、目标、版本及复述正误，区分原始保存次数与完整操作次数。

### 发布后的只读复核

T076 使用获授权的本地浏览器登录 15127，从正常菜单打开「绩效调整清单」和「月度考核」。选择相同月份，核对两处月表版号、同一员工的计分依据与账号可用操作。不要在真实工作区提交调整、重算、签批或冻结。验收记录只需月份、版号与核对结果。

最后验证冻结及回退。备份恢复到第三个隔离实例核对版本、记录、分数、附件和授权。记录命令、版本、用例、失败与未执行项。停止本次启动的前后端和专属服务及子进程，复查端口释放，只清理本次获准且可丢弃的资源，保留脱敏证据与回退资料。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-23 | 建立隔离构建、真实登录、成绩复算与失败路径验证步骤。 |
| 1.0.1 | 2026-12-23 | 新增隔离业务时钟、双入口兼容、权限、保存定位及计时验收。 |
| 1.0.2 | 2026-12-23 | 补充隔离计时页操作、逐轮提交和发布后授权只读核对。 |
| 1.0.3 | 2026-12-23 | 补充第十阶段扩展样本、浏览器运行顺序与受限重读的验证边界。 |
