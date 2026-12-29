# 005 v1.0.0 2026-12-24. Only read the synthetic browser schema and the test runner's monotonic timings.
param([Parameter(Mandatory)][string]$Mysql, [string]$TimingFile, [switch]$BeforeUpgrade)
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/../../004-automate-oa-performance/e2e/check-isolation.ps1" browser
function Read-RoleFixture([string]$Statement) {
    try {
        $env:MYSQL_PWD=$env:PRD_DB_PASSWORD
        & $Mysql --no-defaults --host=127.0.0.1 --port=23437 "--user=$env:PRD_DB_USER" --database=prdmanage_review_e2e7 -B -N -e $Statement
        if ($LASTEXITCODE) { throw 'Fixture read failed' }
    } finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }
}
if ((Read-RoleFixture "SELECT CONCAT(DATABASE(),'/',@@port)") -ne 'prdmanage_review_e2e7/23437') { throw 'Wrong target' }
$progress = if ($BeforeUpgrade) { '0,0' } else { 'role_seq,applied_role_seq' }
Read-RoleFixture "SELECT month,state,published_revision,last_success_at,$progress FROM t_review_refresh ORDER BY month"
Read-RoleFixture "SELECT month,revision,user_id,role_id FROM t_review_sheet WHERE user_id IN (991001,991002,993001,993002,993005,993006,994161) ORDER BY month,revision,user_id"
Read-RoleFixture "SELECT danh,owner_ids FROM t_review_oa_fact WHERE run_id=994201 AND source_id IN(995001,995002)"
if ($TimingFile) {
    $rows = @(Import-Csv -LiteralPath $TimingFile)
    if ($rows.Count -ne 16 -or @($rows | Group-Object scenario).Count -ne 8) { throw 'Expected 8 pairs' }
    foreach ($group in ($rows | Group-Object scenario)) {
        if (($group.Group.mode | Sort-Object) -join ',' -ne 'closed,open') { throw 'Missing open or closed observation' }
    }
    foreach ($row in $rows) {
        $t0=[long]::Parse($row.t0)
        $t1=[long]::Parse($row.t1)
        $t2=[long]::Parse($row.t2)
        if ($t1 -lt $t0 -or $t2 -lt $t1 -or $t2-$t0 -gt 60000000000 -or $row.valid -ne 'true') { throw "Invalid observation $($row.scenario)" }
        [pscustomobject]@{Scenario=$row.scenario;Mode=$row.mode;BackendMs=($t1-$t0)/1e6;VisibleMs=($t2-$t0)/1e6}
    }
}
