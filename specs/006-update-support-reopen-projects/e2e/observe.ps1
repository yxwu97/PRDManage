# 006 v1.0.0 2026-12-29. Read-only snapshots, one before and one after each scenario.
# TimingFile requires scenario,t0,t1,t2,valid. Use one monotonic nanosecond clock for
# successful batch completion, published revision/protected reason and visible page.
param([Parameter(Mandatory)][string]$Mysql, [string]$TimingFile,
      [ValidateSet('before','after')][string]$Stage='after')
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/../../004-automate-oa-performance/e2e/check-isolation.ps1" browser
function Read-SupportSnapshot([string]$Statement) {
    $previous = $env:MYSQL_PWD
    try {
        $env:MYSQL_PWD=$env:PRD_DB_PASSWORD
        & $Mysql --no-defaults --host=127.0.0.1 --port=23437 "--user=$env:PRD_DB_USER" --database=prdmanage_review_e2e7 -B -N -e $Statement
        if ($LASTEXITCODE) { throw 'Fixture read failed' }
    } finally { $env:MYSQL_PWD = $previous }
}
if ((Read-SupportSnapshot "SELECT CONCAT(DATABASE(),'/',@@port)") -ne 'prdmanage_review_e2e7/23437') { throw 'Wrong target' }
Read-SupportSnapshot @"
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;
SELECT '$Stage',UTC_TIMESTAMP(6);
SELECT s.workflow_type,COUNT(*),COUNT(src.support_id),COUNT(s.expected_completion_date)
  FROM t_presales_support s LEFT JOIN t_presales_oa_source src ON src.support_id=s.id
  GROUP BY s.workflow_type;
SELECT 'BSCM04', COUNT(*),COUNT(src.issue_id) FROM t_issue i LEFT JOIN t_issue_oa_source src ON src.issue_id=i.id;
SELECT s.workflow_type,LEFT(SHA2(src.danh,256),12),s.version,s.status,s.proposed_on,s.expected_completion_date,s.actual_completion_date
  FROM t_presales_support s JOIN t_presales_oa_source src ON src.support_id=s.id ORDER BY s.workflow_type,s.id;
SELECT 'BSCM04',LEFT(SHA2(src.danh,256),12),i.version,i.status FROM t_issue i JOIN t_issue_oa_source src ON src.issue_id=i.id ORDER BY i.id;
SELECT workflow_type,id,status,created_count,updated_count,failed_count,finished_at FROM t_presales_oa_sync_run
 UNION ALL SELECT 'BSCM04',id,status,created_count,updated_count,failed_count,finished_at FROM t_oa_sync_run;
SELECT month,revision,rule_version,version,state,cutoff_date FROM t_review_period ORDER BY month;
SELECT month,state,published_revision,last_success_at FROM t_review_refresh ORDER BY month;
COMMIT;
"@
if ($TimingFile) {
    $rows = @(Import-Csv -LiteralPath $TimingFile)
    if (($rows.scenario | Sort-Object) -join ',' -ne 'changed,clear,valid') { throw 'Expected valid, changed and clear scenarios' }
    foreach ($row in $rows) {
        $t0=[long]::Parse($row.t0)
        $t1=[long]::Parse($row.t1)
        $t2=[long]::Parse($row.t2)
        if ($t1 -lt $t0 -or $t2 -lt $t1 -or $t2-$t0 -gt 60000000000 -or $row.valid -ne 'true') { throw "Invalid observation $($row.scenario)" }
        [pscustomobject]@{Scenario=$row.scenario;BackendMs=($t1-$t0)/1e6;VisibleMs=($t2-$t0)/1e6}
    }
}
