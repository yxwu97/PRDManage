param([Parameter(Mandatory)][ValidateSet('performance','oa','presales','browser')][string]$Suite)
$ErrorActionPreference='Stop'
$expected=@{performance=@('prdmanage_performance_it',23327);oa=@('prdmanage_oa_it',23657);presales=@('prdmanage_presales_it',23767);browser=@('prdmanage_review_e2e7',23437)}
$name,$port=$expected[$Suite]
if ($env:PRD_DB_HOST -ne '127.0.0.1' -or $env:PRD_REDIS_HOST -ne '127.0.0.1' -or $env:PRD_DB_NAME -cne $name -or $env:PRD_DB_PORT -ne "$port" -or $env:PRD_REDIS_PORT -ne "$($port+3000)") { throw 'Unexpected database or Redis endpoint' }
if ($env:PRD_JDBC_URL -or (Get-ChildItem Env:SPRING_* -ErrorAction SilentlyContinue) -or $env:JAVA_TOOL_OPTIONS -or $env:JDK_JAVA_OPTIONS -or $env:_JAVA_OPTIONS) { throw 'External configuration override' }
if ($env:PRD_OA_ALLOWED_URLS -cne 'http://127.0.0.1:28999/TuShu/getWorkflowInfo') {throw 'Non-fixture OA'}
$base=[io.path]::GetFullPath((Join-Path $PSScriptRoot '../../../.local/plan004/'))
if (!$env:PRD_FILES_ROOT -or ![io.path]::GetFullPath($env:PRD_FILES_ROOT).StartsWith($base,[StringComparison]::OrdinalIgnoreCase)) {throw 'Unexpected file root'}
Get-ChildItem Env:PRD_* | Where-Object {$_.Name -match '_IT$|_BENCHMARK$'} | ForEach-Object {[Environment]::SetEnvironmentVariable($_.Name,$null,'Process')}
Write-Output "Isolated $Suite endpoints verified"
