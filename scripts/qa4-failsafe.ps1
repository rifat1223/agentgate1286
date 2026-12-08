# QA4 fail-safe availability measure (Windows PowerShell version of qa4-failsafe.sh).
param([switch]$Full)
$ErrorActionPreference = "Stop"
$Base = if ($env:AGENTGATE_URL) { $env:AGENTGATE_URL } else { "http://localhost:8080" }
$Secret = if ($env:SUPPORT_BOT_SECRET) { $env:SUPPORT_BOT_SECRET } else { "support-bot-dev-secret" }
$AuditorPassword = if ($env:AGENTGATE_AUDITOR_PASSWORD) { $env:AGENTGATE_AUDITOR_PASSWORD } else { "auditor-dev-password" }
$Out = "evidence\raw\qa4.txt"
New-Item -ItemType Directory -Force -Path (Split-Path $Out) | Out-Null
Set-Content $Out "== QA4 run $(Get-Date -Format s)"
function Log($m) { Write-Host $m; Add-Content $Out $m }
$token = (Invoke-RestMethod -Method Post "$Base/oauth2/token" -Body @{
    grant_type = "client_credentials"; client_id = "support-bot"; client_secret = $Secret }).access_token
$calls = @{
    low    = @("kb_search",    @{ query = "refund" })
    medium = @("send_message", @{ customerId = "C1001"; channel = "email"; text = "qa4 test" })
    high   = @("issue_refund", @{ orderId = "O5001"; customerId = "C1001"; amount = 100; currency = "BDT"; reason = "qa4 test" })
}
function Call($level) {
    $tool, $arguments = $calls[$level]
    $body = @{ jsonrpc = "2.0"; id = 1; method = "tools/call"; params = @{ name = $tool; arguments = $arguments } } |
        ConvertTo-Json -Depth 6 -Compress
    $headers = @{ Authorization = "Bearer $token"; "X-AgentGate-User" = "C1001"; "X-AgentGate-Approval-Mode" = "async" }
    try {
        $r = (Invoke-RestMethod -Method Post "$Base/mcp" -Headers $headers -ContentType "application/json" -Body $body).result
        $status = $r.structuredContent.agentgate.status
        if ($status) { $verdict = $status } elseif ($r.isError) { $verdict = "BLOCKED" } else { $verdict = "PASSED" }
    } catch { $verdict = "HTTP-ERROR " + $_.Exception.Message }
    Log ("{0,-7} {1,-14} -> {2}" -f $level, $tool, $verdict)
    return $verdict
}
Log "-- database up"
Call "low" | Out-Null
Call "medium" | Out-Null
Log "-- stopping postgres"
docker compose stop postgres | Out-Null
Start-Sleep -Seconds 12
$pass = $true
if ((Call "low") -ne "PASSED") { $pass = $false }
if ((Call "medium") -ne "POLICY_STORE_UNAVAILABLE") { $pass = $false }
if ((Call "high") -ne "POLICY_STORE_UNAVAILABLE") { $pass = $false }
if ($Full) {
    Log "-- waiting 5 minutes for the low-risk grace period to end"
    Start-Sleep -Seconds 300
    if ((Call "low") -ne "POLICY_STORE_UNAVAILABLE") { $pass = $false }
}
Log "-- starting postgres"
docker compose start postgres | Out-Null
Start-Sleep -Seconds 15
$auth = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("auditor:$AuditorPassword")) }
$v = Invoke-RestMethod "$Base/api/admin/audit/verify" -Headers $auth
Log "-- audit chain after recovery: valid=$($v.valid) rows=$($v.rowsChecked)"
if (-not $v.valid) { $pass = $false }
if ($pass) { Log "QA4 PASS"; exit 0 }
Log "QA4 FAIL"; exit 1
