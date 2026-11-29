$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot '.env'
if (Test-Path -LiteralPath $path) {
    Write-Host '本地配置已存在。'
    return
}
# CreateNew also protects concurrent initializations from overwriting credentials.
$stream = [IO.File]::Open($path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
try {
    $text = "ORDER_APP_PASSWORD=$([guid]::NewGuid().ToString('N'))`nORDER_READER_PASSWORD=$([guid]::NewGuid().ToString('N'))`n"
    $bytes = [Text.Encoding]::ASCII.GetBytes($text)
    $stream.Write($bytes, 0, $bytes.Length)
} finally {
    $stream.Dispose()
}
Write-Host '已为本地演示数据库生成独立密码。'
