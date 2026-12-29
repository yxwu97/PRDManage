# 技术支持五页签验收指南

所有命令从仓库根目录的 PowerShell 运行，先核对[契约](contracts/web.md)、[OA 映射](contracts/oa.md)及[恢复方案](data-model.md)。

## 1. 隔离环境

准备 JDK 21、Maven 3.9、Node.js 22.12+、独立 MySQL 8.0.16 以上的 8.0 实例和 Redis。按[部署说明](../../deploy/README.md)建立 utf8mb4 数据库、应用账号与独立迁移账号。示例端口 23327、26327 仅用于已确认归属的测试依赖，25127、28027 应空闲。不要复用用户调试库或真实 OA。

```powershell
Get-NetTCPConnection -State Listen | Where-Object LocalPort -in 23327,26327,25127,28027
$mvn = if (Get-Command mvn.cmd -ErrorAction SilentlyContinue) { 'mvn.cmd' } else { 'C:\Tools\apache-maven-3.9.9\bin\mvn.cmd' }
& $mvn -B -ntp -f prdmanage-backend/pom.xml clean package
if ($LASTEXITCODE) { throw '后端构建失败' }
npm.cmd --prefix prdmanage-frontend ci
if ($LASTEXITCODE) { throw '前端依赖安装失败' }
npm.cmd --prefix prdmanage-frontend run build
if ($LASTEXITCODE) { throw '前端构建失败' }
```

在独立工作副本执行，避免覆盖运行中的 target 或 node_modules。按本机 Maven 配置解析依赖。检查测试报告，跳过集成测试不能算通过。

## 2. 建库与专项测试

在当前进程安全注入 PRD_DB_USER、PRD_DB_PASSWORD、PRD_MIGRATION_USER、PRD_MIGRATION_PASSWORD、PRD_REDIS_PASSWORD（如启用）、PRD_JWT_SECRET。核对无外部连接覆盖，两个专项库及手工验收库均须为专用空库。凭据不写入仓库。

```powershell
if ($env:PRD_JDBC_URL) { throw '请先核实并解除 JDBC 地址覆盖' }
$env:PRD_DB_HOST = '127.0.0.1'
$env:PRD_DB_PORT = '23327'
$env:PRD_REDIS_HOST = '127.0.0.1'
$env:PRD_REDIS_PORT = '26327'
$env:PRD_REDIS_PREFIX = 'support-tabs-it:'
$env:PRD_FILES_ROOT = Join-Path $PWD '.local/support-tabs-it/files'
$jar = @(Get-ChildItem prdmanage-backend/target/prdmanage-backend-*.jar)
if ($jar.Count -ne 1) { throw '需唯一的验收 JAR' }
foreach ($schema in 'prdmanage_presales_it','prdmanage_oa_it','prdmanage_tabs_it') {
  $env:PRD_DB_NAME = $schema
  java -jar $jar[0].FullName --migrate-only
  if ($LASTEXITCODE) { throw "迁移失败 $schema" }
}
$env:PRD_DB_NAME = 'prdmanage_presales_it'
$env:PRD_PRESALES_IT = 'true'
& $mvn -B -ntp -f prdmanage-backend/pom.xml '-Dtest=PresalesOaSyncIntegrationTest,SupportScopeIntegrationTest,PresalesFilterTest' test
if ($LASTEXITCODE) { throw '支持同步测试失败' }
$env:PRD_PRESALES_IT = $null
$env:PRD_DB_NAME = 'prdmanage_oa_it'
$env:PRD_OA_SYNC_IT = 'true'
& $mvn -B -ntp -f prdmanage-backend/pom.xml '-Dtest=OaSyncRunIntegrationTest' test
if ($LASTEXITCODE) { throw '工单同步测试失败' }
$env:PRD_OA_SYNC_IT = $null
$env:PRD_DB_NAME = 'prdmanage_tabs_it'
```

检查两组报告实际执行数大于零、无失败。另用脱敏 V22 副本重复增量迁移与回退演练，核对来源、历史及统计快照。不要在副本上重设管理员。

## 3. 从正常入口启动

仅首次在新建手工验收库交互设置管理员。配置 PRD_OA_ALLOWED_URLS 为隔离模拟服务的确切地址，按契约提供分类型样本。后端启动后另开终端执行前端命令。

```powershell
$env:PRD_API_PORT = '28027'
java -jar $jar[0].FullName --bootstrap-admin
if ($LASTEXITCODE) { throw '首次设密失败' }
java -jar $jar[0].FullName
```

```powershell
Invoke-RestMethod http://127.0.0.1:28027/actuator/health/readiness
$env:PRD_API_URL = 'http://127.0.0.1:28027'
npm.cmd --prefix prdmanage-frontend run dev -- --port 25127 --strictPort
```

就绪为 UP 后访问 http://127.0.0.1:25127/ 。准备管理员、可编辑和导出者、只读者、可进技术支持但无工单查看权者、无入口权限者。模拟来源返回 code 字符串 0 和 data 数组，每类至少两单，混入跨类同号、同类多行、重复回放及指定日前、当日、次日样本。另准备一条手工售前、一条普通工单和足够翻两页的数据。

## 4. 逐项验收

| 编号 | 操作 | 可观察结果 |
| --- | --- | --- |
| SC-001 | 从菜单进入并依次点五项，再访问旧售前链接 | 菜单原位更名，默认工作任务，顺序正确，每类至多再点一次；旧链接命中售前 |
| SC-002 | 分类型运行、重复同步、并发启动两类并停止其中一类；取数边界用模拟服务核对请求和结果 | 五类零串单，重复零新增；仅严格晚于指定日入增量，施工用申请日；停止不影响另一类 |
| SC-003 | 按同一账号和日期比较改造前后售前、绩效、驾驶舱、项目、工作台、下钻及导出 | 数量和编号集合一致，手工及 OA 单的历史、附件和返回条件完整 |
| SC-004 | 四类分别新建、分派、解决、退回、再解决、关闭；操作批量及导出；只读者直接提交写请求，混入其他类型 id | 状态与历史一致，必填错误可见；拒绝越权，混入项不产生写入，合规跳过数可核对，导出覆盖所有符合条件页 |
| SC-005 | 各页设不同条件翻页，勾选后切换两轮，模拟延迟、空集、单类失败和重试；窄窗口查看长名称 | 条件和页码恢复，勾选清零，旧响应不覆盖新页，空与失败可区分，其他四页正常，列宽和分页符合规范 |
| SC-006 | 在工单与运维两处打开同一来源单，交替编辑，再用旧版本提交。对照普通手工工单及无工单权限账号 | 同 id、版本递增、每次仅一条历史，旧提交被拒，副本和越界改动均为零；无权者看不到记录及数量 |

记录提交、版本、角色、条件、样本编号、计数、失败响应标识及脱敏截图。结束后用 Ctrl+C 停止本次前后端，核对 25127 和 28027 已释放，清理本次明确可丢弃的测试资源，保留必要的恢复证据。

## Windows 复核

触发器专项需要隔离库建触发器权限，复验后还原临时参数。无 StackPilot 时用 Python 3 执行 deploy/publish-local.py --build-only，再备份本机库、校验包摘要、停止本项目旧服务、执行 application.jar --migrate-only，启动新服务并复验版本和就绪。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立隔离准备、端到端验收和恢复检查步骤。 |
| 1.0.1 | 2026-12-22 | 补充专项测试入口及本机发布差异。 |
