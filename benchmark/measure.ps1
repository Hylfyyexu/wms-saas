<#
.SYNOPSIS
    W4 性能基准测量脚本 —— 测量库存分页接口的 SQL 条数与 P50/P95 延迟。

.DESCRIPTION
    为什么单独写成脚本：数字必须可复现，面试官追问"怎么测的"时要能直接跑给他看。
    测量方法：
      1) SQL 条数用 MySQL performance_schema 统计（数据库自己记账，比应用层埋点可信）
      2) 延迟用串行请求 20 次取 P50/P95（先预热，避免冷启动污染）

.PARAMETER Token
    JWT token。不传则从 ../benchmark/token.txt 读取。

.PARAMETER Iterations
    每个档位的请求次数，默认 20。

.EXAMPLE
    powershell -File measure.ps1
    powershell -File measure.ps1 -Iterations 50
#>
param(
    [string]$Token = "",
    [int]$Iterations = 20,
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$MysqlExe = "mysql",
    [string]$MysqlUser = "root",
    [string]$MysqlPassword = "123456",
    [string]$Schema = "wms"
)

$ErrorActionPreference = "Stop"
$env:MYSQL_PWD = $MysqlPassword

if (-not $Token) {
    $tokenFile = Join-Path $PSScriptRoot "token.txt"
    if (-not (Test-Path $tokenFile)) {
        Write-Error "未找到 token.txt。请先用 GenToken 生成：java -cp <cp> GenToken 1001 2003 1 > token.txt"
    }
    $Token = [System.IO.File]::ReadAllText($tokenFile).Trim()
}
$headers = @{ Authorization = "Bearer $Token" }

function Reset-SqlStats {
    & $MysqlExe -u$MysqlUser -e "TRUNCATE TABLE performance_schema.events_statements_summary_by_digest;" 2>&1 | Out-Null
}

function Get-SqlCount {
    $n = & $MysqlExe -u$MysqlUser -N -e "SELECT COALESCE(SUM(count_star),0) FROM performance_schema.events_statements_summary_by_digest WHERE schema_name='$Schema';" 2>&1
    return [int]("$n".Trim())
}

function Measure-Endpoint {
    param([string]$Label, [string]$Path, [int]$N)

    # 预热：避免 JVM 冷启动与连接建立开销污染数据
    try {
        Invoke-WebRequest -Uri "$BaseUrl$Path" -Headers $headers -TimeoutSec 60 -UseBasicParsing | Out-Null
    } catch {
        Write-Warning "预热失败（$Label）：$($_.Exception.Message)"
        return
    }

    Reset-SqlStats
    $times = New-Object System.Collections.Generic.List[double]
    for ($i = 0; $i -lt $N; $i++) {
        $sw = [System.Diagnostics.Stopwatch]::StartNew()
        Invoke-WebRequest -Uri "$BaseUrl$Path" -Headers $headers -TimeoutSec 60 -UseBasicParsing | Out-Null
        $sw.Stop()
        $times.Add($sw.Elapsed.TotalMilliseconds)
    }
    Start-Sleep -Milliseconds 300

    $sqlTotal = Get-SqlCount
    $sorted = $times | Sort-Object
    $p50 = $sorted[[int]($N * 0.5)]
    $p95 = $sorted[[Math]::Min([int]($N * 0.95), $N - 1)]
    $avg = ($times | Measure-Object -Average).Average

    "{0,-16} SQL/请求={1,6}   P50={2,7:N0}ms   P95={3,7:N0}ms   平均={4,7:N0}ms" -f `
        $Label, [math]::Round($sqlTotal / $N, 1), $p50, $p95, $avg
}

Write-Host "=== W4 基准测量：库存分页接口 ===" -ForegroundColor Cyan
Write-Host "目标: $BaseUrl   每档请求次数: $Iterations" -ForegroundColor DarkGray
Write-Host ""

Measure-Endpoint -Label "pageSize=10"  -Path "/api/inventory/page?pageNum=1&pageSize=10"  -N $Iterations
Measure-Endpoint -Label "pageSize=20"  -Path "/api/inventory/page?pageNum=1&pageSize=20"  -N $Iterations
Measure-Endpoint -Label "pageSize=50"  -Path "/api/inventory/page?pageNum=1&pageSize=50"  -N $Iterations
Measure-Endpoint -Label "pageSize=100" -Path "/api/inventory/page?pageNum=1&pageSize=100" -N $Iterations

Write-Host ""
Write-Host "判读要点：优化后 SQL/请求 应恒为 5（1 count + 1 分页 + 3 批量），与 pageSize 无关。" -ForegroundColor Yellow
Write-Host "优化前该值是 3N+2（pageSize=100 时为 302）—— 这就是 N+1 的判据。" -ForegroundColor Yellow
