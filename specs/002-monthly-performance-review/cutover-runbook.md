# 旧绩效归档切换与同批恢复

## 适用边界

默认关闭。实际切换需要获批的启用月 M、授权执行人、停写窗口和已复核的核算规则。隔离演练使用虚构人员与独立端口，禁用真实 OA、通知、同步及外部任务。以下步骤仅是操作要求，运行凭证由执行者另记。

## 备份前核对

1. 按 [旧入口基线](legacy-baseline.md) 固定统计时刻、月份、身份和查询条件，分别保存管理员、受限人员、降权账号的两类旧成绩、清单、趋势、同比、下钻、导出和附件校验值。覆盖最早有记录月份、M 前月、M 和 M 后月。
2. 关闭工作区和所有写入进程，确认网关、队列、定时作业和同步入口无在途写入，阻断新请求，记录数据库实例、迁移版本和批次水位。业务库、文件、应用和配置必须对应同一静止时点。
3. 生成受控备份。使用目标环境已有的受支持备份工具保存整个数据库及恢复所需日志，备份私有文件、后端 JAR、前端 dist、启动与权限配置、运行依赖和版本信息。密钥保留在安全存储中，清单仅记录引用。deploy/publish-local.py 的 snapshot 仅包含 mysql-data 和 private-files，单独执行不能证明同批备份完整。
4. 在隔离环境校验各项 SHA-256、解包完整性、数据库恢复和附件可读性。核对人员数量、两维度业务键集合、调整笔数及成绩样例，保留备份批次与恢复记录。缺失任何必需材料或结果不符均停止切换。

## 首月核对和授权准备

维护人员在部署配置中指定已经确认的启用月，记录授权单号与归档批次。以下 SQL 仅用于已批准目标的单例配置或隔离演练，示例月份只适用于虚构数据，操作前应再次确认当前连接、备份及停写状态。正式切换前先通过角色管理或人员页预置并核准名单，预置可以在 M 确认后、正式停写前完成。

```sql
SELECT DATABASE(), id, state, activation_month, archive_batch, version FROM t_review_cutover;
SET @m = DATE('2026-12-01');
UPDATE t_review_cutover
SET activation_month=@m, version=version+1
WHERE id=1 AND state='DISABLED' AND activation_month IS NULL;
SELECT u.id,u.user_no,u.display_name,d.name,r.code,a.effective_month
FROM t_user u JOIN t_department d ON d.id=u.department_id
LEFT JOIN t_review_assignment a ON a.id=(
    SELECT id FROM t_review_assignment WHERE user_id=u.id AND effective_month<=@m
    ORDER BY effective_month DESC LIMIT 1
)
LEFT JOIN t_review_role r ON r.id=a.role_id
WHERE a.role_id IS NOT NULL OR (
    (u.employment_status='IN_SERVICE' OR u.departure_date>=@m)
    AND (u.hire_date IS NULL OR u.hire_date<=@m)
    AND u.department_id IN (SELECT department_id FROM t_review_role) AND u.is_system_admin=0
)
ORDER BY r.code IS NULL DESC,u.id;
```

按业务确认的月初名单复核全部行，特别核对曾撤销角色、调岗、离职及部门外已有分配者。研发部符合条件的在职人员若 code 为空，月表会待核并阻止冻结。不得给未分配人员默认套用岗位。首次正式核算前完成纠正并再查，正式启用后的月内分配不追溯。

## 专用命令

数据库单例启用月必须与参数一致，当前业务月不得早于 M。使用应用专用账号和独立迁移流程，事先完成 V28。配置独立文件目录、Redis、数据库连接和 JWT 密钥，禁止将密钥写入命令记录。仅经授权的离线运维人员可运行命令。命令校验审批引用和备份清单哈希，审批真实性、清单所列文件和恢复可用性仍由操作者核实。以下命令以隔离演练为例，执行时替换包路径及清单路径。

```powershell
$env:PRD_REVIEW_MONTH='2026-12'
$env:PRD_REVIEW_BATCH='demo_202612'
$env:PRD_REVIEW_APPROVAL='isolated_test'
$env:PRD_REVIEW_WRITES_PAUSED='YES'
$env:PRD_REVIEW_BACKUP_MANIFEST=(Resolve-Path .\backup\manifest.txt).Path
$env:PRD_REVIEW_BACKUP_SHA256=(Get-FileHash $env:PRD_REVIEW_BACKUP_MANIFEST -Algorithm SHA256).Hash.ToLowerInvariant()
$jar=(Resolve-Path .\app\prdmanage-backend.jar).Path
java.exe -jar $jar --review-cutover prepare
if ($LASTEXITCODE) { throw '准备失败' }
java.exe -jar $jar --review-cutover stage
if ($LASTEXITCODE) { throw '归档未完成' }
```

prepare 在事务内复制必要列、授权范围和附件摘要，进入 PREPARING 并停写旧调整。重复 prepare 会在同批重建未激活的归档，须先保留失败证据。stage 从最早相关来源月到 M 前月按月提交，已完成月份保留检查点，中断后重复 stage 继续。归档前不存在单据的更早月份仍可按原始规则查询空数据。查询每月两类结果及按可见范围分别存储的明细，核对样本及校验值，不得跨查看人汇总。

```sql
SELECT state,activation_month,archive_batch,check_summary FROM t_review_cutover WHERE id=1;
SELECT month,dimension,scope_key,COUNT(*) AS people,SUM(final_score) AS total_score
FROM t_review_legacy_result WHERE archive_batch='demo_202612'
GROUP BY month,dimension,scope_key ORDER BY month,dimension,scope_key;
SELECT month FROM t_review_legacy_fact
WHERE archive_batch='demo_202612' AND dimension='CHECKPOINT' ORDER BY month;
```

只有在上述复核、附件下载验证和同批恢复演练通过后，由授权人确认继续。执行前从已核验的清单和审批记录重新核对环境变量。禁止在未对账时设置确认标志。

```powershell
$env:PRD_REVIEW_RECONCILED='YES'
try {
    java.exe -jar $jar --review-cutover activate
    if ($LASTEXITCODE) { throw '激活失败，保持停写并检查状态' }
} finally {
    Remove-Item Env:PRD_REVIEW_RECONCILED -ErrorAction SilentlyContinue
}
```

activate 检查来源、授权、附件、月度检查点、分值及明细校验，再在同一事务切换状态。命令不启动对外监听，不能替代外部停写和入口复核。

## 隔离恢复演练

在专用停写库上用 MySQL 8 的 mysqldump 指定单库、--single-transaction、--no-tablespaces、--set-gtid-purged=OFF、--result-file，凭据使用安全配置。禁止使用 --databases 以免带出原库名。用独立新库和隔离配置恢复 SQL，使用 mysql 的 source 读取绝对路径，避免管道转换编码。将私有文件、旧应用和配置恢复到新目录，核对 SHA-256 清单及权限。隔离实例禁止指向任何现有实例的缓存、文件或现实 OA。分别记录恢复前后 flyway_schema_history 成功迁移集合、切换状态、调整及附件数量、样本成绩、任务来源键和下载摘要。

## 验收和恢复

- 归档阶段中断时不开放入口。核对批次和 M，按原批次继续，再核对来源增量和可见范围。任何对账失败均保留原方案，禁止手工写 ACTIVE 或删除历史表。
- 切换后重启应用但先限制访问。旧入口默认 M 前月，M 起拒绝旧分请求。核对原有两维度得分、历史调整、趋势与导出，检查调整、附件、评论均只读。普通工单和研发任务仍可办理。仅在隔离副本修改原工单和研发任务，复查旧成绩与明细不漂移，并核对降权不可越权读取。
- 失败时先停写并保全切换后的数据库、附件、日志、人员操作及新增来源证据，记录与备份水位间的差异。将同批数据库、文件、配置和旧应用恢复到全新隔离目标，验证版本、记录和文件一致后按获批的恢复方案处理增量，禁止直接混入新旧批次。只回滚应用或仅删除迁移表均无法恢复一致性。
- 核对恢复后的入口和权限样本，核实重放增量无重复、无丢失，再按授权恢复入口。保留故障批次和回退证据，清理已确认可丢弃的本次演练资源。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-12-22 | 建立月度绩效旧档案切换、停写和同批恢复操作要求。 |
