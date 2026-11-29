param([string[]]$CaseId)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Use-DemoEnv.ps1')
$agent = Invoke-RestMethod 'http://127.0.0.1:8065/api/agent/list' |
    ForEach-Object { $_ } | Where-Object name -eq '电商订单分析助手' | Select-Object -First 1
if (-not $agent.id) { throw '请先运行 Initialize-Agent.ps1。' }
$env:ORDER_AGENT_ID = [string]$agent.id
$repo = Split-Path $PSScriptRoot -Parent
$arguments = @('-B', '-ntp', 'compile', 'exec:java')
if ($CaseId) {
    $arguments += '-Dexec.args=' + ($CaseId -join ' ')
}
Push-Location (Join-Path $PSScriptRoot 'evaluation')
try {
    & (Join-Path $repo 'mvnw.cmd') @arguments
    if ($LASTEXITCODE -ne 0) { throw '评测未全部通过，请查看 evaluation/target/order-evaluation.json 和本次输出。' }
} finally {
    Pop-Location
}
