param(
    [string]$ChatModel = 'qwen3:4b-instruct',
    [string]$EmbeddingModel = 'qwen3-embedding:0.6b'
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Use-DemoEnv.ps1')
$service = 'http://127.0.0.1:8065/api'
$ollama = 'http://127.0.0.1:11434'

function Invoke-DemoApi([string]$Method, [string]$Path, $Body) {
    $request = @{ Method = $Method; Uri = "$service$Path"; TimeoutSec = 240 }
    if ($null -ne $Body) {
        $request.ContentType = 'application/json; charset=utf-8'
        $request.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $Body -Depth 8 -Compress))
    }
    $result = Invoke-RestMethod @request
    if ($null -ne $result.success -and -not $result.success) { throw "$Path - $($result.message)" }
    return $result
}

foreach ($spec in @(@{type='CHAT'; name=$ChatModel}, @{type='EMBEDDING'; name=$EmbeddingModel})) {
    $matchModel = { $_.modelType -eq $spec.type -and $_.modelName -eq $spec.name -and $_.baseUrl -eq $ollama }
    $model = (Invoke-DemoApi GET '/model-config/list').data | Where-Object $matchModel | Select-Object -First 1
    if (-not $model) {
        $null = Invoke-DemoApi POST '/model-config/add' @{
            provider='openai'; modelType=$spec.type; modelName=$spec.name; baseUrl=$ollama; apiKey='ollama'
            temperature=0.0; maxTokens=2048; completionsPath='/v1/chat/completions'; embeddingsPath='/v1/embeddings'
        }
        $model = (Invoke-DemoApi GET '/model-config/list').data | Where-Object $matchModel | Select-Object -First 1
    }
    if (-not $model.id) { throw "未找到已保存的模型 $($spec.name)" }
    if (-not $model.isActive) { $null = Invoke-DemoApi POST "/model-config/activate/$($model.id)" }
}
$ready = (Invoke-DemoApi GET '/model-config/check-ready').data.ready
if (-not $ready) { throw '对话和嵌入模型尚未同时就绪。' }

$agentName = '电商订单分析助手'
$agent = Invoke-DemoApi GET '/agent/list' | Where-Object name -eq $agentName | Select-Object -First 1
if (-not $agent) {
    $agent = Invoke-DemoApi POST '/agent' @{
        name=$agentName; category='电商分析'; description='用中文分析订单、商品和购买行为。'
        prompt='成交额按已完成订单的整单金额统计。商品销量按订单明细的购买数量统计。关联明细时，每笔订单金额只统计一次。'
    }
}
$sourceName = '电商订单演示库'
$source = Invoke-DemoApi GET '/datasource' | Where-Object name -eq $sourceName | Select-Object -First 1
if (-not $source) {
    $source = Invoke-DemoApi POST '/datasource' @{
        name=$sourceName; type='mysql'; host='127.0.0.1'; port=13306; databaseName='order_demo'
        username='order_reader'; password=$env:ORDER_READER_PASSWORD; description='只读示例订单和商品数据'
    }
}
$null = Invoke-DemoApi POST "/datasource/$($source.id)/test"
$agentPath = "/agent/$($agent.id)"
$links = (Invoke-DemoApi GET "$agentPath/datasources").data
if (-not ($links | Where-Object { $_.datasourceId -eq $source.id -and $_.isActive })) {
    $null = Invoke-DemoApi POST "$agentPath/datasources/$($source.id)"
}
$tables = @('orders','order_items','products','users','categories','product_categories')
$null = Invoke-DemoApi POST "$agentPath/datasources/tables" @{datasourceId=$source.id; tables=$tables}
$null = Invoke-DemoApi POST "$agentPath/datasources/init"
$rulePath = '/business-knowledge'
$configured = (Invoke-DemoApi GET "${rulePath}?agentId=$($agent.id)").data
$rules = Get-Content -Raw -Encoding utf8 (Join-Path $PSScriptRoot 'business-rules.json') | ConvertFrom-Json
foreach ($rule in $rules) {
    $existing = $configured | Where-Object businessTerm -eq $rule.businessTerm | Select-Object -First 1
    $body = @{agentId=$agent.id; businessTerm=$rule.businessTerm; synonyms=$rule.synonyms; description=$rule.description; isRecall=$true}
    if (-not $existing) {
        $null = Invoke-DemoApi POST $rulePath $body
    } elseif ($existing.description -ne $rule.description -or $existing.synonyms -ne $rule.synonyms) {
        $null = Invoke-DemoApi PUT "$rulePath/$($existing.id)" $body
    }
}
$null = Invoke-DemoApi POST "$rulePath/refresh-vector-store?agentId=$($agent.id)"
if (-not (Invoke-DemoApi GET "$agentPath/preset-questions")) {
    $null = Invoke-DemoApi POST "$agentPath/preset-questions" @(
        @{question='2025年6月已完成的订单有几笔，订单总金额是多少？依次返回笔数和总金额。'; isActive=$true},
        @{question='2025年6月已完成订单中，羽绒服一共售出了多少件？'; isActive=$true}
    )
}
$env:ORDER_AGENT_ID = [string]$agent.id
Write-Host "智能体 ID 为 $($agent.id)，打开 http://localhost:3000/chat?agentId=$($agent.id)"
