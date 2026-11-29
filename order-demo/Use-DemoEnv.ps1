$ErrorActionPreference = 'Stop'
$configFile = Join-Path $PSScriptRoot '.env'
if (-not (Test-Path -LiteralPath $configFile)) { throw '请先运行 New-DemoEnv.ps1。' }
$config = Get-Content -Raw -LiteralPath $configFile | ConvertFrom-StringData
$env:DATA_AGENT_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:13306/order_agent_meta?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Shanghai'
$env:DATA_AGENT_DATASOURCE_USERNAME = 'order_app'
$env:DATA_AGENT_DATASOURCE_PASSWORD = $config.ORDER_APP_PASSWORD
$env:ORDER_READER_PASSWORD = $config.ORDER_READER_PASSWORD
$env:SERVER_ADDRESS = '127.0.0.1'
