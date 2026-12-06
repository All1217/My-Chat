# 内部启动脚本：加载 .env → 校验多数据源清单 → 启动 Spring Boot
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

$envFile = Join-Path $Root ".env"
if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        $line = $_.Trim()
        if (-not $line -or $line.StartsWith("#")) { return }
        $eq = $line.IndexOf("=")
        if ($eq -lt 1) { return }
        $key = $line.Substring(0, $eq).Trim()
        $val = $line.Substring($eq + 1).Trim()
        if (($val.StartsWith('"') -and $val.EndsWith('"')) -or ($val.StartsWith("'") -and $val.EndsWith("'"))) {
            $val = $val.Substring(1, $val.Length - 2)
        }
        Set-Item -Path "Env:$key" -Value $val
    }
    Write-Host "已加载 $envFile"
} else {
    Write-Host "未找到 .env，将仅使用当前进程环境变量（可参考 .env.example）"
}

# 多数据源清单必须存在，否则服务起来也查不了库
$configFile = Join-Path $Root "datasources.yaml"
if (-not (Test-Path $configFile)) {
    Write-Error "未找到 $configFile —— 多数据源清单缺失，无法启动。请参考模块根 README 的『配置』一节。"
    exit 1
}

# 密码都为空只告警：允许只用一个源，探活失败会标 state=down 而不阻断启动
if (-not $env:PGSQL_PASS -and -not $env:MYSQL_PASS) {
    Write-Warning "PGSQL_PASS 与 MYSQL_PASS 均为空，探活大概率失败（服务仍会启动，数据源显示 state=down）。请检查 .env。"
}

$mvnw = Join-Path $Root "mvnw.cmd"
if (-not (Test-Path $mvnw)) {
    Write-Error "未找到 mvnw.cmd：$mvnw"
    exit 1
}

Write-Host "启动 mcp-server-database（多数据源）→ http://localhost:8102/mcp"
Write-Host "数据源清单：$configFile"
Write-Host "关闭本窗口或运行 scripts\stop.bat 可停止。"
& $mvnw spring-boot:run
