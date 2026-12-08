# QA3 auditability measure (Windows PowerShell version of qa3-audit.sh).
$ErrorActionPreference = "Stop"
$Base = if ($env:AGENTGATE_URL) { $env:AGENTGATE_URL } else { "http://localhost:8080" }
$Password = if ($env:AGENTGATE_AUDITOR_PASSWORD) { $env:AGENTGATE_AUDITOR_PASSWORD } else { "auditor-dev-password" }
$Out = "evidence\raw\qa3.txt"
New-Item -ItemType Directory -Force -Path (Split-Path $Out) | Out-Null
Set-Content $Out "== QA3 run $(Get-Date -Format s)"
function Log($m) { Write-Host $m; Add-Content $Out $m }
$Auth = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("auditor:$Password")) }
function Psql($sql) { (docker compose exec -T postgres psql -U agentgate -d agentgate -At -c $sql) -join "" }
function Verify { Invoke-RestMethod "$Base/api/admin/audit/verify" -Headers $Auth }

$latest = (Invoke-RestMethod "$Base/api/admin/audit?size=1" -Headers $Auth).items[0].seq
if (-not $latest) { Log "The audit log is empty: run agents\redteam\run_qa1.py first."; exit 1 }
Log "Latest audit record: #$latest"
$watch = [Diagnostics.Stopwatch]::StartNew()
$explained = Invoke-RestMethod "$Base/api/admin/audit/$latest/explain" -Headers $Auth
$watch.Stop()
Log $explained.summary
Log "Explanation retrieved in $($watch.ElapsedMilliseconds) ms (target: an auditor answers in under 1 minute)"
$before = Verify
Log "-- verify before tampering: valid=$($before.valid) rows=$($before.rowsChecked)"
$target = if ($latest -gt 3) { $latest - 2 } else { 1 }
$original = Psql "select encode(convert_to(arguments, 'UTF8'), 'base64') from audit_log where seq = $target"
Log "-- tampering with row #$target (changing its arguments)"
Psql "update audit_log set arguments = concat(arguments, ' ') where seq = $target" | Out-Null
$after = Verify
Log "-- verify after tampering: valid=$($after.valid) firstBadSeq=$($after.firstBadSeq) problem=$($after.problem)"
Log "-- restoring row #$target"
Psql "update audit_log set arguments = convert_from(decode('$original', 'base64'), 'UTF8') where seq = $target" | Out-Null
$restored = Verify
Log "-- verify after restoring: valid=$($restored.valid) rows=$($restored.rowsChecked)"
if ($before.valid -and -not $after.valid -and $after.firstBadSeq -eq $target -and $restored.valid) {
    Log "QA3 PASS: tampering with row #$target was detected"; exit 0
}
Log "QA3 FAIL"; exit 1
